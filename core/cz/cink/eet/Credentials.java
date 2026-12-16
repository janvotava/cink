package cz.cink.eet;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Enumeration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** EET certificate with its private key. */
public final class Credentials {
    private static final Pattern CN = Pattern.compile("(?:^|,)\\s*CN=(CZ[0-9]{8,10})\\s*(?:,|$)");

    public final PrivateKey key;
    public final Certificate[] chain;
    public final X509Certificate cert;

    public Credentials(PrivateKey key, Certificate[] chain) {
        this.key = key;
        this.chain = chain;
        this.cert = (X509Certificate) chain[0];
    }

    /** Reads the .p12 file issued by the MOJE daně portal (legacy RC2/3DES format). */
    public static Credentials fromP12(InputStream in, char[] password) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(in, password);
        for (Enumeration<String> e = ks.aliases(); e.hasMoreElements(); ) {
            String a = e.nextElement();
            if (ks.isKeyEntry(a))
                return new Credentials((PrivateKey) ks.getKey(a, password), ks.getCertificateChain(a));
        }
        throw new IllegalArgumentException("No private key in the file");
    }

    /** Taxpayer id (EIČ) from the certificate subject, or null. */
    public String taxpayerId() {
        Matcher m = CN.matcher(cert.getSubjectX500Principal().getName());
        return m.find() ? m.group(1) : null;
    }

    /** Test certificates are issued by a CA with "playground" in its name. */
    public boolean isPlayground() {
        return cert.getIssuerX500Principal().getName().toLowerCase(Locale.ROOT).contains("playground");
    }

    public long expiresAt() {
        return cert.getNotAfter().getTime();
    }

    public boolean isValidAt(long ms) {
        return ms >= cert.getNotBefore().getTime() && ms < expiresAt();
    }
}
