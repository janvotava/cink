package cz.cink.eet;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** One call is one POST. Retries belong to the queue, not to the HTTP library. */
public final class Client {
    private static final String PLAYGROUND = "https://pg.trzbyeet.gov.cz/eet/services/EETServiceSOAP/v4";
    private static final String PRODUCTION = "https://trzbyeet.gov.cz/eet/services/EETServiceSOAP/v4";
    private static final int MAX_RESPONSE = 64 * 1024;

    private Client() {}

    public static Response send(Message m, boolean playground, boolean verifyOnly, int timeoutMs) {
        return send(m, playground ? PLAYGROUND : PRODUCTION, playground, verifyOnly, timeoutMs);
    }

    static Response send(Message m, String url, boolean playground, boolean verifyOnly, int timeoutMs) {
        HttpURLConnection c = null;
        boolean sent = false;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            // A fixed length body is not buffered, so Android cannot silently repeat the POST.
            c.setFixedLengthStreamingMode(m.xml.length);
            c.setRequestProperty("Content-Type", "text/xml; charset=utf-8");
            c.setRequestProperty("SOAPAction", "http://fs.gov.cz/eet/OdeslaniTrzby");
            c.setRequestProperty("Connection", "close");
            c.setRequestProperty("Accept-Encoding", "identity");
            OutputStream o = c.getOutputStream();
            sent = true;
            o.write(m.xml);
            o.close();
            int http = c.getResponseCode();
            return Response.parse(http, read(http >= 400 ? c.getErrorStream() : c.getInputStream()), m.uuid,
                    playground, verifyOnly);
        } catch (IOException e) {
            String reason = e.getClass().getSimpleName() + ": " + e.getMessage();
            return sent ? Response.retry(reason) : Response.notSent(reason);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        if (in == null) return o.toByteArray();
        byte[] b = new byte[4096];
        for (int n; (n = in.read(b)) > 0; ) {
            o.write(b, 0, n);
            if (o.size() > MAX_RESPONSE) throw new IOException("Response too large");
        }
        return o.toByteArray();
    }
}
