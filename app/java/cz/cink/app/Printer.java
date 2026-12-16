package cz.cink.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

/**
 * The printer built into the SUNMI V1. Talks to its system service directly over Binder;
 * the call codes were read from the service version 3.2.4 installed on the terminal.
 */
final class Printer implements ServiceConnection {
    interface Listener {
        /** Called once on the main thread; null means printed. */
        void onPrinted(String problem);
    }

    private static final String SERVICE = "woyou.aidlservice.jiuiv5.IWoyouService";
    private static final String CALLBACK = "woyou.aidlservice.jiuiv5.ICallback";
    private static final int PRINTER_INIT = 4, LINE_WRAP = 10, PRINT_BITMAP = 18;
    private static final int ON_RUN_RESULT = 1, ON_RAISE_EXCEPTION = 3;
    private static final int TIMEOUT_MS = 15_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final Bitmap bitmap;
    private final Listener listener;
    private final Runnable timeout = new Runnable() {
        @Override
        public void run() {
            finish("timeout");
        }
    };
    private boolean finished;

    private Printer(Context c, Bitmap b, Listener l) {
        context = c.getApplicationContext();
        bitmap = b;
        listener = l;
    }

    static void print(Context c, Bitmap b, Listener l) {
        Printer p = new Printer(c, b, l);
        p.main.postDelayed(p.timeout, TIMEOUT_MS);
        Intent i = new Intent(SERVICE).setPackage("woyou.aidlservice.jiuiv5");
        if (!p.context.bindService(i, p, Context.BIND_AUTO_CREATE)) p.finish("no printer");
    }

    @Override
    public void onServiceConnected(ComponentName n, final IBinder service) {
        new Thread("print") {
            @Override
            public void run() {
                try {
                    call(service, PRINTER_INIT, null, 0, null);
                    call(service, PRINT_BITMAP, bitmap, 0, new Callback());
                    call(service, LINE_WRAP, null, 4, null);
                } catch (Exception e) {
                    Log.e("Cink", "Printing failed", e);
                    post(e.toString());
                }
            }
        }.start();
    }

    @Override
    public void onServiceDisconnected(ComponentName n) {
        finish("printer service stopped");
    }

    /** Arguments in the order of the service's interface: [bitmap] [lines] callback. */
    private static void call(IBinder service, int code, Bitmap b, int lines, IBinder callback) throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE);
            if (b != null) {
                data.writeInt(1);
                b.writeToParcel(data, 0);
            }
            if (lines > 0) data.writeInt(lines);
            data.writeStrongBinder(callback);
            if (!service.transact(code, data, reply, 0)) throw new RemoteException("Unknown call " + code);
            reply.readException();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void post(final String problem) {
        main.post(new Runnable() {
            @Override
            public void run() {
                finish(problem);
            }
        });
    }

    private void finish(String problem) {
        if (finished) return;
        finished = true;
        main.removeCallbacks(timeout);
        try {
            context.unbindService(this);
        } catch (IllegalArgumentException e) {
            // Was never bound.
        }
        listener.onPrinted(problem);
    }

    private final class Callback extends Binder {
        Callback() {
            attachInterface(null, CALLBACK);
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) return super.onTransact(code, data, reply, flags);
            data.enforceInterface(CALLBACK);
            if (code == ON_RUN_RESULT) {
                post(data.readInt() != 0 ? null : "printer refused");
            } else if (code == ON_RAISE_EXCEPTION) {
                int error = data.readInt();
                post(error + " " + data.readString());
            }
            if (reply != null) reply.writeNoException();
            return true;
        }
    }
}
