package com.aiman.ingat_lah;

import com.aiman.ingat_lah.security.AuthCookieManager;
import com.aiman.ingat_lah.security.AuthUser;
import com.aiman.ingat_lah.security.JwtProperties;
import com.aiman.ingat_lah.security.JwtTokenProvider;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.util.UUID;

import static com.aiman.ingat_lah.BrowserSession.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The main flow on a real PostgreSQL, through the real security chain, the way the Angular app will use it: one
 * {@link BrowserSession} per user keeps the cookies and sends the CSRF header. Every test makes its own users, so tests
 * do not see each other's tasks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MainFlowIntegrationTest {

    private static final String PASSWORD = "supersecret1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtProperties jwtProperties;

    @Test
    void register_login_createTask_completeIt_andItShowsUpInTheHistory() throws Exception {
        BrowserSession browser = new BrowserSession(mockMvc);
        String email = UUID.randomUUID() + "@example.com";
        assertThat(status(browser.send(get("/api/auth/csrf")))).isEqualTo(200);

        MvcResult register = browser.send(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", email, "password", PASSWORD, "fullName", "Aiman")));
        assertThat(status(register)).isEqualTo(201);
        assertThat(read(register, "$.data.email")).isEqualTo(email);

        MvcResult login = browser.send(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", email, "password", PASSWORD)));
        assertThat(status(login)).isEqualTo(200);
        assertThat(read(login, "$.data.user.email")).isEqualTo(email);
        assertThat(browser.cookie(AuthCookieManager.ACCESS_TOKEN_COOKIE)).isNotBlank();
        assertThat(browser.cookie(AuthCookieManager.REFRESH_TOKEN_COOKIE)).isNotBlank();

        assertThat(statusOf(browser, get("/api/tasks/history"))).isEqualTo(200);
        assertThat(totalOf(browser, "/api/tasks/history")).as("history before anything is finished").isZero();

        MvcResult created = browser.send(post("/api/tasks").contentType(MediaType.APPLICATION_JSON)
                .content(json("title", "Write the report", "priority", "HIGH")));
        assertThat(status(created)).isEqualTo(201);
        String taskId = text(created, "$.data.id");
        assertThat(read(created, "$.data.status")).isEqualTo("TODO");
        assertThat(totalOf(browser, "/api/tasks/history")).as("an open task is not history").isZero();

        MvcResult completed = browser.send(patch("/api/tasks/" + taskId + "/complete"));
        assertThat(status(completed)).isEqualTo(200);
        assertThat(read(completed, "$.data.status")).isEqualTo("DONE");
        assertThat(read(completed, "$.data.completedAt")).isNotNull();

        MvcResult history = browser.send(get("/api/tasks/history"));
        assertThat(status(history)).isEqualTo(200);
        assertThat(read(history, "$.data.totalElements")).isEqualTo(1);
        assertThat(read(history, "$.data.content[0].id")).isEqualTo(taskId);
        assertThat(read(history, "$.data.content[0].title")).isEqualTo("Write the report");

        String refreshCookie = browser.cookie(AuthCookieManager.REFRESH_TOKEN_COOKIE);
        assertThat(statusOf(browser, post("/api/auth/logout"))).isEqualTo(200);
        assertThat(statusOf(browser, get("/api/tasks"))).as("after logout").isEqualTo(401);

        // A copied refresh cookie must not work after logout: the server revoked it, the browser only forgot it.
        browser.set(AuthCookieManager.REFRESH_TOKEN_COOKIE, refreshCookie);
        assertThat(statusOf(browser, post("/api/auth/refresh"))).as("the old refresh cookie after logout").isEqualTo(401);
    }

    @Test
    void aTask_canBeStarted_finished_andReopened_withoutTouchingItsOtherFields_andTheHistoryFollows() throws Exception {
        BrowserSession aiman = registeredAndLoggedIn("Aiman");
        MvcResult created = aiman.send(post("/api/tasks").contentType(MediaType.APPLICATION_JSON)
                .content(json("title", "Write the report", "description", "Cover slices 1 to 6",
                        "priority", "HIGH", "dueDate", "2026-12-31")));
        String taskId = text(created, "$.data.id");

        MvcResult started = setStatus(aiman, taskId, "IN_PROGRESS");
        assertThat(status(started)).isEqualTo(200);
        assertThat(read(started, "$.data.status")).isEqualTo("IN_PROGRESS");
        assertThat(read(started, "$.data.completedAt")).isNull();
        assertThat(totalOf(aiman, "/api/tasks/history")).as("in progress is not history").isZero();

        MvcResult done = setStatus(aiman, taskId, "DONE");
        assertThat(read(done, "$.data.completedAt")).isNotNull();
        assertThat(totalOf(aiman, "/api/tasks/history")).as("done shows in the history").isEqualTo(1);

        MvcResult reopened = setStatus(aiman, taskId, "TODO");
        assertThat(read(reopened, "$.data.status")).isEqualTo("TODO");
        assertThat(read(reopened, "$.data.completedAt")).isNull();
        assertThat(totalOf(aiman, "/api/tasks/history")).as("a reopened task leaves the history").isZero();

        assertThat(read(reopened, "$.data.title")).isEqualTo("Write the report");
        assertThat(read(reopened, "$.data.description")).isEqualTo("Cover slices 1 to 6");
        assertThat(read(reopened, "$.data.priority")).isEqualTo("HIGH");
        assertThat(read(reopened, "$.data.dueDate")).isEqualTo("2026-12-31");
    }

    @Test
    void aBadStatus_isA400_andChangesNothing() throws Exception {
        BrowserSession aiman = registeredAndLoggedIn("Aiman");
        String taskId = text(aiman.send(post("/api/tasks").contentType(MediaType.APPLICATION_JSON)
                .content(json("title", "Stay as I am"))), "$.data.id");

        MvcResult wrong = setStatus(aiman, taskId, "WRONG");
        assertThat(status(wrong)).isEqualTo(400);
        assertThat(read(wrong, "$.data.status")).isEqualTo("must be one of [TODO, IN_PROGRESS, DONE]");

        MvcResult missing = aiman.send(patch("/api/tasks/" + taskId + "/status")
                .contentType(MediaType.APPLICATION_JSON).content("{}"));
        assertThat(status(missing)).isEqualTo(400);

        assertThat(read(aiman.send(get("/api/tasks/" + taskId)), "$.data.status")).isEqualTo("TODO");
    }

    @Test
    void aWriteWithoutTheCsrfHeader_isRejected_andChangesNothing() throws Exception {
        BrowserSession aiman = registeredAndLoggedIn("Aiman");
        MvcResult forged = aiman.sendWithoutCsrfHeader(post("/api/tasks").contentType(MediaType.APPLICATION_JSON)
                .content(json("title", "Planted by another site")));

        assertThat(status(forged)).isEqualTo(403);
        assertThat(read(forged, "$.result")).isEqualTo(false);
        assertThat(totalOf(aiman, "/api/tasks")).isZero();
    }

    @Test
    void whenTheAccessTokenHasExpired_theRefreshGivesANewOne_andTheRetrySucceeds() throws Exception {
        BrowserSession aiman = registeredAndLoggedIn("Aiman");
        JwtTokenProvider expiredIssuer = new JwtTokenProvider(new JwtProperties(
                jwtProperties.secret(), Duration.ofSeconds(-60), jwtProperties.issuer()));
        aiman.set(AuthCookieManager.ACCESS_TOKEN_COOKIE,
                expiredIssuer.generateToken(AuthUser.fromToken(UUID.randomUUID(), "aiman@example.com")));

        MvcResult rejected = aiman.send(get("/api/tasks"));
        assertThat(status(rejected)).isEqualTo(401);
        assertThat(read(rejected, "$.msg")).isEqualTo("Token has expired");

        MvcResult refreshed = aiman.send(post("/api/auth/refresh"));
        assertThat(status(refreshed)).isEqualTo(200);
        assertThat(statusOf(aiman, get("/api/tasks"))).as("the retried request").isEqualTo(200);
    }

    @Test
    void whenTheBrowserHasDroppedTheExpiredCookie_theSameRefreshFlowWorks() throws Exception {
        BrowserSession aiman = registeredAndLoggedIn("Aiman");
        aiman.forget(AuthCookieManager.ACCESS_TOKEN_COOKIE);

        MvcResult rejected = aiman.send(get("/api/tasks"));
        assertThat(status(rejected)).isEqualTo(401);
        assertThat(read(rejected, "$.msg")).isEqualTo("Authentication required");

        assertThat(statusOf(aiman, post("/api/auth/refresh"))).isEqualTo(200);
        assertThat(statusOf(aiman, get("/api/tasks"))).isEqualTo(200);
    }

    @Test
    void anotherUser_getsNotFound_forTheFirstUsersTask_andSeesNothingInTheirLists() throws Exception {
        BrowserSession aiman = registeredAndLoggedIn("Aiman");
        MvcResult created = aiman.send(post("/api/tasks").contentType(MediaType.APPLICATION_JSON)
                .content(json("title", "Aiman's private task")));
        String taskId = text(created, "$.data.id");
        aiman.send(patch("/api/tasks/" + taskId + "/complete"));
        BrowserSession budi = registeredAndLoggedIn("Budi");

        for (MvcResult attempt : new MvcResult[]{
                budi.send(get("/api/tasks/" + taskId)),
                budi.send(put("/api/tasks/" + taskId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0,\"title\":\"Taken over\",\"status\":\"TODO\",\"priority\":\"LOW\"}")),
                budi.send(patch("/api/tasks/" + taskId + "/complete")),
                setStatus(budi, taskId, "TODO"),
                budi.send(delete("/api/tasks/" + taskId))}) {
            assertThat(status(attempt)).isEqualTo(404);
            assertThat(read(attempt, "$.msg")).isEqualTo("Task not found");
        }
        assertThat(totalOf(budi, "/api/tasks")).as("Budi's list").isZero();
        assertThat(totalOf(budi, "/api/tasks/history")).as("Budi's history").isZero();

        MvcResult untouched = aiman.send(get("/api/tasks/" + taskId));
        assertThat(status(untouched)).as("Budi's attempts changed nothing").isEqualTo(200);
        assertThat(read(untouched, "$.data.title")).isEqualTo("Aiman's private task");
        assertThat(read(untouched, "$.data.status")).isEqualTo("DONE");
    }

    @Test
    void anEditFromAStaleScreen_getsA409_andKeepsTheOtherEdit() throws Exception {
        BrowserSession aiman = registeredAndLoggedIn("Aiman");
        MvcResult created = aiman.send(post("/api/tasks").contentType(MediaType.APPLICATION_JSON)
                .content(json("title", "Shared card")));
        String taskId = text(created, "$.data.id");
        assertThat(read(created, "$.data.version").toString()).isEqualTo("0");

        MvcResult first = aiman.send(put("/api/tasks/" + taskId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"title\":\"First edit\",\"status\":\"TODO\",\"priority\":\"LOW\"}"));
        assertThat(status(first)).isEqualTo(200);
        assertThat(read(first, "$.data.version").toString()).isEqualTo("1");

        MvcResult stale = aiman.send(put("/api/tasks/" + taskId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"title\":\"Stale edit\",\"status\":\"TODO\",\"priority\":\"LOW\"}"));
        assertThat(status(stale)).isEqualTo(409);

        MvcResult kept = aiman.send(get("/api/tasks/" + taskId));
        assertThat(read(kept, "$.data.title")).isEqualTo("First edit");
    }

    private BrowserSession registeredAndLoggedIn(String fullName) throws Exception {
        BrowserSession browser = new BrowserSession(mockMvc);
        String email = UUID.randomUUID() + "@example.com";
        browser.send(get("/api/auth/csrf"));
        assertThat(status(browser.send(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", email, "password", PASSWORD, "fullName", fullName))))).isEqualTo(201);
        assertThat(status(browser.send(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", email, "password", PASSWORD))))).isEqualTo(200);
        return browser;
    }

    private static MvcResult setStatus(BrowserSession browser, String taskId, String status) throws Exception {
        return browser.send(patch("/api/tasks/" + taskId + "/status")
                .contentType(MediaType.APPLICATION_JSON).content(json("status", status)));
    }

    private int statusOf(BrowserSession browser, MockHttpServletRequestBuilder request) throws Exception {
        return status(browser.send(request));
    }

    private int totalOf(BrowserSession browser, String path) throws Exception {
        return ((Number) read(browser.send(get(path)), "$.data.totalElements")).intValue();
    }

    private static int status(MvcResult result) {
        return result.getResponse().getStatus();
    }

    private static Object read(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), path);
    }

    private static String text(MvcResult result, String path) throws Exception {
        return (String) read(result, path);
    }
}
