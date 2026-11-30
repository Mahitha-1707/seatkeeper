package com.seatkeeper.auth;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

/** Verified signup and password reset endpoints. Each flow returns 404 while its switch is off. */
@RestController
public class OtpController {

    private final OtpService otp;

    public OtpController(OtpService otp) {
        this.otp = otp;
    }

    public record StartRequest(String name, String email) {
    }

    public record ResendRequest(Long challengeId) {
    }

    public record VerifyRequest(Long challengeId, String code) {
    }

    public record CompleteRequest(String enrollmentToken, String password, String role) {
    }

    public record ResetStartRequest(String email) {
    }

    public record ResetCompleteRequest(String resetToken, String password) {
    }

    /** Public, so the UI can show the right signup form. */
    @GetMapping("/api/auth/config")
    public Map<String, Object> config() {
        return Map.of("emailVerification", otp.enabled(), "passwordReset", otp.resetEnabled());
    }

    @PostMapping("/api/auth/signup/start")
    public ResponseEntity<OtpService.StartResult> start(@RequestBody StartRequest req, HttpServletRequest http) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(otp.start(req.name(), req.email(), http.getRemoteAddr()));
    }

    @PostMapping("/api/auth/signup/resend")
    public ResponseEntity<OtpService.StartResult> resend(@RequestBody ResendRequest req, HttpServletRequest http) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(otp.resend(id(req.challengeId()), http.getRemoteAddr()));
    }

    @PostMapping("/api/auth/signup/verify")
    public OtpService.VerifyResult verify(@RequestBody VerifyRequest req) {
        return otp.verify(id(req.challengeId()), req.code());
    }

    @PostMapping("/api/auth/signup/complete")
    public ResponseEntity<Map<String, Object>> complete(@RequestBody CompleteRequest req) {
        AuthService.Session s = otp.complete(req.enrollmentToken(), req.password(), req.role());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("token", s.token(), "user", s.user()));
    }

    @PostMapping("/api/auth/password-reset/start")
    public ResponseEntity<OtpService.StartResult> resetStart(@RequestBody ResetStartRequest req, HttpServletRequest http) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(otp.startReset(req.email(), http.getRemoteAddr()));
    }

    @PostMapping("/api/auth/password-reset/resend")
    public ResponseEntity<OtpService.StartResult> resetResend(@RequestBody ResendRequest req, HttpServletRequest http) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(otp.resendReset(id(req.challengeId()), http.getRemoteAddr()));
    }

    @PostMapping("/api/auth/password-reset/verify")
    public OtpService.ResetVerifyResult resetVerify(@RequestBody VerifyRequest req) {
        return otp.verifyReset(id(req.challengeId()), req.code());
    }

    @PostMapping("/api/auth/password-reset/complete")
    public Map<String, Object> resetComplete(@RequestBody ResetCompleteRequest req) {
        AuthService.Session s = otp.completeReset(req.resetToken(), req.password());
        return Map.of("token", s.token(), "user", s.user());
    }

    private static long id(Long value) {
        if (value == null || value < 1) {
            throw com.seatkeeper.common.ApiException.badRequest("INVALID_CHALLENGE", "Start again: enter your email.");
        }
        return value;
    }
}
