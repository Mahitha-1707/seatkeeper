package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.email.EmailOutbox;
import com.seatkeeper.email.EmailSender;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * Email OTP signup against real MySQL. Mail goes to an in-memory capturing sender (test only),
 * delivered through the real transactional outbox. Each test uses its own email and a unique
 * client IP (X-Forwarded-For) so per-email and per-IP budgets do not interfere across tests.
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
class OtpSignupIT extends IntegrationTestBase {

    static final List<EmailSender.Message> SENT = new CopyOnWriteArrayList<>();
    static final AtomicInteger FAIL_NEXT = new AtomicInteger();
    private static final Pattern CODE = Pattern.compile("verification code is (\\d{6})");

    @TestConfiguration
    static class CapturingMail {
        @Bean
        @Primary
        EmailSender capturingSender() {
            return new EmailSender() {
                @Override
                public void send(Message m) throws DeliveryException {
                    if (FAIL_NEXT.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
                        throw new DeliveryException("simulated outage", true, null);
                    }
                    SENT.add(m);
                }

                @Override
                public String name() {
                    return "capture";
                }
            };
        }
    }

    @Autowired
    EmailOutbox outbox;

    private String ip;

    @BeforeEach
    void freshClient() {
        ip = "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250 + 1);
        // Earlier tests leave undelivered emails; deliver them now so a simulated outage hits only this test's email.
        FAIL_NEXT.set(0);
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

    private Api.Resp start(String email) {
        return api.post("/api/auth/signup/start", null, Map.of("name", "Test Person", "email", email), from());
    }

    private Api.Resp verify(long challengeId, String code) {
        return api.post("/api/auth/signup/verify", null, Map.of("challengeId", challengeId, "code", code), from());
    }

    private Api.Resp complete(String grant, String password) {
        return api.post("/api/auth/signup/complete", null, Map.of("enrollmentToken", grant, "password", password), from());
    }

    /** Delivers the outbox and returns the latest code sent to this address. */
    private String latestCode(String email) {
        drain();
        String code = null;
        for (EmailSender.Message m : SENT) {
            Matcher matcher = CODE.matcher(m.text());
            if (m.to().equals(email) && matcher.find()) {
                code = matcher.group(1);
            }
        }
        return code;
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    @Test
    void fullSignupCreatesAVerifiedUserAndLegacySignupIsClosed() {
        String email = uniqueEmail("otp");
        Api.Resp s = start(email);
        assertThat(s.status()).as(s.raw()).isEqualTo(202);
        long challengeId = s.json().get("challengeId").asLong();
        assertThat(s.json().get("maskedEmail").asText()).startsWith(email.substring(0, 1) + "***@");
        String code = latestCode(email);
        assertThat(code).isNotNull();
        assertThat(s.raw()).doesNotContain(code);

        Api.Resp v = verify(challengeId, code);
        assertThat(v.status()).as(v.raw()).isEqualTo(200);
        String grant = v.json().get("enrollmentToken").asText();
        assertThat(verify(challengeId, code).json().get("error").asText()).isEqualTo("CODE_ALREADY_USED");

        Api.Resp c = complete(grant, "a long passphrase that is fine");
        assertThat(c.status()).as(c.raw()).isEqualTo(201);
        assertThat(c.json().get("user").get("role").asText()).isEqualTo("USER");
        String token = c.json().get("token").asText();
        assertThat(api.get("/api/auth/me", token).json().get("email").asText()).isEqualTo(email);
        assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL FROM users WHERE email = ?", Boolean.class, email)).isTrue();

        assertThat(complete(grant, "another passphrase here").json().get("error").asText()).isEqualTo("ENROLLMENT_USED");
        Api.Resp legacy = api.post("/api/auth/signup", null, Map.of("email", uniqueEmail("legacy"), "password", "correct-horse-1"));
        assertThat(legacy.status()).isEqualTo(403);
        assertThat(legacy.json().get("error").asText()).isEqualTo("VERIFICATION_REQUIRED");
        assertThat(api.get("/api/auth/config", null).json().get("emailVerification").asBoolean()).isTrue();
    }

    @Test
    void verifiedSignupUsesTheRoleChosenAtTheLastStep() {
        String email = uniqueEmail("otp-org");
        long id = start(email).json().get("challengeId").asLong();
        String grant = verify(id, latestCode(email)).json().get("enrollmentToken").asText();
        Api.Resp bad = api.post("/api/auth/signup/complete", null,
                Map.of("enrollmentToken", grant, "password", "a long passphrase that is fine", "role", "ADMIN"), from());
        assertThat(bad.json().get("error").asText()).isEqualTo("INVALID_ROLE");
        // A refused role does not use up the grant.
        Api.Resp ok = api.post("/api/auth/signup/complete", null,
                Map.of("enrollmentToken", grant, "password", "a long passphrase that is fine", "role", "ORGANISER"), from());
        assertThat(ok.status()).as(ok.raw()).isEqualTo(201);
        assertThat(ok.json().get("user").get("role").asText()).isEqualTo("ORGANISER");
    }

    @Test
    void wrongCodesAreCountedAndLockTheChallenge() {
        String email = uniqueEmail("guess");
        long id = start(email).json().get("challengeId").asLong();
        String code = latestCode(email);
        for (int left = 4; left >= 1; left--) {
            Api.Resp r = verify(id, wrong(code));
            assertThat(r.json().get("error").asText()).isEqualTo("INVALID_CODE");
            assertThat(r.json().get("attemptsLeft").asInt()).isEqualTo(left);
        }
        assertThat(verify(id, wrong(code)).json().get("error").asText()).isEqualTo("TOO_MANY_ATTEMPTS");
        assertThat(verify(id, code).json().get("error").asText()).isEqualTo("TOO_MANY_ATTEMPTS");
        assertThat(verify(id, "12ab").json().get("error").asText()).isEqualTo("TOO_MANY_ATTEMPTS");
    }

    @Test
    void resendHasACooldownReplacesTheOldCodeAndNeverResetsTheBudget() throws Exception {
        String email = uniqueEmail("resend");
        long first = start(email).json().get("challengeId").asLong();
        String firstCode = latestCode(email);

        Api.Resp tooSoon = api.post("/api/auth/signup/resend", null, Map.of("challengeId", first), from());
        assertThat(tooSoon.status()).isEqualTo(429);
        assertThat(tooSoon.json().get("error").asText()).isEqualTo("RESEND_COOLDOWN");

        age(email, 31);
        long second = api.post("/api/auth/signup/resend", null, Map.of("challengeId", first), from()).json().get("challengeId").asLong();
        String secondCode = latestCode(email);
        assertThat(verify(first, firstCode).json().get("error").asText()).isEqualTo("CODE_REPLACED");

        age(email, 31);
        assertThat(api.post("/api/auth/signup/resend", null, Map.of("challengeId", second), from()).status()).isEqualTo(202);
        age(email, 31);
        Api.Resp fourth = api.post("/api/auth/signup/resend", null, Map.of("challengeId", second), from());
        assertThat(fourth.status()).isEqualTo(429);
        assertThat(fourth.json().get("error").asText()).isEqualTo("RATE_LIMITED");
        // Starting over with the same email does not reset the budget either.
        assertThat(start(email).json().get("error").asText()).isEqualTo("RATE_LIMITED");
        assertThat(secondCode).isNotNull();
    }

    @Test
    void perIpBudgetAppliesAcrossDifferentEmails() {
        for (int i = 0; i < 4; i++) {
            assertThat(start(uniqueEmail("ip" + i)).status()).isEqualTo(202);
        }
        Api.Resp fifth = start(uniqueEmail("ip5"));
        assertThat(fifth.status()).isEqualTo(429);
        assertThat(fifth.json().get("error").asText()).isEqualTo("RATE_LIMITED");
    }

    @Test
    void expiredCodeIsRejected() throws Exception {
        String email = uniqueEmail("expire");
        long id = start(email).json().get("challengeId").asLong();
        String code = latestCode(email);
        expire(id);
        Api.Resp r = verify(id, code);
        assertThat(r.status()).isEqualTo(410);
        assertThat(r.json().get("error").asText()).isEqualTo("CODE_EXPIRED");
    }

    @Test
    void existingAccountGetsTheSameResponseAndAnAccountExistsEmailInsteadOfACode() {
        String email = uniqueEmail("exists");
        jdbc.update("INSERT INTO users (email, display_name, password_hash, role, created_at)"
                + " VALUES (?, 'Existing', 'x', 'USER', UTC_TIMESTAMP(6))", email);
        Api.Resp s = start(email);
        assertThat(s.status()).isEqualTo(202);
        assertThat(s.json().has("challengeId")).isTrue();
        assertThat(latestCode(email)).isNull();
        assertThat(SENT.stream().anyMatch(m -> m.to().equals(email) && m.subject().contains("already have"))).isTrue();
        assertThat(verify(s.json().get("challengeId").asLong(), "123456").json().get("error").asText()).isEqualTo("INVALID_CODE");
    }

    @Test
    void concurrentVerifyAndCompleteSucceedExactlyOnce() {
        String email = uniqueEmail("race");
        long id = start(email).json().get("challengeId").asLong();
        String code = latestCode(email);
        List<Api.Resp> verifies = race(5, i -> verify(id, code));
        assertThat(verifies.stream().filter(r -> r.status() == 200)).hasSize(1);
        String grant = verifies.stream().filter(r -> r.status() == 200).findFirst().orElseThrow()
                .json().get("enrollmentToken").asText();
        List<Api.Resp> completes = race(5, i -> complete(grant, "concurrent passphrase " + i));
        assertThat(completes.stream().filter(r -> r.status() == 201)).hasSize(1);
        assertThat(dbCount("SELECT COUNT(*) FROM users WHERE email = ?", email)).isEqualTo(1);
    }

    @Test
    void outboxSkipsReplacedCodesAndRetriesTransientFailures() throws Exception {
        String email = uniqueEmail("outbox");
        long first = start(email).json().get("challengeId").asLong();
        age(email, 31);
        api.post("/api/auth/signup/resend", null, Map.of("challengeId", first), from());
        FAIL_NEXT.set(1);
        outbox.deliverDue();  // first email: replaced, so SKIPPED; second: simulated outage, stays PENDING
        assertThat(jdbc.queryForObject("SELECT status FROM email_outbox WHERE challenge_id = ?", String.class, first))
                .isEqualTo("SKIPPED");
        JsonNode pending = api.get("/api/auth/config", null).json();
        assertThat(pending.get("emailVerification").asBoolean()).isTrue();
        long secondId = jdbc.queryForObject("SELECT MAX(id) FROM email_challenges WHERE email = ?", Long.class, email);
        assertThat(jdbc.queryForObject("SELECT CONCAT(status, ':', attempts) FROM email_outbox WHERE challenge_id = ?",
                String.class, secondId)).isEqualTo("PENDING:1");
        jdbc.update("UPDATE email_outbox SET next_attempt_at = UTC_TIMESTAMP(6) WHERE challenge_id = ?", secondId);
        outbox.deliverDue();
        assertThat(jdbc.queryForObject("SELECT CONCAT(status, ':', attempts) FROM email_outbox WHERE challenge_id = ?",
                String.class, secondId)).isEqualTo("SENT:2");
        assertThat(SENT.stream().filter(m -> m.to().equals(email))).hasSize(1);
    }

    @Test
    void passwordRulesAndUnknownChallengesAreHandled() {
        String email = uniqueEmail("pw");
        long id = start(email).json().get("challengeId").asLong();
        String grant = verify(id, latestCode(email)).json().get("enrollmentToken").asText();
        assertThat(complete(grant, "short").json().get("error").asText()).isEqualTo("INVALID_PASSWORD");
        assertThat(complete(grant, "x".repeat(73)).json().get("error").asText()).isEqualTo("INVALID_PASSWORD");
        assertThat(complete(grant, "a passphrase of exactly fine length").status()).isEqualTo(201);
        assertThat(verify(999_999_999L, "123456").status()).isEqualTo(404);
        assertThat(complete("not-a-grant-" + UUID.randomUUID(), "valid passphrase").json().get("error").asText())
                .isEqualTo("INVALID_ENROLLMENT");
    }
}
