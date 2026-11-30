package com.seatkeeper.auth;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.seatkeeper.common.ApiException;

@Service
public class AuthService {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final int tokenTtlHours;
    /** Compared against when the email is unknown, so login timing does not reveal accounts. */
    private final String dummyHash;
    /** When email verification is on, accounts can only be created through the verified OTP flow. */
    private final boolean emailVerificationRequired;

    public AuthService(JdbcTemplate jdbc, PasswordEncoder encoder,
                       @Value("${app.auth.token-ttl-hours:12}") int tokenTtlHours,
                       @Value("${app.otp.enabled:false}") boolean emailVerificationRequired) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.tokenTtlHours = tokenTtlHours;
        this.emailVerificationRequired = emailVerificationRequired;
        this.dummyHash = encoder.encode("not-a-real-password-" + Tokens.newToken());
    }

    public record Session(String token, AuthUser user) {
    }

    /**
     * Maps the role chosen at signup to the stored role. Only the two public roles exist:
     * "ATTENDEE" (stored as USER, also the default when no role is sent) and "ORGANISER".
     * Anything else is refused, so a request cannot invent a role.
     */
    static String signupRole(String requested) {
        if (requested == null || requested.isBlank() || "ATTENDEE".equalsIgnoreCase(requested.trim())) {
            return AuthUser.ROLE_USER;
        }
        if (AuthUser.ROLE_ORGANISER.equalsIgnoreCase(requested.trim())) {
            return AuthUser.ROLE_ORGANISER;
        }
        throw ApiException.badRequest("INVALID_ROLE", "Choose attendee or organiser.");
    }

    /** The account's role is chosen at signup (attendee or organiser) and cannot be changed later. */
    @Transactional
    public Session signup(String rawEmail, String password, String rawDisplayName, String requestedRole) {
        if (emailVerificationRequired) {
            throw new ApiException(HttpStatus.FORBIDDEN, "VERIFICATION_REQUIRED",
                    "Sign up with a verification code: POST /api/auth/signup/start.");
        }
        String role = signupRole(requestedRole);
        String email = normaliseEmail(rawEmail);
        validatePassword(password);
        String displayName = rawDisplayName == null || rawDisplayName.isBlank()
                ? email.substring(0, email.indexOf('@'))
                : rawDisplayName.trim();
        if (displayName.length() > 100) {
            throw ApiException.badRequest("INVALID_NAME", "Name must be 100 characters or fewer.");
        }
        try {
            jdbc.update("""
                    INSERT INTO users (email, display_name, password_hash, role, created_at)
                    VALUES (?, ?, ?, ?, UTC_TIMESTAMP(6))
                    """, email, displayName, encoder.encode(password), role);
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists. Log in instead.");
        }
        AuthUser user = findByEmail(email).orElseThrow().user();
        return new Session(issueToken(user.id()), user);
    }

    @Transactional
    public Session login(String rawEmail, String password) {
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        var found = findByEmail(email);
        String hash = found.map(UserWithHash::hash).orElse(dummyHash);
        boolean matches = password != null && encoder.matches(password, hash);
        if (found.isEmpty() || !matches) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email or password is incorrect.");
        }
        AuthUser user = found.get().user();
        jdbc.update("DELETE FROM auth_tokens WHERE user_id = ? AND expires_at <= UTC_TIMESTAMP(6)", user.id());
        return new Session(issueToken(user.id()), user);
    }

    public void logout(String bearerHeader) {
        if (bearerHeader != null && bearerHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
            jdbc.update("DELETE FROM auth_tokens WHERE token_hash = ?", Tokens.hash(bearerHeader.substring(7).trim()));
        }
    }

    String issueToken(long userId) {
        String token = Tokens.newToken();
        LocalDateTime now = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
        jdbc.update("INSERT INTO auth_tokens (token_hash, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)",
                Tokens.hash(token), userId, now, now.plusHours(tokenTtlHours));
        return token;
    }

    record UserWithHash(AuthUser user, String hash) {
    }

    java.util.Optional<UserWithHash> findByEmail(String email) {
        List<UserWithHash> rows = jdbc.query(
                "SELECT id, email, display_name, role, password_hash FROM users WHERE email = ?",
                (rs, i) -> new UserWithHash(new AuthUser(rs.getLong("id"), rs.getString("email"),
                        rs.getString("display_name"), rs.getString("role")), rs.getString("password_hash")),
                email);
        return rows.stream().findFirst();
    }

    static String normaliseEmail(String raw) {
        String email = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            throw ApiException.badRequest("INVALID_EMAIL", "Enter a valid email address.");
        }
        return email;
    }

    static void validatePassword(String password) {
        // BCrypt only uses the first 72 bytes, so longer passwords are rejected rather than silently truncated.
        if (password == null || password.length() < 8
                || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw ApiException.badRequest("INVALID_PASSWORD", "Password must be 8 to 72 characters.");
        }
    }
}
