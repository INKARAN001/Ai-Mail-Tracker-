package app.mailtracker.api.auth;

import app.mailtracker.common.crypto.TokenCipher;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns a finished Google sign-in into a user row plus a connected Gmail account.
 * Sign-in and Gmail connect are one consent, so the Gmail address is the Google account's address.
 */
@Service
public class AccountLinkService {

    private final UserRepository users;
    private final MailAccountRepository accounts;
    private final TokenCipher cipher;

    public AccountLinkService(UserRepository users, MailAccountRepository accounts, TokenCipher cipher) {
        this.users = users;
        this.accounts = accounts;
        this.cipher = cipher;
    }

    /** @param hasRefreshToken whether a usable refresh token is now stored for background sync. */
    public record Linked(User user, boolean hasRefreshToken) {}

    /**
     * @param refreshToken may be null: Google omits it when consent was already given.
     *                     The stored token is then kept as it is.
     */
    @Transactional
    public Linked link(String googleSubject, String email, String name, String refreshToken) {
        User user = users.findByGoogleSubject(googleSubject)
                .orElseGet(() -> users.save(new User(googleSubject, email, name)));
        user.setEmail(email);
        if (name != null) {
            user.setName(name);
        }

        MailAccount account = accounts.findByUserId(user.getId())
                .orElseGet(() -> accounts.save(new MailAccount(user.getId(), email)));
        if (refreshToken != null) {
            account.updateRefreshToken(cipher.encrypt(refreshToken));
        } else if (account.getRefreshTokenEnc() == null) {
            account.setStatus(MailAccount.Status.NEEDS_REAUTH);
        }
        return new Linked(user, account.getRefreshTokenEnc() != null);
    }
}
