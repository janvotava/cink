package cz.cink.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import cz.cink.eet.Amount;
import cz.cink.eet.PragueTime;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Receipt drawn as a picture, so it does not depend on the printer's fonts and Czech support. */
final class Receipt {
    /** 58 mm paper, 8 dots per mm, 48 mm printable. */
    private static final int WIDTH = 384;
    private static final int MAX_LOGO_HEIGHT = 200;
    /** 32 monospaced characters per line. */
    private static final int TEXT = 20;
    private static final int GAP = 12;

    /** Null when only measuring. */
    private final Canvas canvas;
    private int y;

    private Receipt(Canvas canvas) {
        this.canvas = canvas;
    }

    /** Prints a receipt and reports problems on the screen. */
    static void print(final Activity a, Sale s) {
        Settings settings = App.settings();
        if (!s.playground && (settings.receipt("company").isEmpty() || settings.receipt("ico").isEmpty())) {
            MainActivity.alert(a, a.getString(R.string.receipt_company_missing));
            return;
        }
        Printer.print(a, draw(a, s), new Printer.Listener() {
            @Override
            public void onPrinted(String problem) {
                if (problem != null && !a.isFinishing() && !a.isDestroyed())
                    MainActivity.alert(a, a.getString(R.string.print_failed, problem));
            }
        });
    }

    /** Receipt with made-up data to check the header, logo and footer. */
    static Sale sample() {
        Sale s = new Sale();
        s.playground = true;
        s.number = "VZOREK-000001";
        s.time = System.currentTimeMillis();
        s.hellers = 125050;
        return s;
    }

    static Bitmap draw(Context c, Sale s) {
        Bitmap logo = BitmapFactory.decodeFile(logoFile(c).getPath());
        Receipt measured = new Receipt(null);
        measured.lay(c, s, logo);
        Bitmap paper = Bitmap.createBitmap(WIDTH, measured.y, Bitmap.Config.ARGB_8888);
        paper.eraseColor(Color.WHITE);
        new Receipt(new Canvas(paper)).lay(c, s, logo);
        return paper;
    }

    private void lay(Context c, Sale s, Bitmap logo) {
        Settings settings = App.settings();
        if (logo != null) {
            if (canvas != null) canvas.drawBitmap(logo, (WIDTH - logo.getWidth()) / 2, y, null);
            y += logo.getHeight() + GAP;
        }
        if (s.playground) {
            text(c.getString(R.string.receipt_test), TEXT, Layout.Alignment.ALIGN_CENTER);
            y += GAP;
        }

        Sale original = s.refundOf == 0 ? null : App.db().find(s.refundOf);
        row(c.getString(original == null ? R.string.receipt_title : R.string.receipt_refund_title), s.number, TEXT);
        if (original != null) row(c.getString(R.string.receipt_refund_of), original.number, TEXT);
        String ico = settings.receipt("ico"), dic = settings.receipt("dic");
        row(settings.receipt("company"), ico.isEmpty() ? "" : c.getString(R.string.receipt_ico, ico), TEXT);
        row(settings.receipt("street"), dic.isEmpty() ? "" : c.getString(R.string.receipt_dic, dic), TEXT);
        line(settings.receipt("city"));

        separator("-");
        if (s.items.isEmpty()) row(settings.defaultItem(), Amount.display(s.hellers), TEXT);
        for (Item i : Item.decode(s.items)) row(i.name, Amount.display(i.hellers), TEXT);
        separator("=");
        row(c.getString(R.string.receipt_total), Amount.display(s.hellers), 30);
        y += GAP;

        line(c.getString(R.string.receipt_date, PragueTime.date(s.time), PragueTime.time(s.time)));
        if (!settings.receipt("footer").isEmpty()) {
            y += GAP;
            line(settings.receipt("footer"));
        }
    }

    private void line(String s) {
        text(s, TEXT, Layout.Alignment.ALIGN_NORMAL);
    }

    private void text(String s, int size, Layout.Alignment alignment) {
        if (!s.isEmpty()) y += drawAt(new StaticLayout(s, paint(size), WIDTH, alignment, 1, 0, false));
    }

    /** Left text wraps in the space that the right one leaves. */
    private void row(String left, String right, int size) {
        if (left.isEmpty() && right.isEmpty()) return;
        TextPaint p = paint(size);
        // Keep the right side on one line, whatever the amount.
        right = right.replace(' ', '\u00a0');
        int rightWidth = (int) Math.ceil(p.measureText(right));
        int height = 0;
        if (!right.isEmpty())
            height = drawAt(new StaticLayout(right, p, WIDTH, Layout.Alignment.ALIGN_OPPOSITE, 1, 0, false));
        int space = WIDTH - (right.isEmpty() ? 0 : rightWidth + GAP);
        if (space < WIDTH / 4) {
            y += height;
            height = 0;
            space = WIDTH;
        }
        if (!left.isEmpty())
            height = Math.max(height,
                    drawAt(new StaticLayout(left, p, space, Layout.Alignment.ALIGN_NORMAL, 1, 0, false)));
        y += height;
    }

    private void separator(String character) {
        StringBuilder s = new StringBuilder();
        TextPaint p = paint(TEXT);
        for (int n = (int) (WIDTH / p.measureText(character)); n > 0; n--) s.append(character);
        line(s.toString());
    }

    private int drawAt(StaticLayout l) {
        if (canvas != null) {
            canvas.save();
            canvas.translate(0, y);
            l.draw(canvas);
            canvas.restore();
        }
        return l.getHeight();
    }

    private static TextPaint paint(int size) {
        // No antialiasing: the printer only knows black and white. Always bold: thin strokes come out pale.
        TextPaint p = new TextPaint();
        p.setAntiAlias(false);
        p.setColor(Color.BLACK);
        p.setTextSize(size);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        return p;
    }

    static File logoFile(Context c) {
        return new File(c.getFilesDir(), "logo.png");
    }

    /** Scales a picture to the paper, turns it black and white and stores it. */
    static void importLogo(Context c, Uri source) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        decode(c, source, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) throw new IOException("Not a picture");
        o.inJustDecodeBounds = false;
        o.inSampleSize = 1;
        while (o.outWidth / (o.inSampleSize * 2) >= WIDTH) o.inSampleSize *= 2;
        Bitmap b = decode(c, source, o);
        if (b == null) throw new IOException("Not a picture");

        float scale = Math.min(1f, Math.min((float) WIDTH / b.getWidth(), (float) MAX_LOGO_HEIGHT / b.getHeight()));
        int w = Math.max(1, Math.round(b.getWidth() * scale)), h = Math.max(1, Math.round(b.getHeight() * scale));
        Bitmap logo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        logo.eraseColor(Color.WHITE);
        new Canvas(logo).drawBitmap(b, null, new android.graphics.Rect(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] px = new int[w * h];
        logo.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++)
            px[i] = Color.red(px[i]) + Color.green(px[i]) + Color.blue(px[i]) < 3 * 128 ? Color.BLACK : Color.WHITE;
        logo.setPixels(px, 0, w, 0, 0, w, h);
        FileOutputStream out = new FileOutputStream(logoFile(c));
        try {
            logo.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            out.close();
        }
    }

    private static Bitmap decode(Context c, Uri source, BitmapFactory.Options o) throws IOException {
        InputStream in = c.getContentResolver().openInputStream(source);
        try {
            return BitmapFactory.decodeStream(in, null, o);
        } finally {
            in.close();
        }
    }
}
