package com.seatkeeper.auth;

/**
 * The authenticated principal. Loaded from MySQL on every request by
 * {@link TokenAuthenticationFilter}, so identity and role always come from the server.
 */
public record AuthUser(long id, String email, String displayName, String role) {

    public static final String ROLE_USER = "USER";
    public static final String ROLE_ORGANISER = "ORGANISER";

    public boolean isOrganiser() {
        return ROLE_ORGANISER.equals(role);
    }
}
