package com.aiman.ingat_lah.auth;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Talks to a real running server, because only Tomcat's remote IP valve reads {@code X-Forwarded-For}: MockMvc skips
 * it. Every call is a wrong login for an email nobody has, so the per-email limit never gets in the way and the answer
 * is 401, or 429 when the address is blocked.
 */
final class ClientAddressTestSupport {

    private static final Pattern CSRF = Pattern.compile("XSRF-TOKEN=([^;]+)");

    private final HttpClient client = HttpClient.newHttpClient();
    private final String base;
    private final String csrfToken;

    ClientAddressTestSupport(int port) throws Exception {
        this.base = "http://127.0.0.1:" + port;
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(URI.create(base + "/api/auth/csrf")).build(),
                HttpResponse.BodyHandlers.ofString());
        Matcher matcher = CSRF.matcher(String.join(";", response.headers().allValues("Set-Cookie")));
        if (!matcher.find()) {
            throw new IllegalStateException("No CSRF cookie");
        }
        this.csrfToken = matcher.group(1);
    }

    /** The status of a wrong login that says it comes from {@code forwardedFor} (or sends no header when null). */
    int wrongLogin(String forwardedFor) throws Exception {
        return login(UUID.randomUUID() + "@example.com", "wrong-password", forwardedFor);
    }

    int login(String email, String password, String forwardedFor) throws Exception {
        return post("/api/auth/login", "{\"email\": \"" + email + "\", \"password\": \"" + password + "\"}",
                forwardedFor);
    }

    int register(String email, String password, String forwardedFor) throws Exception {
        return post("/api/auth/register",
                "{\"email\": \"" + email + "\", \"password\": \"" + password + "\", \"fullName\": \"Aiman\"}",
                forwardedFor);
    }

    private int post(String path, String json, String forwardedFor) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .header("Cookie", "XSRF-TOKEN=" + csrfToken)
                .header("X-XSRF-TOKEN", csrfToken)
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (forwardedFor != null) {
            request.header("X-Forwarded-For", forwardedFor);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
