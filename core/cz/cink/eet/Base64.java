package cz.cink.eet;

/** java.util.Base64 needs Android 8 and android.util.Base64 is missing in desktop tests. */
final class Base64 {
    private static final char[] A = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    private Base64() {}

    static String encode(byte[] b) {
        StringBuilder s = new StringBuilder((b.length + 2) / 3 * 4);
        for (int i = 0; i < b.length; i += 3) {
            int n = (b[i] & 255) << 16 | (i + 1 < b.length ? (b[i + 1] & 255) << 8 : 0)
                    | (i + 2 < b.length ? b[i + 2] & 255 : 0);
            s.append(A[n >> 18]).append(A[n >> 12 & 63]);
            s.append(i + 1 < b.length ? A[n >> 6 & 63] : '=').append(i + 2 < b.length ? A[n & 63] : '=');
        }
        return s.toString();
    }
}
