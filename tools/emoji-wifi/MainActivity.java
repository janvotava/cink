package cz.cink.emojiwifi;

import android.app.Activity;
import android.net.wifi.ScanResult;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Connects to WPA2 networks with emoji in the name. Android 5.1 passes such names to wpa_supplicant as
 * CESU-8 (surrogates encoded separately), which matches no network. A name given as hex digits without
 * quotes is passed unchanged, so this app uses that.
 */
public final class MainActivity extends Activity {
    private final Handler handler = new Handler();
    private WifiManager wifi;
    private LinearLayout content;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        wifi = (WifiManager) getSystemService(WIFI_SERVICE);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(32, 16, 32, 16);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        setContentView(scroll);

        List<WifiConfiguration> saved = wifi.getConfiguredNetworks();
        if (saved != null)
            for (WifiConfiguration c : saved) {
                String name = c.SSID == null ? "" : c.SSID.replaceAll("^\"|\"$", "");
                // Keeps the saved password. Android allows it only for some networks.
                if (hasEmoji(name) && c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.WPA_PSK)) {
                    WifiConfiguration fix = new WifiConfiguration();
                    fix.networkId = c.networkId;
                    fix.SSID = hex(name);
                    if (connect(fix)) {
                        say("Připojuji: " + label(name));
                        keepTrying(fix, 1);
                        return;
                    }
                }
            }

        say("Vyberte síť a napište heslo. Síť, která nejde zobrazit, má u sebe kód.");
        final EditText password = new EditText(this);
        password.setHint("Heslo");
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        content.addView(password);
        Set<String> names = new LinkedHashSet<String>();
        List<ScanResult> found = wifi.getScanResults();
        if (found != null) for (ScanResult r : found)
            if (hasEmoji(r.SSID) && r.capabilities.contains("PSK")) names.add(r.SSID);
        for (final String name : names) {
            Button button = new Button(this);
            button.setText(label(name));
            button.setAllCaps(false);
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String p = password.getText().toString();
                    if (p.length() < 8) {
                        password.setError("Heslo má aspoň 8 znaků");
                        return;
                    }
                    WifiConfiguration c = new WifiConfiguration();
                    c.SSID = hex(name);
                    c.preSharedKey = "\"" + p + "\"";
                    c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK);
                    say(connect(c) ? "Připojuji: " + label(name) : "Síť se nepodařilo uložit.");
                }
            });
            content.addView(button);
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private boolean connect(WifiConfiguration c) {
        int id = c.networkId < 0 ? wifi.addNetwork(c) : wifi.updateNetwork(c);
        Log.i("EmojiWifi", "network " + c.networkId + " " + c.SSID + " -> " + id);
        if (id < 0) return false;
        boolean enabled = wifi.enableNetwork(id, true);
        Log.i("EmojiWifi", "enabled " + enabled);
        return enabled;
    }

    /** Auto-connect keeps writing the wrong name back, so race it until the network is joined. */
    private void keepTrying(final WifiConfiguration fix, final int attempt) {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                WifiInfo info = wifi.getConnectionInfo();
                SupplicantState state = info.getSupplicantState();
                Log.i("EmojiWifi", attempt + " " + state);
                if (state == SupplicantState.COMPLETED && info.getIpAddress() != 0) {
                    say("Připojeno.");
                    return;
                }
                if (attempt > 60) {
                    say("Nepodařilo se připojit.");
                    return;
                }
                boolean joining = state.compareTo(SupplicantState.AUTHENTICATING) >= 0
                        && state.compareTo(SupplicantState.COMPLETED) <= 0;
                if (!joining) connect(fix);
                keepTrying(fix, attempt + 1);
            }
        }, 700);
    }

    private void say(String s) {
        TextView t = new TextView(this);
        t.setTextSize(18);
        t.setText(s);
        content.addView(t);
    }

    private static boolean hasEmoji(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isSurrogate(s.charAt(i))) return true;
        return false;
    }

    /** Old fonts lack newer emoji, so the name of the character is shown too. */
    private static String label(String s) {
        int i = 0;
        while (!Character.isSurrogate(s.charAt(i))) i++;
        int c = s.codePointAt(i);
        String known = Character.getName(c);
        if (known == null) known = String.format("U+%X", c);
        return s + "  " + known;
    }

    private static String hex(String s) {
        StringBuilder h = new StringBuilder();
        for (byte b : s.getBytes(java.nio.charset.Charset.forName("UTF-8"))) h.append(String.format("%02x", b));
        return h.toString();
    }
}
