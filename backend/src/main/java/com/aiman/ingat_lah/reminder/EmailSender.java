package com.aiman.ingat_lah.reminder;

/** Sends one plain text email. Throws when it cannot, so the caller can decide what to do. */
public interface EmailSender {

    void send(String to, String subject, String text);
}
