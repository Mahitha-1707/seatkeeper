package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import com.seatkeeper.email.EmailOutbox;
import com.seatkeeper.email.EmailSender;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * Signup codes off, password reset on: the setting used while judges script accounts. One-step
 * signup (with an account type) works, the signup-code endpoints are hidden, and reset by
 * emailed code still works end to end.
 */
@TestPropertySource(properties = {
        "app.otp.enabled=false",
        "app.otp.reset-enabled=true",
        "app.otp.hmac-key=test-only-hmac-key-0123456789abcdef0123456789",
        "app.otp.code-ttl-seconds=60",
        "app.otp.resend-cooldown-seconds=30"})
@Import(OtpSignupIT.CapturingMail.class)
class SignupCodesOffResetOnIT extends IntegrationTestBase {

    private static final Pattern CODE = Pattern.compile("password reset code is (\\d{6})");

    @Autowired
    EmailOutbox outbox;

    private Map<String, String> from() {
        var r = java.util.concurrent.ThreadLocalRandom.current();
        return Map.of("X-Forwarded-For", "10." + r.nextInt(256) + "." + r.nextInt(256) + "." + (r.nextInt(254) + 1));
    }

    @Test
    void oneStepSignupWorksSignupCodesAreHiddenAndResetStillWorks() {
        Api.Resp config = api.get("/api/auth/config", null);
        assertThat(config.json().get("emailVerification").asBoolean()).isFalse();
        assertThat(config.json().get("passwordReset").asBoolean()).isTrue();

        // One-step signup, both account types, as a test script would use it.
        String email = uniqueEmail("scripted");
        Api.Resp org = api.post("/api/auth/signup", null, Map.of("email", uniqueEmail("scripted-org"),
                "password", "correct-horse-1", "role", "ORGANISER"));
        assertThat(org.status()).as(org.raw()).isEqualTo(201);
        assertThat(org.json().get("user").get("role").asText()).isEqualTo("ORGANISER");
        Api.Resp att = api.post("/api/auth/signup", null, Map.of("email", email,
                "password", "old password one", "role", "ATTENDEE"));
        assertThat(att.status()).as(att.raw()).isEqualTo(201);

        // The signup-code flow is switched off.
        Api.Resp start = api.post("/api/auth/signup/start", null, Map.of("name", "X", "email", uniqueEmail("x")), from());
        assertThat(start.status()).isEqualTo(404);

        // Password reset by emailed code still works.
        var ip = from();
        Api.Resp rs = api.post("/api/auth/password-reset/start", null, Map.of("email", email), ip);
        assertThat(rs.status()).as(rs.raw()).isEqualTo(202);
        outbox.deliverDue();
        String code = null;
        for (EmailSender.Message m : OtpSignupIT.SENT) {
            Matcher matcher = CODE.matcher(m.text());
            if (m.to().equals(email) && matcher.find()) {
                code = matcher.group(1);
            }
        }
        assertThat(code).isNotNull();
        Api.Resp v = api.post("/api/auth/password-reset/verify", null,
                Map.of("challengeId", rs.json().get("challengeId").asLong(), "code", code), ip);
        assertThat(v.status()).as(v.raw()).isEqualTo(200);
        Api.Resp done = api.post("/api/auth/password-reset/complete", null,
                Map.of("resetToken", v.json().get("resetToken").asText(), "password", "new password two"), ip);
        assertThat(done.status()).as(done.raw()).isEqualTo(200);
        assertThat(api.post("/api/auth/login", null, Map.of("email", email, "password", "new password two")).status())
                .isEqualTo(200);
    }
}
