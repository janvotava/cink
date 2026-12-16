package cz.cink.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.KeyStoreParameter;
import android.util.Log;
import cz.cink.eet.Credentials;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;

/** Settings and certificates. */
final class Settings {
    /** Unit used by the official samples on the Playground. */
    private static final String PLAYGROUND_UNIT = "303";
    private static final String[] KEY_ALIASES = {"eet-production", "eet-production-2"};

    private final Context context;
    private final SharedPreferences prefs;
    private Credentials playground;
    private Credentials production;

    Settings(Context c) {
        context = c;
        prefs = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    /** Until production is explicitly switched on, everything goes to the test server only. */
    boolean isPlayground() {
        return !prefs.getBoolean("production", false);
    }

    void setProduction(boolean on) {
        prefs.edit().putBoolean("production", on).commit();
    }

    String unit(boolean playground) {
        return playground ? PLAYGROUND_UNIT : prefs.getString("unit", "");
    }

    void setUnit(String s) {
        prefs.edit().putString("unit", s).commit();
    }

    String register() {
        return prefs.getString("register", "CINK1");
    }

    void setRegister(String s) {
        prefs.edit().putString("register", s).commit();
    }

    /** Texts printed on receipts: company, street, city, ico, dic, item, footer. */
    String receipt(String field) {
        return prefs.getString("receipt_" + field, "");
    }

    void setReceipt(String field, String s) {
        prefs.edit().putString("receipt_" + field, s).commit();
    }

    /** What an amount without a description is called on receipts. */
    String defaultItem() {
        String s = receipt("item");
        return s.isEmpty() ? context.getString(R.string.receipt_item_default) : s;
    }

    boolean autoPrint() {
        return prefs.getBoolean("auto_print", false);
    }

    void setAutoPrint(boolean on) {
        prefs.edit().putBoolean("auto_print", on).commit();
    }

    boolean sound() {
        return prefs.getBoolean("sound", true);
    }

    void setSound(boolean on) {
        prefs.edit().putBoolean("sound", on).commit();
    }

    /** When a damaged database was put aside, or 0 once the user knows. */
    long databaseDamaged() {
        return prefs.getLong("database_damaged", 0);
    }

    void setDatabaseDamaged(long time) {
        prefs.edit().putLong("database_damaged", time).commit();
    }

    /** Certificate for the environment, or null. The Playground one is public and bundled. */
    synchronized Credentials credentials(boolean forPlayground) {
        try {
            if (forPlayground) {
                if (playground == null) {
                    InputStream in = context.getAssets().open("playground.p12");
                    try {
                        playground = Credentials.fromP12(in, "aaaa1111".toCharArray());
                    } finally {
                        in.close();
                    }
                }
                return playground;
            }
            if (production == null) {
                KeyStore ks = keyStore();
                if (ks.isKeyEntry(keyAlias())) production = load(ks, keyAlias());
            }
            return production;
        } catch (Exception e) {
            Log.e("Cink", "Cannot load certificate", e);
            return null;
        }
    }

    /**
     * Stores the key in AndroidKeyStore; neither the file nor its password is kept. The previous key
     * is replaced only after the new one has proved to work.
     */
    synchronized void storeProduction(Credentials c) throws Exception {
        KeyStore ks = keyStore();
        String old = keyAlias(), alias = old.equals(KEY_ALIASES[0]) ? KEY_ALIASES[1] : KEY_ALIASES[0];
        ks.setEntry(alias, new KeyStore.PrivateKeyEntry(c.key, c.chain),
                new KeyStoreParameter.Builder(context).build());
        Credentials stored = load(ks, alias);
        byte[] probe = {1, 2, 3};
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(stored.key);
        s.update(probe);
        byte[] signature = s.sign();
        s.initVerify(c.cert.getPublicKey());
        s.update(probe);
        if (!s.verify(signature) || !prefs.edit().putString("key_alias", alias).commit())
            throw new IllegalStateException("Stored key does not work");
        production = stored;
        try {
            ks.deleteEntry(old);
        } catch (Exception e) {
            Log.w("Cink", "Cannot delete the previous key", e);
        }
    }

    private String keyAlias() {
        return prefs.getString("key_alias", KEY_ALIASES[0]);
    }

    private static Credentials load(KeyStore ks, String alias) throws Exception {
        return new Credentials((PrivateKey) ks.getKey(alias, null), ks.getCertificateChain(alias));
    }

    private static KeyStore keyStore() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        return ks;
    }
}
