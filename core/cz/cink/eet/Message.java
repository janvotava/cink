package cz.cink.eet;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.Signature;
import java.util.UUID;

/**
 * Sale message for EET 2.0: a SOAP 1.1 envelope with the Trzba element of the official schema
 * (http://fs.gov.cz/eet/schema/v4) and its body signed according to WS-Security X.509 Token Profile 1.0.
 */
public final class Message {
    static final Charset UTF8 = Charset.forName("UTF-8");

    /** IdEvidJednotkyType, string20 and string25 of the schema. */
    public static final String UNIT_PATTERN = "[1-9][0-9]{0,8}";
    public static final String REGISTER_PATTERN = "[0-9a-zA-Z.,:;/#_ -]{1,20}";
    private static final String NUMBER_PATTERN = "[0-9a-zA-Z.,:;/#_ -]{1,25}";
    private static final String TAXPAYER_PATTERN = "CZ[0-9]{8,10}";

    /** The server refuses anything above 12 kB. */
    private static final int SIZE_LIMIT = 12_000;

    private static final String EXCLUSIVE_C14N = "http://www.w3.org/2001/10/xml-exc-c14n#";
    private static final String RSA_SHA256 = "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256";
    private static final String SHA256 = "http://www.w3.org/2001/04/xmlenc#sha256";
    private static final String OASIS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-";
    private static final String X509_TOKEN = OASIS + "x509-token-profile-1.0#X509v3";
    private static final String BASE64 = OASIS + "soap-message-security-1.0#Base64Binary";

    public final String uuid;
    public final byte[] xml;

    private Message(String uuid, byte[] xml) {
        this.uuid = uuid;
        this.xml = xml;
    }

    /**
     * The sale itself. It is written once, stored, and every later attempt sends the same text, so the
     * tax office can tell that it is still the same sale.
     */
    public static String data(String taxpayerId, String unit, String register, String number, long time, long hellers) {
        return new Xml("v4:Data")
                .with("eic_popl", valid(taxpayerId, TAXPAYER_PATTERN))
                .with("id_jednotky", valid(unit, UNIT_PATTERN))
                .with("id_pokl", valid(register, REGISTER_PATTERN))
                .with("porad_cis", valid(number, NUMBER_PATTERN))
                .with("dat_trzby", PragueTime.wire(time))
                .with("celk_trzba", Amount.wire(hellers))
                .inside("v4");
    }

    private static String valid(String value, String pattern) {
        if (value == null || !value.matches(pattern))
            throw new IllegalArgumentException("'" + value + "' does not match " + pattern);
        return value;
    }

    /** Wraps a stored sale in a new signed message. Every attempt needs its own. */
    public static Message sign(Credentials c, String data, long now, boolean firstAttempt, boolean verifyOnly)
            throws Exception {
        String uuid = UUID.randomUUID().toString();
        Xml header = new Xml("v4:Hlavicka")
                .with("uuid_zpravy", uuid)
                .with("dat_odesl", PragueTime.wire(now))
                .with("prvni_zaslani", String.valueOf(firstAttempt));
        if (verifyOnly) header.with("overeni", "true");
        Xml body = new Xml("s:Body", new Xml("v4:Trzba", header, new Xml.Raw(data))).with("wsu:Id", "body");

        Xml signedInfo = new Xml("ds:SignedInfo",
                algorithm("ds:CanonicalizationMethod", EXCLUSIVE_C14N),
                algorithm("ds:SignatureMethod", RSA_SHA256),
                new Xml("ds:Reference",
                        new Xml("ds:Transforms", algorithm("ds:Transform", EXCLUSIVE_C14N)),
                        algorithm("ds:DigestMethod", SHA256),
                        new Xml("ds:DigestValue", sha256(body.toString()))).with("URI", "#body"));
        Signature rsa = Signature.getInstance("SHA256withRSA");
        rsa.initSign(c.key);
        rsa.update(signedInfo.toString().getBytes(UTF8));

        Xml token = new Xml("wsse:BinarySecurityToken", Base64.encode(c.cert.getEncoded()))
                .with("wsu:Id", "certificate").with("EncodingType", BASE64).with("ValueType", X509_TOKEN);
        Xml tokenReference = new Xml("wsse:Reference").with("URI", "#certificate").with("ValueType", X509_TOKEN);
        Xml signature = new Xml("ds:Signature", signedInfo,
                new Xml("ds:SignatureValue", Base64.encode(rsa.sign())),
                new Xml("ds:KeyInfo", new Xml("wsse:SecurityTokenReference", tokenReference)));
        Xml envelope = new Xml("s:Envelope",
                new Xml("s:Header", new Xml("wsse:Security", token, signature).with("s:mustUnderstand", "1")), body);

        byte[] xml = envelope.toString().getBytes(UTF8);
        if (xml.length > SIZE_LIMIT) throw new IllegalStateException("Message has " + xml.length + " bytes");
        return new Message(uuid, xml);
    }

    private static Xml algorithm(String element, String uri) {
        return new Xml(element).with("Algorithm", uri);
    }

    private static String sha256(String s) throws Exception {
        return Base64.encode(MessageDigest.getInstance("SHA-256").digest(s.getBytes(UTF8)));
    }
}
