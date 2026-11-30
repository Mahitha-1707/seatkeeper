package com.seatkeeper.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.seatkeeper.common.ApiException;
import com.seatkeeper.common.Times;
import com.seatkeeper.email.EmailOutbox;
import com.seatkeeper.email.EmailTemplates;

/**
 * Email codes for two purposes, sharing hashing, limits and the outbox:
 * - signup: start (send code) -> verify (code becomes a single-use enrollment grant)
 *   -> complete (grant + password create the account atomically);
 * - password reset: start (send code if the account exists) -> verify (single-use reset grant)
 *   -> complete (new password, every session revoked, notice email, fresh session).
 *
 * Codes come from SecureRandom and only HMAC-SHA256(key, challengeId|email|purpose|code) is
 * stored; the key is a secret (OTP_HMAC_KEY). Limits are enforced in MySQL under a named lock
 * per email, so they hold across replicas: a resend cooldown, a cap on sends per email and per
 * IP per hour (resends count, so resending never resets the budget), and a cap on wrong guesses
 * per challenge. Responses never reveal whether an email already has an account.
 * Codes, grants and passwords are never logged or returned.
 */
@Service
public class OtpService {

    static final String PURPOSE_SIGNUP = "SIGNUP";
    static final String PURPOSE_RESET = "PASSWORD_RESET";
    private static final Pattern CODE = Pattern.compile("^\\d{6}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final AuthService auth;
    private final EmailOutbox outbox;
    private final boolean enabled;
    private final boolean resetEnabled;
    private final byte[] hmacKey;
    private final int codeTtlSeconds;
    private final int resendCooldownSeconds;
    private final int maxAttempts;
    private final int maxSendsPerEmail;
    private final int maxSendsPerIp;
    private final int grantTtlSeconds;

    public OtpService(JdbcTemplate jdbc, PasswordEncoder encoder, AuthService auth, EmailOutbox outbox,
                      @Value("${app.otp.enabled:false}") boolean enabled,
                      @Value("${app.otp.reset-enabled:false}") boolean resetEnabled,
                      @Value("${app.otp.hmac-key:}") String hmacKey,
                      @Value("${app.otp.code-ttl-seconds:600}") int codeTtlSeconds,
                      @Value("${app.otp.resend-cooldown-seconds:60}") int resendCooldownSeconds,
                      @Value("${app.otp.max-attempts:5}") int maxAttempts,
                      @Value("${app.otp.max-sends-per-email-per-hour:5}") int maxSendsPerEmail,
                      @Value("${app.otp.max-sends-per-ip-per-hour:20}") int maxSendsPerIp,
                      @Value("${app.otp.grant-ttl-seconds:900}") int grantTtlSeconds) {
        if ((enabled || resetEnabled) && (hmacKey == null || hmacKey.length() < 32)) {
            throw new IllegalStateException("Email codes (signup or password reset) require OTP_HMAC_KEY of at least 32 characters");
        }
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.auth = auth;
        this.outbox = outbox;
        this.enabled = enabled;
        this.resetEnabled = resetEnabled;
        this.hmacKey = hmacKey == null ? new byte[0] : hmacKey.getBytes(StandardCharsets.UTF_8);
        this.codeTtlSeconds = codeTtlSeconds;
        this.resendCooldownSeconds = resendCooldownSeconds;
        this.maxAttempts = maxAttempts;
        this.maxSendsPerEmail = maxSendsPerEmail;
        this.maxSendsPerIp = maxSendsPerIp;
        this.grantTtlSeconds = grantTtlSeconds;
    }

    /** Signup needs an emailed code (EMAIL_VERIFICATION_ENABLED). */
    public boolean enabled() {
        return enabled;
    }

    /** Password reset by emailed code is offered (PASSWORD_RESET_ENABLED; follows signup codes by default). */
    public boolean resetEnabled() {
        return resetEnabled;
    }

    public record StartResult(long challengeId, String maskedEmail, Instant expiresAt, Instant resendAvailableAt,
                              Instant serverTime) {
    }

    public record VerifyResult(String enrollmentToken, String maskedEmail, String displayName, Instant expiresAt) {
    }

    public record ResetVerifyResult(String resetToken, String maskedEmail, Instant expiresAt) {
    }

    record Challenge(long id, String email, String displayName, String digest, LocalDateTime expiresAt, int attempts,
                     int maxAttempts, LocalDateTime consumedAt, LocalDateTime supersededAt) {
    }

    // ------------------------------------------------------------------ start / resend

    @Transactional
    public StartResult start(String rawName, String rawEmail, String ip) {
        require(PURPOSE_SIGNUP);
        String email = AuthService.normaliseEmail(rawEmail);
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty() || name.length() > 100) {
            throw ApiException.badRequest("INVALID_NAME", "Enter your name (up to 100 characters).");
        }
        return issue(email, name, ip, PURPOSE_SIGNUP);
    }

    @Transactional
    public StartResult resend(long challengeId, String ip) {
        return resend(challengeId, ip, PURPOSE_SIGNUP);
    }

    /** Same response whether or not the email has an account; a code is only sent when it does. */
    @Transactional
    public StartResult startReset(String rawEmail, String ip) {
        require(PURPOSE_RESET);
        return issue(AuthService.normaliseEmail(rawEmail), "", ip, PURPOSE_RESET);
    }

    @Transactional
    public StartResult resendReset(long challengeId, String ip) {
        return resend(challengeId, ip, PURPOSE_RESET);
    }

    private StartResult resend(long challengeId, String ip, String purpose) {
        require(purpose);
        Challenge c = find(challengeId, false, purpose)
                .orElseThrow(() -> ApiException.notFound("CHALLENGE_NOT_FOUND", "Start again: enter your email."));
        return issue(c.email(), c.displayName(), ip, purpose);
    }

    private StartResult issue(String email, String name, String ip, String purpose) {
        lockEmail(email);
        LocalDateTime now = dbNow();

        // Resend cooldown, per email.
        // MAX() over no rows is a single NULL; queryForObject returns null for it.
        LocalDateTime last = jdbc.queryForObject("SELECT MAX(created_at) FROM email_challenges WHERE email = ? AND purpose = ?",
                LocalDateTime.class, email, purpose);
        if (last != null && last.plusSeconds(resendCooldownSeconds).isAfter(now)) {
            throw tooMany("RESEND_COOLDOWN", "Wait a moment before requesting another code.",
                    Duration.between(now, last.plusSeconds(resendCooldownSeconds)));
        }
        // Aggregate budgets over the last hour, shared by both purposes. Every send counts, including resends.
        LocalDateTime hourAgo = now.minusHours(1);
        checkBudget("SELECT COUNT(*), MIN(created_at) FROM email_challenges WHERE email = ? AND created_at > ?",
                email, hourAgo, maxSendsPerEmail, now);
        if (ip != null) {
            checkBudget("SELECT COUNT(*), MIN(created_at) FROM email_challenges WHERE request_ip = ? AND created_at > ?",
                    ip, hourAgo, maxSendsPerIp, now);
        }

        // A new code invalidates every earlier unused code for this email.
        jdbc.update("UPDATE email_challenges SET superseded_at = ? WHERE email = ? AND purpose = ?"
                + " AND consumed_at IS NULL AND superseded_at IS NULL", now, email, purpose);

        String accountName = jdbc.query("SELECT display_name FROM users WHERE email = ?",
                (rs, i) -> rs.getString(1), email).stream().findFirst().orElse(null);
        boolean accountExists = accountName != null;
        boolean reset = PURPOSE_RESET.equals(purpose);
        if (reset && accountExists) {
            name = accountName;
        }
        // Signup sends a code only for a new email; reset only for an existing account.
        boolean sendCode = reset ? accountExists : !accountExists;
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        LocalDateTime expiresAt = now.plusSeconds(codeTtlSeconds);

        String finalName = name;
        var keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement("""
                    INSERT INTO email_challenges (purpose, email, display_name, code_digest, request_ip, created_at,
                                                  expires_at, max_attempts)
                    VALUES (?, ?, ?, REPEAT('0', 64), ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, purpose);
            ps.setString(2, email);
            ps.setString(3, finalName);
            ps.setString(4, ip);
            ps.setObject(5, now);
            ps.setObject(6, expiresAt);
            ps.setInt(7, maxAttempts);
            return ps;
        }, keys);
        long id = keys.getKey().longValue();
        // When no code is sent, the stored digest is of a code nobody ever sees, so it cannot be verified.
        String digestCode = sendCode ? code : String.format("%06d", RANDOM.nextInt(1_000_000));
        jdbc.update("UPDATE email_challenges SET code_digest = ? WHERE id = ?",
                digest(id, email, purpose, digestCode), id);

        if (reset) {
            if (sendCode) {
                outbox.enqueue("RESET_CODE", EmailTemplates.passwordResetCode(email, name, code, codeTtlSeconds / 60), id);
            }
            // No account: nothing is sent, so this endpoint cannot be used to email arbitrary addresses.
        } else if (accountExists) {
            outbox.enqueue("ACCOUNT_EXISTS", EmailTemplates.accountExists(email), null);
        } else {
            outbox.enqueue("SIGNUP_CODE", EmailTemplates.signupCode(email, name, code, codeTtlSeconds / 60), id);
        }
        return new StartResult(id, mask(email), Times.utc(expiresAt),
                Times.utc(now.plusSeconds(resendCooldownSeconds)), Times.utc(now));
    }

    // ------------------------------------------------------------------ verify

    /** Wrong guesses are counted even though the call fails, hence noRollbackFor. */
    @Transactional(noRollbackFor = ApiException.class)
    public VerifyResult verify(long challengeId, String code) {
        Challenge c = checkCode(challengeId, code, PURPOSE_SIGNUP);
        LocalDateTime now = dbNow();
        String grant = Tokens.newToken();
        LocalDateTime grantExpires = now.plusSeconds(grantTtlSeconds);
        jdbc.update("""
                INSERT INTO enrollment_grants (token_hash, challenge_id, email, display_name, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, Tokens.hash(grant), c.id(), c.email(), c.displayName(), now, grantExpires);
        return new VerifyResult(grant, mask(c.email()), c.displayName(), Times.utc(grantExpires));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public ResetVerifyResult verifyReset(long challengeId, String code) {
        Challenge c = checkCode(challengeId, code, PURPOSE_RESET);
        LocalDateTime now = dbNow();
        // A matching code was only ever sent to an existing account; it may have been deleted since.
        Long userId = jdbc.query("SELECT id FROM users WHERE email = ?", (rs, i) -> rs.getLong(1), c.email())
                .stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("CHALLENGE_NOT_FOUND", "Start again: enter your email."));
        String grant = Tokens.newToken();
        LocalDateTime grantExpires = now.plusSeconds(grantTtlSeconds);
        jdbc.update("""
                INSERT INTO password_reset_grants (token_hash, challenge_id, user_id, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?)
                """, Tokens.hash(grant), c.id(), userId, now, grantExpires);
        return new ResetVerifyResult(grant, mask(c.email()), Times.utc(grantExpires));
    }

    /** Checks and consumes a code; a wrong guess is counted against the challenge. */
    private Challenge checkCode(long challengeId, String code, String purpose) {
        require(purpose);
        Challenge c = find(challengeId, true, purpose)
                .orElseThrow(() -> ApiException.notFound("CHALLENGE_NOT_FOUND", "Start again: enter your email."));
        LocalDateTime now = dbNow();
        if (c.consumedAt() != null) {
            throw ApiException.conflict("CODE_ALREADY_USED", "This code was already used. Request a new one.");
        }
        if (c.supersededAt() != null) {
            throw ApiException.conflict("CODE_REPLACED", "A newer code was sent. Use the latest code.");
        }
        if (!c.expiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.GONE, "CODE_EXPIRED", "This code has expired. Request a new one.");
        }
        if (c.attempts() >= c.maxAttempts()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS",
                    "Too many wrong codes. Request a new code.");
        }
        jdbc.update("UPDATE email_challenges SET attempts = attempts + 1 WHERE id = ?", c.id());
        boolean match = code != null && CODE.matcher(code.trim()).matches()
                && MessageDigest.isEqual(digest(c.id(), c.email(), purpose, code.trim()).getBytes(StandardCharsets.UTF_8),
                        c.digest().getBytes(StandardCharsets.UTF_8));
        if (!match) {
            int left = c.maxAttempts() - c.attempts() - 1;
            if (left <= 0) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS",
                        "Too many wrong codes. Request a new code.");
            }
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CODE", "That code is not right.",
                    Map.of("attemptsLeft", left));
        }
        int consumed = jdbc.update("UPDATE email_challenges SET consumed_at = ? WHERE id = ? AND consumed_at IS NULL",
                now, c.id());
        if (consumed != 1) {
            throw ApiException.conflict("CODE_ALREADY_USED", "This code was already used. Request a new one.");
        }
        return c;
    }

    // ------------------------------------------------------------------ complete

    /** Consumes the grant and creates the account in one transaction, with the role chosen at signup. */
    @Transactional
    public AuthService.Session complete(String grant, String password, String requestedRole) {
        require(PURPOSE_SIGNUP);
        String role = AuthService.signupRole(requestedRole);
        AuthService.validatePassword(password);
        if (grant == null || grant.isBlank() || grant.length() > 200) {
            throw ApiException.badRequest("INVALID_ENROLLMENT", "Verify your email again.");
        }
        String hash = Tokens.hash(grant.trim());
        record Grant(String email, String name, LocalDateTime expiresAt, LocalDateTime consumedAt) {
        }
        Grant g = jdbc.query("SELECT email, display_name, expires_at, consumed_at FROM enrollment_grants"
                        + " WHERE token_hash = ? FOR UPDATE",
                (rs, i) -> new Grant(rs.getString("email"), rs.getString("display_name"),
                        rs.getObject("expires_at", LocalDateTime.class), rs.getObject("consumed_at", LocalDateTime.class)),
                hash).stream().findFirst()
                .orElseThrow(() -> ApiException.badRequest("INVALID_ENROLLMENT", "Verify your email again."));
        LocalDateTime now = dbNow();
        if (g.consumedAt() != null) {
            throw ApiException.conflict("ENROLLMENT_USED", "This sign-up was already completed. Log in instead.");
        }
        if (!g.expiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.GONE, "ENROLLMENT_EXPIRED", "This step timed out. Verify your email again.");
        }
        jdbc.update("UPDATE enrollment_grants SET consumed_at = ? WHERE token_hash = ? AND consumed_at IS NULL", now, hash);
        long userId;
        try {
            var keys = new GeneratedKeyHolder();
            jdbc.update(con -> {
                var ps = con.prepareStatement("""
                        INSERT INTO users (email, display_name, password_hash, role, email_verified_at, created_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """, Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, g.email());
                ps.setString(2, g.name());
                ps.setString(3, encoder.encode(password));
                ps.setString(4, role);
                ps.setObject(5, now);
                ps.setObject(6, now);
                return ps;
            }, keys);
            userId = keys.getKey().longValue();
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists. Log in instead.");
        }
        AuthUser user = new AuthUser(userId, g.email(), g.name(), role);
        return new AuthService.Session(auth.issueToken(userId), user);
    }

    /**
     * Consumes the reset grant and sets the new password in one transaction. Every existing session
     * is revoked, the address counts as verified (the owner just proved it), and a notice email is queued.
     */
    @Transactional
    public AuthService.Session completeReset(String grant, String password) {
        require(PURPOSE_RESET);
        AuthService.validatePassword(password);
        if (grant == null || grant.isBlank() || grant.length() > 200) {
            throw ApiException.badRequest("INVALID_RESET", "Request a new reset code.");
        }
        String hash = Tokens.hash(grant.trim());
        record Grant(long userId, LocalDateTime expiresAt, LocalDateTime consumedAt) {
        }
        Grant g = jdbc.query("SELECT user_id, expires_at, consumed_at FROM password_reset_grants WHERE token_hash = ? FOR UPDATE",
                (rs, i) -> new Grant(rs.getLong("user_id"), rs.getObject("expires_at", LocalDateTime.class),
                        rs.getObject("consumed_at", LocalDateTime.class)), hash).stream().findFirst()
                .orElseThrow(() -> ApiException.badRequest("INVALID_RESET", "Request a new reset code."));
        LocalDateTime now = dbNow();
        if (g.consumedAt() != null) {
            throw ApiException.conflict("RESET_USED", "This reset was already completed. Log in with your new password.");
        }
        if (!g.expiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.GONE, "RESET_EXPIRED", "This step timed out. Request a new reset code.");
        }
        jdbc.update("UPDATE password_reset_grants SET consumed_at = ? WHERE token_hash = ? AND consumed_at IS NULL", now, hash);
        jdbc.update("UPDATE users SET password_hash = ?, email_verified_at = COALESCE(email_verified_at, ?) WHERE id = ?",
                encoder.encode(password), now, g.userId());
        jdbc.update("DELETE FROM auth_tokens WHERE user_id = ?", g.userId());
        AuthUser user = jdbc.queryForObject("SELECT id, email, display_name, role FROM users WHERE id = ?",
                (rs, i) -> new AuthUser(rs.getLong("id"), rs.getString("email"), rs.getString("display_name"),
                        rs.getString("role")), g.userId());
        outbox.enqueue("PASSWORD_CHANGED", EmailTemplates.passwordChanged(user.email(), user.displayName()), null);
        return new AuthService.Session(auth.issueToken(user.id()), user);
    }

    // ------------------------------------------------------------------ helpers

    /** Each flow has its own switch; a switched-off flow answers 404, as if it did not exist. */
    private void require(String purpose) {
        if (PURPOSE_RESET.equals(purpose) ? !resetEnabled : !enabled) {
            throw ApiException.notFound("NOT_FOUND", "Not found.");
        }
    }

    /** MySQL named lock per email, released after commit or rollback; serializes limit checks across replicas. */
    private void lockEmail(String email) {
        String name = "seatkeeper-otp-" + Tokens.hash(email).substring(0, 40);
        Integer got = jdbc.queryForObject("SELECT GET_LOCK(?, 10)", Integer.class, name);
        if (got == null || got != 1) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BUSY_TRY_AGAIN", "Please try again in a moment.");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                jdbc.queryForObject("SELECT RELEASE_LOCK(?)", Integer.class, name);
            }
        });
    }

    private void checkBudget(String sql, String key, LocalDateTime since, int max, LocalDateTime now) {
        List<Object[]> r = jdbc.query(sql, (rs, i) -> new Object[]{rs.getLong(1), rs.getObject(2, LocalDateTime.class)},
                key, since);
        long count = (Long) r.get(0)[0];
        if (count >= max) {
            LocalDateTime oldest = (LocalDateTime) r.get(0)[1];
            throw tooMany("RATE_LIMITED", "Too many codes requested. Try again later.",
                    Duration.between(now, oldest.plusHours(1)));
        }
    }

    private static ApiException tooMany(String code, String message, Duration wait) {
        long seconds = Math.max(1, (wait.toMillis() + 999) / 1000);
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, code, message, Map.of("retryAfterSeconds", seconds));
    }

    private java.util.Optional<Challenge> find(long id, boolean forUpdate, String purpose) {
        return jdbc.query("SELECT id, email, display_name, code_digest, expires_at, attempts, max_attempts, consumed_at,"
                        + " superseded_at FROM email_challenges WHERE id = ? AND purpose = ?" + (forUpdate ? " FOR UPDATE" : ""),
                (rs, i) -> new Challenge(rs.getLong("id"), rs.getString("email"), rs.getString("display_name"),
                        rs.getString("code_digest"), rs.getObject("expires_at", LocalDateTime.class), rs.getInt("attempts"),
                        rs.getInt("max_attempts"), rs.getObject("consumed_at", LocalDateTime.class),
                        rs.getObject("superseded_at", LocalDateTime.class)), id, purpose).stream().findFirst();
    }

    private LocalDateTime dbNow() {
        return jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
    }

    String digest(long challengeId, String email, String purpose, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacKey, "HmacSHA256"));
            byte[] out = mac.doFinal((challengeId + "|" + email + "|" + purpose + "|" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(out);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** a***@g***.com */
    static String mask(String email) {
        int at = email.indexOf('@');
        String local = email.substring(0, at);
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        String host = dot > 0 ? domain.substring(0, dot) : domain;
        String tld = dot > 0 ? domain.substring(dot) : "";
        return local.charAt(0) + "***@" + host.charAt(0) + "***" + tld;
    }
}
