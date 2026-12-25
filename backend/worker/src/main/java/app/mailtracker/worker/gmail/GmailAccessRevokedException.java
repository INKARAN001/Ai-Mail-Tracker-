package app.mailtracker.worker.gmail;

/**
 * Google refused the stored refresh token, or the token lacks Gmail access: the user has to
 * sign in again. Retrying will not help.
 */
public class GmailAccessRevokedException extends RuntimeException {

    public GmailAccessRevokedException(String reason) {
        super(reason);
    }
}
