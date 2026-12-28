package com.aiman.ingat_lah.mail;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The HTML emails, kept as files in {@code resources/mail/}: {@code layout.html} is the shell every email shares (header,
 * card, footer) and each other file is the content block of one email.
 * <p>
 * Slots: {@code {{name}}} is HTML-escaped. {@code {{{name}}}} is put in as it is, only for HTML the caller built and
 * escaped itself. A slot with no value is an error, so a typo shows up in a test and not in somebody's inbox.
 */
@Component
public class MailTemplates {

    private static final Pattern SLOT = Pattern.compile("\\{\\{\\{(\\w+)}}}|\\{\\{(\\w+)}}");

    private final Map<String, String> cache = new ConcurrentHashMap<>();

    /**
     * @param template the content block, for example {@code reminder} (the file {@code mail/reminder.html})
     * @param values   the slots of both the content block and the layout, except {@code content} which is the block itself
     */
    public String render(String template, Map<String, String> values) {
        String content = fill(load(template), values);
        Map<String, String> layoutValues = new java.util.HashMap<>(values);
        layoutValues.put("content", content);
        return fill(load("layout"), layoutValues);
    }

    private static String fill(String source, Map<String, String> values) {
        Matcher matcher = SLOT.matcher(source);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            boolean raw = matcher.group(1) != null;
            String name = raw ? matcher.group(1) : matcher.group(2);
            String value = values.get(name);
            if (value == null) {
                throw new IllegalArgumentException("No value for the mail slot " + name);
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(raw ? value : HtmlUtils.htmlEscape(value)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private String load(String name) {
        return cache.computeIfAbsent(name, key -> {
            try (var in = MailTemplates.class.getResourceAsStream("/mail/" + key + ".html")) {
                if (in == null) {
                    throw new IllegalArgumentException("No mail template " + key);
                }
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }
}
