package cz.cink.eet;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import javax.xml.crypto.NodeSetData;
import javax.xml.crypto.OctetStreamData;
import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.TransformService;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMValidateContext;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** Core tests without libraries. With the argument "live" it also sends test sales to the Playground. */
public final class Tests {
    private static int passed;

    public static void main(String[] a) throws Exception {
        amounts();
        times();
        Credentials c = credentials();
        signature(c);
        client(c);
        message(c);
        responses();
        System.out.println("OK, " + passed + " checks");
        if (a.length > 0 && a[0].equals("live")) live(c);
    }

    private static void amounts() {
        eq("450.00", Amount.wire(45000));
        eq("-187.20", Amount.wire(-18720));
        eq("-0.05", Amount.wire(-5));
        eq("0.00", Amount.wire(0));
        eq("1 250 Kč", Amount.display(125000));
        eq("−1 234 567,05 Kč", Amount.display(-123456705));
        eq(125000L, Amount.parse("1250"));
        eq(8950L, Amount.parse("89,5"));
        eq(8905L, Amount.parse("89,05"));
        eq(8900L, Amount.parse("89,"));
        for (String s : new String[] {"", ",", "-5", "1,234", "12345678", "1 2", "٣"}) eq(-1L, Amount.parse(s));
    }

    private static void times() {
        eq("2027-01-08T21:19:40+01:00", PragueTime.wire(1799439580000L));
        eq("2026-07-01T11:02:18+02:00", PragueTime.wire(1782896538000L));
        // Daylight saving starts on 28 March 2027, so that day has 23 hours.
        long t = 1806228000000L;
        eq("2027-03-28T00:00:00+01:00", PragueTime.wire(PragueTime.startOfDay(t, 0)));
        eq("2027-03-29T00:00:00+02:00", PragueTime.wire(PragueTime.startOfDay(t, 1)));
        eq(23 * 3600_000L, PragueTime.startOfDay(t, 1) - PragueTime.startOfDay(t, 0));
    }

    private static Credentials credentials() throws Exception {
        try (InputStream in = new FileInputStream("app/assets/playground.p12")) {
            Credentials c = Credentials.fromP12(in, "aaaa1111".toCharArray());
            eq("CZ00000019", c.taxpayerId());
            eq(true, c.isPlayground());
            return c;
        }
    }

    /** The canonical form and the signature as seen by the XML security implementation in the JDK. */
    private static void signature(Credentials c) throws Exception {
        String tricky = new Xml("v4:Data", "a<b>&\r", new Xml("ds:X").with("wsu:Id", "1").with("b", "\"\t\n<&>")
                .with("a", "2")).toString();
        eq(tricky, canonical(parse(tricky).getDocumentElement()));

        String d = Message.data("CZ00000019", "303", "CINK1", "K7Q2-000001", 1799439580000L, 35000);
        Message m = Message.sign(c, d, 1799439590000L, true, false);
        eq(true, verifies(c, new String(m.xml, "UTF-8")));
        eq(false, verifies(c, new String(m.xml, "UTF-8").replace("350.00", "950.00")));
    }

    private static boolean verifies(Credentials c, String xml) throws Exception {
        Document doc = parse(xml);
        Element body = (Element) doc.getElementsByTagNameNS("*", "Body").item(0);
        body.setIdAttributeNS(
                "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd", "Id", true);
        DOMValidateContext context = new DOMValidateContext(c.cert.getPublicKey(),
                doc.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature").item(0));
        return XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(context).validate(context);
    }

    private static String canonical(Element e) throws Exception {
        TransformService t = TransformService.getInstance(CanonicalizationMethod.EXCLUSIVE, "DOM");
        t.init(null);
        List<Node> nodes = new ArrayList<>();
        collect(e, nodes);
        OctetStreamData out = (OctetStreamData) t.transform((NodeSetData) nodes::iterator, null);
        return new String(out.getOctetStream().readAllBytes(), "UTF-8");
    }

    private static void collect(Node n, List<Node> nodes) {
        nodes.add(n);
        if (n.getAttributes() != null)
            for (int i = 0; i < n.getAttributes().getLength(); i++) nodes.add(n.getAttributes().item(i));
        for (Node child = n.getFirstChild(); child != null; child = child.getNextSibling()) collect(child, nodes);
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes("UTF-8")));
    }

    private static void message(Credentials c) throws Exception {
        String d = Message.data("CZ00000019", "303", "CINK1", "K7Q2-000001", 1799439580000L, 35000);
        eq("<v4:Data celk_trzba=\"350.00\" dat_trzby=\"2027-01-08T21:19:40+01:00\" eic_popl=\"CZ00000019\" "
                + "id_jednotky=\"303\" id_pokl=\"CINK1\" porad_cis=\"K7Q2-000001\"></v4:Data>", d);
        String x = new String(Message.sign(c, d, 1799439590000L, true, false).xml, "UTF-8");
        eq(true, x.contains(d) && x.contains("prvni_zaslani=\"true\"") && !x.contains("overeni="));
        try {
            Message.data("CZ1", "303", "P", "1", 0, 1);
        } catch (IllegalArgumentException e) {
            passed++;
            return;
        }
        throw new AssertionError("invalid taxpayer id accepted");
    }

    private static void responses() {
        String u = "03965780-6457-4842-bd80-5f9195c0b8c8", pok = "987a6be5-6af5-44f3-b4fc-987654321000-ff";
        String header = "<e:Hlavicka uuid_zpravy=\"" + u + "\" dat_prij=\"2027-03-04T18:25:21+01:00\"/>";
        String accepted = header + "<e:Potvrzeni pok=\"" + pok + "\" test=\"true\"/>";
        Response r = parse(accepted + "<e:Varovani kod_varov=\"1\">EIC</e:Varovani>", u, true, false);
        eq(Response.Status.ACCEPTED, r.status);
        eq(pok, r.pok);
        eq("1: EIC", r.detail);
        // A test confirmation must not pass in production, nor one that belongs to another message.
        eq(Response.Status.RETRY, parse(accepted, u, false, false).status);
        eq(Response.Status.RETRY, parse(accepted, "1" + u.substring(1), true, false).status);
        eq(Response.Status.RETRY, parse(accepted.replace(pok, "x"), u, true, false).status);
        eq(Response.Status.RETRY, parse(accepted + error(3), u, true, false).status);
        eq(Response.Status.RETRY, parse(error(-1), u, true, false).status);
        eq(Response.Status.RETRY, parse(error(8), u, true, false).status);
        eq(Response.Status.RETRY, parse(error(0), u, true, false).status);
        eq(Response.Status.VERIFIED, parse(error(0), u, true, true).status);
        eq(Response.Status.CERTIFICATE, parse(error(4), u, true, false).status);
        eq(Response.Status.REJECTED, parse(error(3), u, true, false).status);
        eq(Response.Status.RETRY, Response.parse(502, "<html>".getBytes(), u, true, false).status);
        eq(Response.Status.RETRY, Response.parse(200, new byte[0], u, true, false).status);
        eq(Response.Status.RETRY, soap("<s:Fault><faultcode>s:Server.Busy</faultcode></s:Fault>", u).status);
        eq(Response.Status.RETRY, soap("<s:Fault><faultcode>s:Client</faultcode></s:Fault>", u).status);
        eq(Response.Status.REJECTED, parse(header + error(3), u, true, false).status);
        eq(Response.Status.RETRY, parse(header + error(3), "1" + u.substring(1), true, false).status);
        eq(Response.Status.RETRY, parse(accepted, u, true, true).status);
        eq(Response.Status.ACCEPTED, parse(accepted.replace(" test=\"true\"", ""), u, false, false).status);
        // Only a clear refusal allows the sale to be cancelled.
        eq(false, parse(error(3), u, true, false).maybeRegistered);
        eq(true, parse(error(-1), u, true, false).maybeRegistered);
    }

    /** Whether the message may have been delivered decides if the sale can still be cancelled. */
    private static void client(Credentials c) throws Exception {
        String d = Message.data("CZ00000019", "303", "CINK1", "1", 1799439580000L, 100);
        final Message m = Message.sign(c, d, 1799439590000L, true, false);
        final int[] requests = {0};
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/ok", e -> {
            boolean same = java.util.Arrays.equals(m.xml, e.getRequestBody().readAllBytes());
            reply(e, 200, envelope("<e:Odpoved xmlns:e=\"http://fs.gov.cz/eet/schema/v4\"><e:Hlavicka uuid_zpravy=\""
                    + (same ? m.uuid : "") + "\"/><e:Potvrzeni test=\"true\""
                    + " pok=\"987a6be5-6af5-44f3-b4fc-987654321000-ff\"/></e:Odpoved>"));
        });
        server.createContext("/redirect", e -> {
            requests[0]++;
            e.getResponseHeaders().set("Location", url + "/ok");
            reply(e, 307, new byte[0]);
        });
        server.createContext("/closed", e -> {
            requests[0]++;
            e.getRequestBody().readAllBytes();
            e.close();
        });
        server.createContext("/large", e -> reply(e, 200, new byte[100_000]));
        server.start();
        try {
            eq(Response.Status.ACCEPTED, Client.send(m, url + "/ok", true, false, 5000).status);
            for (String path : new String[] {"/redirect", "/closed", "/large"}) {
                Response r = Client.send(m, url + path, true, false, 5000);
                eq(Response.Status.RETRY, r.status);
                eq(true, r.maybeRegistered);
            }
            eq(2, requests[0]);
        } finally {
            server.stop(0);
        }
        Response r = Client.send(m, url + "/ok", true, false, 5000);
        eq(Response.Status.RETRY, r.status);
        eq(false, r.maybeRegistered);
    }

    private static void reply(HttpExchange e, int status, byte[] body) throws java.io.IOException {
        e.getRequestBody().readAllBytes();
        e.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        e.getResponseBody().write(body);
        e.close();
    }

    private static String error(int code) {
        return "<e:Chyba kod=\"" + code + "\" test=\"true\">text</e:Chyba>";
    }

    private static Response parse(String content, String uuid, boolean playground, boolean verifyOnly) {
        return Response.parse(200, envelope("<e:Odpoved xmlns:e=\"http://fs.gov.cz/eet/schema/v4\">" + content
                + "</e:Odpoved>"), uuid, playground, verifyOnly);
    }

    private static Response soap(String content, String uuid) {
        return Response.parse(500, envelope(content), uuid, true, false);
    }

    private static byte[] envelope(String content) {
        return ("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>" + content
                + "</s:Body></s:Envelope>").getBytes(Message.UTF8);
    }

    private static void live(Credentials c) throws Exception {
        long now = System.currentTimeMillis();
        String d = Message.data("CZ00000019", "303", "CINK-TEST", "T" + now, now, 12300);
        live("verify only", Response.Status.VERIFIED, Message.sign(c, d, now, true, true), true);
        live("sale", Response.Status.ACCEPTED, Message.sign(c, d, now, true, false), false);
        live("resend", Response.Status.ACCEPTED, Message.sign(c, d, now + 1000, false, false), false);
        String refund = Message.data("CZ00000019", "303", "CINK-TEST", "T" + now + "R", now, -12300);
        live("refund", Response.Status.ACCEPTED, Message.sign(c, refund, now, true, false), false);
        Message m = Message.sign(c, d, now, true, false);
        byte[] forged = new String(m.xml, "UTF-8").replace("\"123.00\"", "\"999.00\"").getBytes("UTF-8");
        System.arraycopy(forged, 0, m.xml, 0, forged.length);
        live("changed after signing", Response.Status.CERTIFICATE, m, false);
    }

    private static void live(String name, Response.Status expected, Message m, boolean verifyOnly) {
        Response r = Client.send(m, true, verifyOnly, 15000);
        System.out.println(name + ": " + r.status + " " + r.pok + " " + r.detail);
        eq(expected, r.status);
    }

    private static void eq(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("expected " + expected + ", got " + actual);
        passed++;
    }
}
