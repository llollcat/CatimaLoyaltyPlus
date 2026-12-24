package protect.card_locker.webauth;

public class WebAuthException extends Exception {
    public final boolean limitExceeded;

    public WebAuthException(String message) {
        this(message, false);
    }

    public WebAuthException(String message, boolean limitExceeded) {
        super(message);
        this.limitExceeded = limitExceeded;
    }
}
