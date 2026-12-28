package com.aiman.ingat_lah.reminder;

/** Sends one email. Throws when it cannot, so the caller can decide what to do. */
public interface EmailSender {

    /** A plain text email, for a message with nothing to show. */
    default void send(String to, String subject, String text) {
        send(to, subject, text, null);
    }

    /** An email with both parts: clients that show HTML use {@code html}, the others use {@code text}. */
    void send(String to, String subject, String text, String html);
}
