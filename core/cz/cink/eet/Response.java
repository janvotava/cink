package cz.cink.eet;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** EET server response reduced to what the register should do next. */
public final class Response {
    public enum Status {
        /** Registered, we have the confirmation code (POK). */
        ACCEPTED,
        /** A verify-only message passed; nothing was registered. */
        VERIFIED,
        /** Network, outage or unclear response: resend the same data later. */
        RETRY,
        /** Signature or certificate problem: data is fine, the user has to act. */
        CERTIFICATE,
        /** Rejected by the server, resending will not help. */
        REJECTED
    }

    private static final String POK =
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}-[0-9a-fA-F]{2}";

    public final Status status;
    public final String pok;
    /** Server warnings or error text; technical reason for RETRY. May be empty. */
    public final String detail;
    /** The server may have registered the sale even though we have no confirmation. */
    public final boolean maybeRegistered;

    private Response(Status status, String pok, String detail) {
        this(status, pok, detail, status == Status.RETRY);
    }

    private Response(Status status, String pok, String detail, boolean maybeRegistered) {
        this.maybeRegistered = maybeRegistered;
        this.status = status;
        this.pok = pok;
        this.detail = detail;
    }

    /** The connection failed before any part of the message was written. */
    static Response notSent(String reason) {
        return new Response(Status.RETRY, null, reason, false);
    }

    static Response retry(String reason) {
        return new Response(Status.RETRY, null, reason);
    }

    /** The body decides, not the HTTP status. Anything unclear means retry. Never throws. */
    static Response parse(int http, byte[] body, String uuid, boolean playground, boolean verifyOnly) {
        if (http >= 300 && http < 400) return retry("HTTP " + http + " redirect");
        try {
            String s = new String(body, Message.UTF8);
            if (s.contains("<!DOCTYPE") || s.contains("<!ENTITY")) return retry("HTTP " + http + ", unexpected content");
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
            Element envelope = b.parse(new ByteArrayInputStream(body)).getDocumentElement();
            Element soapBody = "Envelope".equals(envelope.getLocalName()) ? child(envelope, "Body") : null;
            if (soapBody == null) return retry("HTTP " + http + ", not SOAP");
            Element fault = child(soapBody, "Fault");
            if (fault != null) return fault(fault);
            Element answer = child(soapBody, "Odpoved");
            return answer == null ? retry("HTTP " + http + ", empty") : answer(answer, uuid, playground, verifyOnly);
        } catch (Exception e) {
            return retry("HTTP " + http + ", unreadable");
        }
    }

    private static Response answer(Element e, String uuid, boolean playground, boolean verifyOnly) {
        Element ok = child(e, "Potvrzeni"), error = child(e, "Chyba"), header = child(e, "Hlavicka");
        if ((ok == null) == (error == null)) return retry("Incomplete response");
        String test = (ok != null ? ok : error).getAttribute("test").trim();
        if ((test.equals("true") || test.equals("1")) != playground) return retry("Response from another environment");
        if (ok != null) {
            String pok = ok.getAttribute("pok");
            if (verifyOnly || header == null || !pok.matches(POK)
                    || !uuid.equalsIgnoreCase(header.getAttribute("uuid_zpravy")))
                return retry("Invalid confirmation");
            StringBuilder warnings = new StringBuilder();
            for (Element w : children(e, "Varovani")) {
                if (warnings.length() > 0) warnings.append('\n');
                warnings.append(w.getAttribute("kod_varov")).append(": ").append(shorten(w.getTextContent()));
            }
            return new Response(Status.ACCEPTED, pok, warnings.toString());
        }
        // Errors do not have to name the message, but must not name another one.
        String about = header == null ? "" : header.getAttribute("uuid_zpravy");
        if (!about.isEmpty() && !uuid.equalsIgnoreCase(about)) return retry("Error for another message");
        int code;
        try {
            code = Integer.parseInt(error.getAttribute("kod").trim());
        } catch (NumberFormatException x) {
            return retry("Invalid error code");
        }
        String detail = code + ": " + shorten(error.getTextContent());
        if (code == 0) return verifyOnly ? new Response(Status.VERIFIED, null, "") : retry("Verified only");
        if (code < 0 || code == 8) return retry(detail);
        return new Response(code == 4 ? Status.CERTIFICATE : Status.REJECTED, null, detail);
    }

    /** Refusals come as Chyba. A fault can be made by any gateway on the way, so it proves nothing. */
    private static Response fault(Element f) {
        Element c = child(f, "faultcode"), s = child(f, "faultstring");
        String code = c == null ? "" : c.getTextContent().trim();
        return retry("SOAP " + shorten(s == null ? code : s.getTextContent()));
    }

    private static String shorten(String s) {
        s = s.trim().replaceAll("\\s+", " ");
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    private static List<Element> children(Element e, String name) {
        List<Element> l = new ArrayList<Element>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element && name.equals(n.getLocalName())) l.add((Element) n);
        return l;
    }

    /** The only child of that name; null if missing or repeated. */
    private static Element child(Element e, String name) {
        List<Element> l = children(e, name);
        return l.size() == 1 ? l.get(0) : null;
    }
}
