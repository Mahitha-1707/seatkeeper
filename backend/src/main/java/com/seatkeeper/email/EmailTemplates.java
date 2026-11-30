package com.seatkeeper.email;

import org.springframework.web.util.HtmlUtils;

/** Plain-text and accessible HTML bodies. HTML uses semantic markup, high contrast and no images. */
public final class EmailTemplates {

    private EmailTemplates() {
    }

    public static EmailSender.Message signupCode(String to, String name, String code, int minutes) {
        String subject = "Your SeatKeeper verification code: " + code;
        String text = "Hello " + name + ",\n\n"
                + "Your SeatKeeper verification code is " + code + ".\n"
                + "It expires in " + minutes + " minutes and can be used once.\n\n"
                + "If you did not start creating a SeatKeeper account, you can ignore this email.\n\n"
                + "SeatKeeper by OrbitQo";
        String html = wrap(subject,
                "<p>Hello " + esc(name) + ",</p>"
                + "<p>Your SeatKeeper verification code is:</p>"
                + "<p style=\"font-size:28px;font-weight:700;letter-spacing:4px;color:#14263D;\">" + esc(code) + "</p>"
                + "<p>It expires in " + minutes + " minutes and can be used once.</p>"
                + "<p>If you did not start creating a SeatKeeper account, you can ignore this email.</p>");
        return new EmailSender.Message(to, subject, text, html);
    }

    /** Sent instead of a code when the address already has an account, so signup does not reveal it. */
    public static EmailSender.Message accountExists(String to) {
        String subject = "You already have a SeatKeeper account";
        String text = "Someone tried to create a SeatKeeper account with this email address, but an account already exists.\n\n"
                + "If this was you, log in at https://seatkeeper.orbitqo.in/login instead.\n"
                + "If it was not you, you can ignore this email. Your account has not been changed.\n\n"
                + "SeatKeeper by OrbitQo";
        String html = wrap(subject,
                "<p>Someone tried to create a SeatKeeper account with this email address, but an account already exists.</p>"
                + "<p>If this was you, <a href=\"https://seatkeeper.orbitqo.in/login\">log in</a> instead.</p>"
                + "<p>If it was not you, you can ignore this email. Your account has not been changed.</p>");
        return new EmailSender.Message(to, subject, text, html);
    }

    public static EmailSender.Message passwordResetCode(String to, String name, String code, int minutes) {
        String subject = "Your SeatKeeper password reset code: " + code;
        String text = "Hello " + name + ",\n\n"
                + "Your SeatKeeper password reset code is " + code + ".\n"
                + "It expires in " + minutes + " minutes and can be used once.\n\n"
                + "If you did not ask to reset your password, you can ignore this email. Your password has not been changed.\n\n"
                + "SeatKeeper by OrbitQo";
        String html = wrap(subject,
                "<p>Hello " + esc(name) + ",</p>"
                + "<p>Your SeatKeeper password reset code is:</p>"
                + "<p style=\"font-size:28px;font-weight:700;letter-spacing:4px;color:#14263D;\">" + esc(code) + "</p>"
                + "<p>It expires in " + minutes + " minutes and can be used once.</p>"
                + "<p>If you did not ask to reset your password, you can ignore this email. Your password has not been changed.</p>");
        return new EmailSender.Message(to, subject, text, html);
    }

    /** Sent after a reset so the owner notices one they did not make. */
    public static EmailSender.Message passwordChanged(String to, String name) {
        String subject = "Your SeatKeeper password was changed";
        String text = "Hello " + name + ",\n\n"
                + "The password for your SeatKeeper account was just changed, and every device was signed out.\n\n"
                + "If this was you, there is nothing else to do.\n"
                + "If it was not you, reset your password at https://seatkeeper.orbitqo.in/forgot-password straight away.\n\n"
                + "SeatKeeper by OrbitQo";
        String html = wrap(subject,
                "<p>Hello " + esc(name) + ",</p>"
                + "<p>The password for your SeatKeeper account was just changed, and every device was signed out.</p>"
                + "<p>If this was you, there is nothing else to do.</p>"
                + "<p>If it was not you, <a href=\"https://seatkeeper.orbitqo.in/forgot-password\">reset your password</a> straight away.</p>");
        return new EmailSender.Message(to, subject, text, html);
    }

    private static String wrap(String title, String body) {
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>" + esc(title) + "</title></head>"
                + "<body style=\"margin:0;padding:24px;background:#F6F8FA;font-family:Arial,sans-serif;color:#172635;font-size:16px;line-height:1.5;\">"
                + "<main style=\"max-width:480px;margin:0 auto;background:#FFFFFF;border:1px solid #DCE3E9;border-radius:12px;padding:24px;\">"
                + "<h1 style=\"font-size:20px;color:#14263D;margin:0 0 16px;\">SeatKeeper</h1>" + body
                + "<p style=\"color:#526275;font-size:14px;margin-top:24px;\">SeatKeeper by OrbitQo</p></main></body></html>";
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s);
    }
}
