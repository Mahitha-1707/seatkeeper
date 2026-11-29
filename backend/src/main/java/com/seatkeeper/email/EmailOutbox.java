package com.seatkeeper.email;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transactional outbox. enqueue() runs inside the caller's transaction, so an email is recorded
 * if and only if the change that caused it commits. deliverDue() sends outside any database
 * transaction: it claims rows with a short lease (safe across instances), sends, then records
 * the outcome. Transient failures retry with bounded backoff; OTP emails whose challenge was
 * replaced, used or expired are skipped instead of sent late.
 */
@Component
public class EmailOutbox {

    private static final Logger log = LoggerFactory.getLogger(EmailOutbox.class);
    static final int[] BACKOFF_SECONDS = {30, 120, 600, 1800};
    static final int MAX_ATTEMPTS = BACKOFF_SECONDS.length + 1;

    private final JdbcTemplate jdbc;
    private final EmailSender sender;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public EmailOutbox(JdbcTemplate jdbc, EmailSender sender, TransactionTemplate tx,
                       @Value("${app.mail.mode:disabled}") String mode) {
        this.jdbc = jdbc;
        this.sender = sender;
        this.tx = tx;
        this.enabled = !"disabled".equals(mode);
    }

    /** Call inside the caller's transaction. */
    public void enqueue(String kind, EmailSender.Message m, Long challengeId) {
        jdbc.update("""
                INSERT INTO email_outbox (kind, to_email, subject, body_text, body_html, challenge_id, status,
                                          next_attempt_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?, 'PENDING', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                """, kind, m.to(), m.subject(), m.text(), m.html(), challengeId);
    }

    @Scheduled(fixedDelayString = "${app.mail.worker-interval-ms:5000}", initialDelay = 10000)
    public void scheduled() {
        if (enabled) {
            deliverDue();
        }
    }

    record Row(long id, String kind, String to, String subject, String text, String html, Long challengeId, int attempts) {
    }

    /** Delivers due emails; returns how many were sent. Safe to call concurrently from several instances. */
    public int deliverDue() {
        // 1. Claim up to 20 due rows with a 2-minute lease. SKIP LOCKED lets other instances take other rows.
        List<Row> claimed = tx.execute(status -> {
            List<Row> rows = jdbc.query("""
                    SELECT id, kind, to_email, subject, body_text, body_html, challenge_id, attempts
                    FROM email_outbox
                    WHERE status = 'PENDING' AND next_attempt_at <= UTC_TIMESTAMP(6)
                      AND (locked_until IS NULL OR locked_until < UTC_TIMESTAMP(6))
                    ORDER BY next_attempt_at
                    LIMIT 20
                    FOR UPDATE SKIP LOCKED
                    """, (rs, i) -> new Row(rs.getLong("id"), rs.getString("kind"), rs.getString("to_email"),
                    rs.getString("subject"), rs.getString("body_text"), rs.getString("body_html"),
                    (Long) rs.getObject("challenge_id"), rs.getInt("attempts")));
            for (Row r : rows) {
                jdbc.update("UPDATE email_outbox SET locked_until = UTC_TIMESTAMP(6) + INTERVAL 120 SECOND WHERE id = ?", r.id());
            }
            return rows;
        });
        int sent = 0;
        for (Row r : claimed) {
            // 2. Never send an OTP that can no longer be used.
            if (r.challengeId() != null && !challengeStillUsable(r.challengeId())) {
                jdbc.update("UPDATE email_outbox SET status = 'SKIPPED', locked_until = NULL WHERE id = ?", r.id());
                continue;
            }
            // 3. Network call outside any transaction.
            try {
                sender.send(new EmailSender.Message(r.to(), r.subject(), r.text(), r.html()));
                jdbc.update("UPDATE email_outbox SET status = 'SENT', sent_at = UTC_TIMESTAMP(6), attempts = attempts + 1,"
                        + " locked_until = NULL, last_error = NULL WHERE id = ?", r.id());
                sent++;
                log.info("email_sent id={} kind={} provider={}", r.id(), r.kind(), sender.name());
            } catch (EmailSender.DeliveryException e) {
                int attempts = r.attempts() + 1;
                boolean retry = e.isTransient() && attempts < MAX_ATTEMPTS;
                jdbc.update("UPDATE email_outbox SET status = ?, attempts = ?, locked_until = NULL, last_error = ?,"
                                + " next_attempt_at = UTC_TIMESTAMP(6) + INTERVAL ? SECOND WHERE id = ?",
                        retry ? "PENDING" : "FAILED", attempts, truncate(e.getMessage()),
                        retry ? BACKOFF_SECONDS[attempts - 1] : 0, r.id());
                log.warn("email_delivery_failed id={} kind={} attempt={} final={} error={}", r.id(), r.kind(),
                        attempts, !retry, e.getMessage());
            }
        }
        return sent;
    }

    private boolean challengeStillUsable(long challengeId) {
        Integer ok = jdbc.queryForObject("""
                SELECT COUNT(*) FROM email_challenges
                WHERE id = ? AND consumed_at IS NULL AND superseded_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
                """, Integer.class, challengeId);
        return ok != null && ok > 0;
    }

    private static String truncate(String s) {
        if (s == null) {
            return null;
        }
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
