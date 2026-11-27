package com.seatkeeper.auth;

import java.io.IOException;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Reads "Authorization: Bearer <token>", looks up SHA-256(token) in auth_tokens and
 * loads the user and role from MySQL. Nothing the client sends can set the role.
 * Not a @Component on purpose: it is registered only inside the security filter chain.
 */
public class TokenAuthenticationFilter extends OncePerRequestFilter {

    private final JdbcTemplate jdbc;

    public TokenAuthenticationFilter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String token = header.substring(7).trim();
            if (!token.isEmpty() && token.length() <= 200) {
                List<AuthUser> users = jdbc.query("""
                        SELECT u.id, u.email, u.display_name, u.role
                        FROM auth_tokens t JOIN users u ON u.id = t.user_id
                        WHERE t.token_hash = ? AND t.expires_at > UTC_TIMESTAMP(6)
                        """,
                        (rs, i) -> new AuthUser(rs.getLong("id"), rs.getString("email"),
                                rs.getString("display_name"), rs.getString("role")),
                        Tokens.hash(token));
                if (!users.isEmpty()) {
                    AuthUser user = users.get(0);
                    var auth = new UsernamePasswordAuthenticationToken(user, null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + user.role())));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            }
        }
        chain.doFilter(request, response);
    }
}
