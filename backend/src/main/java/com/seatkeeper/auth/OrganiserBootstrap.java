package com.seatkeeper.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Optional demo provisioning. When ORGANISER_EMAIL and ORGANISER_PASSWORD are both set,
 * that account is created with role ORGANISER, or promoted if it already exists.
 * An existing account's password is never changed. Public signup can never do this.
 */
@Component
public class OrganiserBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OrganiserBootstrap.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final String email;
    private final String password;

    public OrganiserBootstrap(JdbcTemplate jdbc, PasswordEncoder encoder,
                              @Value("${app.bootstrap.organiser-email:}") String email,
                              @Value("${app.bootstrap.organiser-password:}") String password) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            return;
        }
        String normalised = AuthService.normaliseEmail(email);
        AuthService.validatePassword(password);
        int promoted = jdbc.update("UPDATE users SET role = 'ORGANISER' WHERE email = ?", normalised);
        if (promoted == 0) {
            jdbc.update("""
                    INSERT INTO users (email, display_name, password_hash, role, created_at)
                    VALUES (?, 'Organiser', ?, 'ORGANISER', UTC_TIMESTAMP(6))
                    """, normalised, encoder.encode(password));
            log.info("Created organiser account from ORGANISER_EMAIL");
        } else {
            log.info("Ensured ORGANISER role for ORGANISER_EMAIL");
        }
    }
}
