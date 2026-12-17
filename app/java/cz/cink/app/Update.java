package cz.cink.app;

import android.content.Context;
import android.content.pm.PackageInfo;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.security.DigestOutputStream;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Collections;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
import org.json.JSONArray;
import org.json.JSONObject;

/** The latest release on GitHub. Android itself checks that its APK is signed with the same key as this app. */
final class Update {
    private static final String LATEST = "https://api.github.com/repos/janvotava/cink/releases/latest";
    /** Roots of GitHub's servers, which Android 5.1 may not know. Nothing but updates trusts them. */
    private static final String[] ROOTS = {"isrg-root-x1.pem", "usertrust-ecc.pem"};
    private static final int MAX_INFO = 1 << 20, MAX_APK = 50 << 20;

    final String version;
    private final String url;
    private final String sha256;

    private Update(String version, String url, String sha256) {
        this.version = version;
        this.url = url;
        this.sha256 = sha256;
    }

    /** Returns null if the installed version is the latest one. */
    static Update find(Context c) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        get(c, LATEST, o, MAX_INFO);
        JSONObject release = new JSONObject(o.toString("UTF-8"));
        String version = release.getString("tag_name").replaceFirst("^v", "");
        if (!isNewer(version, installed(c).versionName)) return null;
        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            if (!a.getString("name").endsWith(".apk")) continue;
            String digest = a.getString("digest");
            if (!digest.startsWith("sha256:")) throw new IOException("Unknown digest " + digest);
            return new Update(version, a.getString("browser_download_url"), digest.substring("sha256:".length()));
        }
        throw new IOException("Release " + version + " has no APK");
    }

    /** Downloads and checks the APK. The system installer runs as another user, so it has to be readable to all. */
    File download(Context c) throws Exception {
        File apk = new File(c.getCacheDir(), "update.apk");
        boolean ok = false;
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            OutputStream out = new FileOutputStream(apk);
            try {
                get(c, url, new DigestOutputStream(out, hash), MAX_APK);
            } finally {
                out.close();
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : hash.digest()) hex.append(String.format("%02x", b));
            if (!hex.toString().equalsIgnoreCase(sha256)) throw new IOException("The APK has a wrong checksum");
            PackageInfo p = c.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
            if (p == null || !c.getPackageName().equals(p.packageName) || p.versionCode <= installed(c).versionCode)
                throw new IOException("The APK is not a newer version of this app");
            if (!apk.setReadable(true, false)) throw new IOException("Cannot make the APK readable");
            ok = true;
            return apk;
        } finally {
            if (!ok) apk.delete();
        }
    }

    /** Compares versions such as 0.9 and 0.10 number by number. */
    static boolean isNewer(String version, String than) {
        String[] a = version.split("\\."), b = than.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? Integer.parseInt(a[i]) : 0, y = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static PackageInfo installed(Context c) throws Exception {
        return c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
    }

    private static void get(Context context, String url, OutputStream out, int limit) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection) new URL(url).openConnection();
        c.setSSLSocketFactory(sockets(context));
        c.setConnectTimeout(15_000);
        c.setReadTimeout(15_000);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            InputStream in = c.getInputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) {
                if ((limit -= n) < 0) throw new IOException("The response is too long");
                out.write(b, 0, n);
            }
        } finally {
            c.disconnect();
        }
    }

    /** Trusts what the system does and {@link #ROOTS}. */
    private static SSLSocketFactory sockets(Context c) throws Exception {
        KeyStore system = KeyStore.getInstance("AndroidCAStore");
        system.load(null, null);
        KeyStore trusted = KeyStore.getInstance(KeyStore.getDefaultType());
        trusted.load(null, null);
        for (String alias : Collections.list(system.aliases())) {
            Certificate root = system.getCertificate(alias);
            if (root != null) trusted.setCertificateEntry(alias, root);
        }
        for (String name : ROOTS) {
            InputStream in = c.getAssets().open(name);
            try {
                trusted.setCertificateEntry(name, CertificateFactory.getInstance("X.509").generateCertificate(in));
            } finally {
                in.close();
            }
        }
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(trusted);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, trust.getTrustManagers(), null);
        return tls.getSocketFactory();
    }
}
