package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import com.seatkeeper.email.EmailOutbox;
import com.seatkeeper.email.EmailSender;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * Password reset by emailed code against real MySQL. Same properties and capturing sender as
 * {@link OtpSignupIT}, so both share one Spring context and one list of captured emails.
 */
@TestPropertySource(properties = {
        "app.otp.enabled=true",
        "app.otp.hmac-key=test-only-hmac-key-0123456789abcdef0123456789",
        "app.otp.code-ttl-seconds=60",
        "app.otp.resend-cooldown-seconds=30",
        "app.otp.max-attempts=5",
        "app.otp.max-sends-per-email-per-hour=3",
        "app.otp.max-sends-per-ip-per-hour=4",
        "app.otp.grant-ttl-seconds=60"})
@Import(OtpSignupIT.CapturingMail.class)
class PasswordResetIT extends IntegrationTestBase {

    private static final Pattern CODE = Pattern.compile("password reset code is (\\d{6})");

    @Autowired
    EmailOutbox outbox;

    @Autowired
    PasswordEncoder encoder;

    private String ip;

    /** A random client IP per test: the test database keeps earlier runs' sends, which count against the hourly IP budget. */
    @BeforeEach
    void freshClient() {
        var r = java.util.concurrent.ThreadLocalRandom.current();
        ip = "10." + r.nextInt(256) + "." + r.nextInt(256) + "." + (r.nextInt(254) + 1);
        OtpSignupIT.FAIL_NEXT.set(0);
        drain();
    }

    /**
     * Delivers every due email. Tests move time with SQL instead of sleeping, so a slow machine
     * cannot turn "too soon" into "allowed" or let a code expire mid-test.
     */
    private void drain() {
        for (int i = 0; i < 20; i++) {
            outbox.deliverDue();
            Long due = jdbc.queryForObject("SELECT COUNT(*) FROM email_outbox WHERE status = 'PENDING'"
                    + " AND next_attempt_at <= UTC_TIMESTAMP(6) AND (locked_until IS NULL OR locked_until < UTC_TIMESTAMP(6))",
                    Long.class);
            if (due == null || due == 0) {
                return;
            }
        }
    }

    /** As if the codes for this email had been sent this many seconds earlier (cooldown checks). */
    private void age(String email, int seconds) {
        jdbc.update("UPDATE email_challenges SET created_at = created_at - INTERVAL ? SECOND WHERE email = ?", seconds, email);
    }

    /** As if this code's lifetime had run out. */
    private void expire(long challengeId) {
        jdbc.update("UPDATE email_challenges SET expires_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE id = ?", challengeId);
    }

    private Map<String, String> from() {
        return Map.of("X-Forwarded-For", ip);
    }

    /** An existing account created the way pre-verification accounts were: email_verified_at is NULL. */
    private String existingUser(String prefix, String password) {
        String email = uniqueEmail(prefix);
        jdbc.update("INSERT INTO users (email, display_name, password_hash, role, created_at)"
                + " VALUES (?, 'Reset Person', ?, 'USER', UTC_TIMESTAMP(6))", email, encoder.encode(password));
        return email;
    }

    private Api.Resp login(String email, String password) {
        return api.post("/api/auth/login", null, Map.of("email", email, "password", password), from());
    }

    private Api.Resp start(String email) {
        return api.post("/api/auth/password-reset/start", null, Map.of("email", email), from());
    }

    private Api.Resp verify(long challengeId, String code) {
        return api.post("/api/auth/password-reset/verify", null, Map.of("challengeId", challengeId, "code", code), from());
    }

    private Api.Resp complete(String token, String password) {
        return api.post("/api/auth/password-reset/complete", null, Map.of("resetToken", token, "password", password), from());
    }

    private List<EmailSender.Message> mailTo(String email) {
        drain();
        return OtpSignupIT.SENT.stream().filter(m -> m.to().equals(email)).toList();
    }

    private String latestCode(String email) {
        String code = null;
        for (EmailSender.Message m : mailTo(email)) {
            Matcher matcher = CODE.matcher(m.text());
            if (matcher.find()) {
                code = matcher.group(1);
            }
        }
        return code;
    }

    @Test
    void resetSetsNewPasswordRevokesSessionsAndSendsNotice() {
        String email = existingUser("reset", "old password one");
        String oldToken = login(email, "old password one").json().get("token").asText();
        assertThat(api.get("/api/auth/me", oldToken).status()).isEqualTo(200);

        Api.Resp s = start(email);
        assertThat(s.status()).as(s.raw()).isEqualTo(202);
        long challengeId = s.json().get("challengeId").asLong();
        String code = latestCode(email);
        assertThat(code).isNotNull();
        assertThat(s.raw()).doesNotContain(code);

        Api.Resp v = verify(challengeId, code);
        assertThat(v.status()).as(v.raw()).isEqualTo(200);
        String resetToken = v.json().get("resetToken").asText();
        assertThat(verify(challengeId, code).json().get("error").asText()).isEqualTo("CODE_ALREADY_USED");

        Api.Resp c = complete(resetToken, "new password two");
        assertThat(c.status()).as(c.raw()).isEqualTo(200);
        String newToken = c.json().get("token").asText();
        assertThat(c.json().get("user").get("email").asText()).isEqualTo(email);

        // Old session revoked, new session works, old password refused, new password accepted.
        assertThat(api.get("/api/auth/me", oldToken).status()).isEqualTo(401);
        assertThat(api.get("/api/auth/me", newToken).status()).isEqualTo(200);
        assertThat(login(email, "old password one").status()).isEqualTo(401);
        assertThat(login(email, "new password two").status()).isEqualTo(200);

        // The address now counts as verified, the grant is single use, and the owner is told.
        assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL FROM users WHERE email = ?", Boolean.class, email)).isTrue();
        assertThat(complete(resetToken, "third password three").json().get("error").asText()).isEqualTo("RESET_USED");
        assertThat(mailTo(email)).anyMatch(m -> m.subject().equals("Your SeatKeeper password was changed"));
    }

    @Test
    void unknownEmailGetsTheSameResponseAndNoEmail() {
        String unknown = uniqueEmail("nobody");
        Api.Resp s = start(unknown);
        assertThat(s.status()).as(s.raw()).isEqualTo(202);
        assertThat(s.json().has("challengeId")).isTrue();
        assertThat(s.json().get("maskedEmail").asText()).startsWith(unknown.substring(0, 1) + "***@");
        assertThat(mailTo(unknown)).isEmpty();
        // No code exists that could match.
        Api.Resp v = verify(s.json().get("challengeId").asLong(), "123456");
        assertThat(v.json().get("error").asText()).isEqualTo("INVALID_CODE");
    }

    @Test
    void signupCodeCannotBeUsedForResetAndWrongCodesLock() {
        String email = existingUser("reset-lock", "old password one");
        long challengeId = start(email).json().get("challengeId").asLong();
        String code = latestCode(email);
        // A reset challenge id is not a signup challenge.
        Api.Resp cross = api.post("/api/auth/signup/verify", null, Map.of("challengeId", challengeId, "code", code), from());
        assertThat(cross.json().get("error").asText()).isEqualTo("CHALLENGE_NOT_FOUND");

        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 4; i >= 1; i--) {
            Api.Resp r = verify(challengeId, wrong);
            assertThat(r.json().get("attemptsLeft").asInt()).isEqualTo(i);
        }
        assertThat(verify(challengeId, wrong).json().get("error").asText()).isEqualTo("TOO_MANY_ATTEMPTS");
        assertThat(verify(challengeId, code).json().get("error").asText()).isEqualTo("TOO_MANY_ATTEMPTS");
        assertThat(login(email, "old password one").status()).isEqualTo(200);
    }

    @Test
    void resendReplacesCodeAndBudgetIsSharedWithSignup() {
        String email = existingUser("reset-budget", "old password one");
        long first = start(email).json().get("challengeId").asLong();
        String firstCode = latestCode(email);
        assertThat(api.post("/api/auth/password-reset/resend", null, Map.of("challengeId", first), from())
                .json().get("error").asText()).isEqualTo("RESEND_COOLDOWN");
        age(email, 31);
        Api.Resp again = api.post("/api/auth/password-reset/resend", null, Map.of("challengeId", first), from());
        assertThat(again.status()).as(again.raw()).isEqualTo(202);
        assertThat(verify(first, firstCode).json().get("error").asText()).isEqualTo("CODE_REPLACED");

        // Two reset sends so far; a signup attempt for the same email is the third and last in the hour.
        age(email, 31);
        assertThat(api.post("/api/auth/signup/start", null, Map.of("name", "X", "email", email), from()).status()).isEqualTo(202);
        age(email, 31);
        Api.Resp over = start(email);
        assertThat(over.status()).isEqualTo(429);
        assertThat(over.json().get("error").asText()).isEqualTo("RATE_LIMITED");
    }

    @Test
    void expiredCodeAndBadPasswordAreRefused() {
        String email = existingUser("reset-exp", "old password one");
        long id = start(email).json().get("challengeId").asLong();
        String code = latestCode(email);
        Api.Resp v = verify(id, code);
        String token = v.json().get("resetToken").asText();
        assertThat(complete(token, "short").json().get("error").asText()).isEqualTo("INVALID_PASSWORD");
        assertThat(complete("not-a-real-token", "a fine new password").json().get("error").asText()).isEqualTo("INVALID_RESET");

        age(email, 31);
        long id2 = start(email).json().get("challengeId").asLong();
        String code2 = latestCode(email);
        expire(id2);
        assertThat(verify(id2, code2).json().get("error").asText()).isEqualTo("CODE_EXPIRED");
        assertThat(login(email, "old password one").status()).isEqualTo(200);
    }
}
