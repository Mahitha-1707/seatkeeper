package com.seatkeeper.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

@Configuration
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JdbcTemplate jdbc) throws Exception {
        http
            // Stateless bearer tokens in the Authorization header: no cookies, so no CSRF surface.
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.POST, "/api/auth/signup", "/api/auth/login", "/api/auth/signup/start",
                        "/api/auth/signup/resend", "/api/auth/signup/verify", "/api/auth/signup/complete",
                        "/api/auth/password-reset/start", "/api/auth/password-reset/resend",
                        "/api/auth/password-reset/verify", "/api/auth/password-reset/complete").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/auth/config").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/events", "/api/events/*/publish", "/api/events/*/booking/close",
                        "/api/events/*/booking/open").hasRole(AuthUser.ROLE_ORGANISER)
                .requestMatchers(HttpMethod.PUT, "/api/events/*").hasRole(AuthUser.ROLE_ORGANISER)
                .requestMatchers("/api/organiser/**").hasRole(AuthUser.ROLE_ORGANISER)
                // Booking is for attendee accounts only; organisers manage events and can browse them.
                .requestMatchers(HttpMethod.POST, "/api/events/*/holds", "/api/holds/*/confirm", "/api/holds/*/cancel",
                        "/api/bookings/*/cancel").hasRole(AuthUser.ROLE_USER)
                .requestMatchers(HttpMethod.GET, "/api/me/bookings", "/api/bookings/*/ticket", "/api/me/notifications")
                        .hasRole(AuthUser.ROLE_USER)
                .requestMatchers(HttpMethod.POST, "/api/me/notifications/read", "/api/me/notifications/*/read")
                        .hasRole(AuthUser.ROLE_USER)
                .requestMatchers("/api/**").authenticated()
                // Static frontend files and SPA routes.
                .anyRequest().permitAll())
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) -> writeJson(res, HttpStatus.UNAUTHORIZED,
                        "UNAUTHENTICATED", "Please log in."))
                .accessDeniedHandler((req, res, ex) -> writeJson(res, HttpStatus.FORBIDDEN,
                        "FORBIDDEN", "Your account type cannot do this. Organisers manage events; attendees book seats.")))
            .headers(h -> h
                .contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; "
                        + "connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'"))
                .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN)))
            .addFilterBefore(new TokenAuthenticationFilter(jdbc), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private static void writeJson(jakarta.servlet.http.HttpServletResponse res, HttpStatus status,
                                  String code, String message) throws java.io.IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.getWriter().write("{\"error\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }
}
