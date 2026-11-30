package com.seatkeeper.auth;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    /** Only these three fields are bound. Any "role" property in the JSON is ignored. */
    public record SignupRequest(String email, String password, String displayName, String role) {
    }

    public record LoginRequest(String email, String password) {
    }

    @PostMapping("/signup")
    public ResponseEntity<Map<String, Object>> signup(@RequestBody SignupRequest req) {
        var session = auth.signup(req.email(), req.password(), req.displayName(), req.role());
        return ResponseEntity.status(HttpStatus.CREATED).body(body(session));
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody LoginRequest req) {
        return body(auth.login(req.email(), req.password()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestHeader(value = "Authorization", required = false) String header) {
        auth.logout(header);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public AuthUser me(@AuthenticationPrincipal AuthUser me) {
        return me;
    }

    private static Map<String, Object> body(AuthService.Session s) {
        return Map.of("token", s.token(), "user", s.user());
    }
}
