package com.seatkeeper.email;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import jakarta.mail.internet.MimeMessage;

/**
 * Chooses the email provider from app.mail.mode:
 *  - smtp: any transactional provider over SMTP with STARTTLS (Resend, Postmark, Amazon SES, Brevo, ...)
 *  - file: local mail catcher for development; each email is written to app.mail.file-dir
 *  - disabled (default): nothing is sent; the outbox worker does not run
 */
@Configuration
public class EmailSenderConfig {

    @Bean
    @ConditionalOnMissingBean(EmailSender.class)
    public EmailSender emailSender(@Value("${app.mail.mode:disabled}") String mode,
                                   @Value("${app.mail.from}") String from,
                                   @Value("${app.mail.file-dir}") String fileDir,
                                   ObjectProvider<JavaMailSender> javaMailSender) {
        return switch (mode) {
            case "smtp" -> new SmtpSender(javaMailSender.getObject(), from);
            case "file" -> new FileSender(Path.of(fileDir), from);
            case "disabled" -> new DisabledSender();
            default -> throw new IllegalStateException("app.mail.mode must be disabled, file or smtp");
        };
    }

    static final class SmtpSender implements EmailSender {
        private final JavaMailSender mail;
        private final String from;

        SmtpSender(JavaMailSender mail, String from) {
            this.mail = mail;
            this.from = from;
        }

        @Override
        public void send(Message m) throws DeliveryException {
            try {
                MimeMessage mime = mail.createMimeMessage();
                MimeMessageHelper h = new MimeMessageHelper(mime, true, StandardCharsets.UTF_8.name());
                h.setFrom(from);
                h.setTo(m.to());
                h.setSubject(m.subject());
                h.setText(m.text(), m.html());
                mail.send(mime);
            } catch (MailAuthenticationException | MailParseException | MailPreparationException e) {
                throw new DeliveryException("smtp rejected: " + e.getClass().getSimpleName(), false, e);
            } catch (MailException | jakarta.mail.MessagingException e) {
                throw new DeliveryException("smtp failed: " + e.getClass().getSimpleName(), true, e);
            }
        }

        @Override
        public String name() {
            return "smtp";
        }
    }

    /** Development mail catcher: writes a readable copy of each email to a local folder. */
    static final class FileSender implements EmailSender {
        private final Path dir;
        private final String from;

        FileSender(Path dir, String from) {
            this.dir = dir;
            this.from = from;
        }

        @Override
        public void send(Message m) throws DeliveryException {
            try {
                Files.createDirectories(dir);
                String body = "From: " + from + "\nTo: " + m.to() + "\nSubject: " + m.subject() + "\nDate: " + Instant.now()
                        + "\n\n" + m.text() + "\n\n----- HTML -----\n" + m.html() + "\n";
                Files.writeString(dir.resolve(Instant.now().toEpochMilli() + "-" + UUID.randomUUID() + ".txt"), body,
                        StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new DeliveryException("file catcher failed", true, e);
            }
        }

        @Override
        public String name() {
            return "file";
        }
    }

    static final class DisabledSender implements EmailSender {
        @Override
        public void send(Message m) throws DeliveryException {
            throw new DeliveryException("email is disabled (app.mail.mode=disabled)", true, null);
        }

        @Override
        public String name() {
            return "disabled";
        }
    }
}
