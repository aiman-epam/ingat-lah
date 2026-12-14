package com.aiman.ingat_lah;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Acts like a browser for {@link MockMvc}: it keeps the cookies the server sets, sends them back on every request, and
 * copies the {@code XSRF-TOKEN} cookie into the {@code X-XSRF-TOKEN} header, as Angular does.
 * <p>
 * It sends every cookie on every request and ignores {@code Path}, {@code SameSite} and {@code Secure}. A cookie the
 * server expires ({@code Max-Age=0}) is dropped. One instance is one browser, so use one per user.
 */
public final class BrowserSession {

    public static final String CSRF_COOKIE = "XSRF-TOKEN";
    public static final String CSRF_HEADER = "X-XSRF-TOKEN";

    private final MockMvc mockMvc;
    private final Map<String, String> cookies = new LinkedHashMap<>();

    public BrowserSession(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /** Sends the cookies a browser would, plus the CSRF header, and keeps the cookies the response sets. */
    public MvcResult send(MockHttpServletRequestBuilder request) throws Exception {
        request.header(CSRF_HEADER, cookies.getOrDefault(CSRF_COOKIE, ""));
        return sendAsIs(request);
    }

    /** Like {@link #send}, but without the CSRF header: what a script on another site could do. */
    public MvcResult sendWithoutCsrfHeader(MockHttpServletRequestBuilder request) throws Exception {
        return sendAsIs(request);
    }

    /** The browser dropping a cookie, for example an access token cookie that reached its Max-Age. */
    public void forget(String name) {
        cookies.remove(name);
    }

    /** The browser holding a cookie with this value, for example a token that has expired by now. */
    public void set(String name, String value) {
        cookies.put(name, value);
    }

    public String cookie(String name) {
        return cookies.get(name);
    }

    /** A flat JSON object of string values: {@code json("email", "a@b.c", "password", "secret")}. */
    public static String json(String... keysAndValues) {
        if (keysAndValues.length % 2 != 0) {
            throw new IllegalArgumentException("json() needs key and value pairs, got " + keysAndValues.length + " arguments");
        }
        StringBuilder body = new StringBuilder("{");
        for (int i = 0; i < keysAndValues.length; i += 2) {
            body.append(i == 0 ? "" : ",")
                    .append('"').append(escape(keysAndValues[i])).append("\":\"").append(escape(keysAndValues[i + 1])).append('"');
        }
        return body.append('}').toString();
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private MvcResult sendAsIs(MockHttpServletRequestBuilder request) throws Exception {
        cookies.forEach((name, value) -> request.cookie(new Cookie(name, value)));
        MvcResult result = mockMvc.perform(request).andReturn();
        remember(result.getResponse());
        return result;
    }

    private void remember(HttpServletResponse response) {
        for (String header : response.getHeaders(HttpHeaders.SET_COOKIE)) {
            String[] pair = header.split(";", 2)[0].split("=", 2);
            if (header.contains("Max-Age=0")) {
                cookies.remove(pair[0]);
            } else {
                cookies.put(pair[0], pair.length > 1 ? pair[1] : "");
            }
        }
    }
}
