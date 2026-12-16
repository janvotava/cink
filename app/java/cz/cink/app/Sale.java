package cz.cink.app;

final class Sale {
    /** Waiting to be sent, or for a valid certificate. */
    static final int PENDING = 0;
    /** Registered, has a confirmation code. */
    static final int REGISTERED = 1;
    /** Rejected by the server, the user has to act. */
    static final int REJECTED = 2;
    /** Cancelled by the user before it was registered. Kept as a record, counts nowhere. */
    static final int CANCELLED = 3;

    long id;
    boolean playground;
    String number;
    long time;
    long hellers;
    /** Signed-over Data element; never changes once stored. */
    String data;
    int status;
    String pok;
    String detail;
    int attempts;
    /** The server may have registered it although we have no confirmation, so it must not be cancelled. */
    boolean maybeRegistered;
    /** Waits for the user to fix the certificate, not for the server. */
    boolean blocked;
    /** The user has seen the rejection and does not want to be reminded. */
    boolean acknowledged;
    /** Receipt lines in the format of {@link Item#encode}, empty for a plain amount. */
    String items = "";
    /** Id of the sale this one refunds, or 0. */
    long refundOf;
}
