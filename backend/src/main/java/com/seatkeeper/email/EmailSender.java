package com.seatkeeper.email;

/** One transactional email provider. Implementations must not log message bodies (they hold codes). */
public interface EmailSender {

    record Message(String to, String subject, String text, String html) {
    }

    /** Thrown for delivery failures; transient ones are retried by the outbox worker. */
    class DeliveryException extends Exception {
        private final boolean transientFailure;

        public DeliveryException(String message, boolean transientFailure, Throwable cause) {
            super(message, cause);
            this.transientFailure = transientFailure;
        }

        public boolean isTransient() {
            return transientFailure;
        }
    }

    void send(Message message) throws DeliveryException;

    /** Short name for logs and health, never a secret. */
    String name();
}
