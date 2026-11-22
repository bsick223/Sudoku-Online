package edu.usc.sudoku.account;

import java.time.Clock;
import java.time.LocalDateTime;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import edu.usc.sudoku.config.SudokuProperties;
import edu.usc.sudoku.security.Tokens;
import edu.usc.sudoku.web.ApiException;

/**
 * "Forgot password": emails a single-use link that expires after
 * {@code sudoku.security.password-reset-validity}. The response never reveals whether an email
 * belongs to an account.
 */
@Service
public class PasswordResetService {

    private final UserRepository users;
    private final ResetTokenRepository tokens;
    private final CredentialPolicy policy;
    private final PasswordEncoder encoder;
    private final TransactionTemplate transactions;
    private final DevMailbox mailbox;
    private final SudokuProperties properties;
    private final Clock clock;

    public PasswordResetService(UserRepository users, ResetTokenRepository tokens, CredentialPolicy policy,
                                PasswordEncoder encoder, TransactionTemplate transactions, DevMailbox mailbox,
                                SudokuProperties properties, Clock clock) {
        this.users = users;
        this.tokens = tokens;
        this.policy = policy;
        this.encoder = encoder;
        this.transactions = transactions;
        this.mailbox = mailbox;
        this.properties = properties;
        this.clock = clock;
    }

    /** Sends a reset link if an account uses this email; silently does nothing otherwise. */
    public void requestReset(String email, String baseUrl) {
        String address = policy.optionalEmail(email);
        if (address == null) {
            throw ApiException.badRequest("email", "Enter the email connected to your account.");
        }
        users.findByEmail(address).ifPresent(account -> {
            String token = Tokens.newToken();
            LocalDateTime now = LocalDateTime.now(clock);
            tokens.insert(Tokens.sha256(token), account.id(),
                    now.plus(properties.security().passwordResetValidity()), now);
            String link = baseUrl + "/#/reset?token=" + token;
            mailbox.send(account.email(), "Reset your Sudoku Online password", """
                    Hi %s,

                    Someone asked to reset the password for your Sudoku Online account (@%s).
                    Open this link to choose a new password. It works once and expires in %d minutes:

                    %s

                    If you didn't ask for this, you can ignore this email.""".formatted(
                    account.displayName(), account.username(),
                    properties.security().passwordResetValidity().toMinutes(), link));
        });
    }

    /**
     * Sets a new password using a reset token. The token, and any other outstanding tokens for the
     * account, stop working afterwards.
     *
     * @throws ApiException 400 if the link is invalid/expired or the password breaks the rules
     */
    public void resetPassword(String token, String newPassword) {
        LocalDateTime now = LocalDateTime.now(clock);
        Long userId = Tokens.looksValid(token) ? tokens.findUsable(Tokens.sha256(token), now).orElse(null) : null;
        if (userId == null) {
            throw ApiException.badRequest("token", "This reset link is invalid or has expired. Request a new one.");
        }
        UserAccount account = users.findById(userId).orElseThrow(() -> ApiException.notFound("Player not found."));
        String password = policy.requirePassword(newPassword, account.username());
        String hash = encoder.encode(password);
        transactions.executeWithoutResult(status -> {
            users.updatePassword(userId, hash);
            tokens.useAll(userId, now);
        });
    }
}
