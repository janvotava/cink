package cz.cink.app;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

/** Company lookup in ARES, the public register run by the Ministry of Finance. */
final class Ares {
    private static final String API = "https://ares.gov.cz/ekonomicke-subjekty-v-be/rest/ekonomicke-subjekty/";

    final String company;
    final String street;
    final String city;
    /** Empty unless the company is a registered VAT payer. */
    final String dic;

    private Ares(JSONObject o) throws Exception {
        company = o.getString("obchodniJmeno");
        // ARES returns a DIČ for everyone with a tax number, and a sole trader's contains the birth number.
        // Only VAT payers put it on receipts.
        JSONObject registers = o.optJSONObject("seznamRegistraci");
        boolean vatPayer = registers != null && "AKTIVNI".equals(registers.optString("stavZdrojeDph"));
        dic = vatPayer ? o.optString("dic", "") : "";
        JSONObject a = o.optJSONObject("sidlo");
        if (a == null) a = new JSONObject();
        String number = a.optString("cisloDomovni", "");
        if (a.has("cisloOrientacni"))
            number += "/" + a.optString("cisloOrientacni") + a.optString("cisloOrientacniPismeno", "");
        // Villages without street names use the name of the part of the village.
        street = (a.optString("nazevUlice", a.optString("nazevCastiObce", "")) + " " + number).trim();
        String zip = a.optString("psc", "");
        if (zip.length() == 5) zip = zip.substring(0, 3) + " " + zip.substring(3);
        city = (zip + " " + a.optString("nazevObce", "")).trim();
    }

    /** Returns null if there is no such company. */
    static Ares find(String ico) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API + ico).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(10_000);
        try {
            if (c.getResponseCode() == 404) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return new Ares(new JSONObject(o.toString("UTF-8")));
        } catch (FileNotFoundException e) {
            return null;
        } finally {
            c.disconnect();
        }
    }
}
