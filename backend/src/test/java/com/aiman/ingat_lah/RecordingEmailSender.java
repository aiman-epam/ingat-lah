package com.aiman.ingat_lah;

import com.aiman.ingat_lah.reminder.EmailSender;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.awaitility.Awaitility.await;

/**
 * The mail sender of every full-context test: it keeps the mails in memory and sends nothing. Verification mails go out
 * on another thread, so a test waits for one with {@link #verificationToken}.
 */
public class RecordingEmailSender implements EmailSender {

    public record Sent(String to, String subject, String text, String html) {
    }

    private static final Pattern LINK = Pattern.compile("/verify#([\\w-]+)");

    private final List<Sent> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(String to, String subject, String text, String html) {
        sent.add(new Sent(to, subject, text, html));
    }

    public List<Sent> sentTo(String email) {
        return sent.stream().filter(mail -> mail.to().equalsIgnoreCase(email)).toList();
    }

    /** Waits for a verification mail to this address and returns the token in its link. */
    public String verificationToken(String email) {
        return verificationToken(email, 0);
    }

    /** The token in the mail to this address after the first {@code alreadySeen} mails. */
    public String verificationToken(String email, int alreadySeen) {
        await().atMost(Duration.ofSeconds(10)).until(() -> sentTo(email).size() > alreadySeen);
        Matcher matcher = LINK.matcher(sentTo(email).get(alreadySeen).text());
        if (!matcher.find()) {
            throw new IllegalStateException("No verification link in the mail");
        }
        return matcher.group(1);
    }

    public void clear() {
        sent.clear();
    }
}
