package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.BrowserSession;
import com.aiman.ingat_lah.RecordingEmailSender;
import com.aiman.ingat_lah.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.aiman.ingat_lah.BrowserSession.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The verification rules against a real PostgreSQL: who gets a mail, who may log in, and what a link can do. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EmailVerificationIntegrationTest {

    private static final String PASSWORD = "supersecret1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RecordingEmailSender mailbox;

    @Autowired
    private JdbcTemplate jdbc;

    private BrowserSession browser;

    @BeforeEach
    void newBrowser() throws Exception {
        browser = new BrowserSession(mockMvc);
        browser.send(get("/api/auth/csrf"));
    }

    @Test
    void register_givesTheSameAnswerForAFreeAndATakenEmail() throws Exception {
        String email = newEmail();
        MvcResult free = register(email, PASSWORD);
        verifyWithMailedLink(email);
        MvcResult taken = register(email, PASSWORD);

        assertThat(taken.getResponse().getStatus()).isEqualTo(free.getResponse().getStatus()).isEqualTo(202);
        assertThat(withoutTimestamp(taken)).isEqualTo(withoutTimestamp(free));
    }

    @Test
    void register_ofAVerifiedEmail_sendsNothing_andKeepsThePassword() throws Exception {
        String email = newEmail();
        register(email, PASSWORD);
        verifyWithMailedLink(email);
        int mails = mailbox.sentTo(email).size();

        register(email, "another-password-9");

        assertThat(login(email, "another-password-9").getResponse().getStatus()).as("the stranger's password").isEqualTo(401);
        assertThat(login(email, PASSWORD).getResponse().getStatus()).isEqualTo(200);
        assertThat(mailbox.sentTo(email)).hasSize(mails);
    }

    @Test
    void anUnverifiedAccount_cannotLogIn_with403ForTheRightPassword_and401ForAWrongOne() throws Exception {
        String email = newEmail();
        register(email, PASSWORD);

        MvcResult right = login(email, PASSWORD);
        assertThat(right.getResponse().getStatus()).isEqualTo(403);
        assertThat(right.getResponse().getCookies()).as("no session cookies").isEmpty();
        assertThat(login(email, "wrong-password").getResponse().getStatus()).isEqualTo(401);
        assertThat(login(newEmail(), PASSWORD).getResponse().getStatus()).as("no such account").isEqualTo(401);
    }

    @Test
    void registeringAgainBeforeVerifying_lastRegistrationWins_soAStrangerCannotKeepAPassword() throws Exception {
        String email = newEmail();
        register(email, "strangers-password-1");
        String firstLink = mailbox.verificationToken(email);
        register(email, PASSWORD);
        String secondLink = mailbox.verificationToken(email, 1);

        assertThat(verify(firstLink).getResponse().getStatus()).as("the link of the replaced registration").isEqualTo(404);
        assertThat(verify(secondLink).getResponse().getStatus()).isEqualTo(200);

        assertThat(login(email, "strangers-password-1").getResponse().getStatus()).isEqualTo(401);
        assertThat(login(email, PASSWORD).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void aLink_worksOnce() throws Exception {
        String email = newEmail();
        register(email, PASSWORD);
        String token = mailbox.verificationToken(email);

        assertThat(verify(token).getResponse().getStatus()).isEqualTo(200);
        assertThat(verify(token).getResponse().getStatus()).isEqualTo(404);
        assertThat(login(email, PASSWORD).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void anExpiredLink_anUnknownLink_andAUsedLink_giveTheSame404() throws Exception {
        String email = newEmail();
        register(email, PASSWORD);
        String expired = mailbox.verificationToken(email);
        jdbc.update("update email_verifications set expires_at = now() - interval '1 second' where user_id = "
                + "(select id from users where email = ?)", email);
        String used = usedLink();

        MvcResult expiredResult = verify(expired);
        MvcResult unknownResult = verify("no-such-token");
        MvcResult usedResult = verify(used);

        assertThat(expiredResult.getResponse().getStatus()).isEqualTo(404);
        assertThat(withoutTimestamp(unknownResult)).isEqualTo(withoutTimestamp(expiredResult));
        assertThat(withoutTimestamp(usedResult)).isEqualTo(withoutTimestamp(expiredResult));
        assertThat(login(email, PASSWORD).getResponse().getStatus()).as("still not verified").isEqualTo(403);
    }

    @Test
    void resend_isTheSameForAnyEmail_waitsForTheCooldown_andReplacesTheOldLink() throws Exception {
        String email = newEmail();
        register(email, PASSWORD);
        String first = mailbox.verificationToken(email);

        MvcResult unknown = resend(newEmail());
        MvcResult known = resend(email);
        assertThat(known.getResponse().getStatus()).isEqualTo(unknown.getResponse().getStatus()).isEqualTo(200);
        assertThat(withoutTimestamp(known)).isEqualTo(withoutTimestamp(unknown));
        pause();
        assertThat(mailbox.sentTo(email)).as("inside the cooldown, no second mail").hasSize(1);

        jdbc.update("update email_verifications set created_at = now() - interval '2 minutes' where user_id = "
                + "(select id from users where email = ?)", email);
        resend(email);
        String second = mailbox.verificationToken(email, 1);

        assertThat(second).isNotEqualTo(first);
        assertThat(verify(first).getResponse().getStatus()).as("the old link").isEqualTo(404);
        assertThat(verify(second).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void resend_toAVerifiedEmail_sendsNothing() throws Exception {
        String email = newEmail();
        register(email, PASSWORD);
        verifyWithMailedLink(email);
        int mails = mailbox.sentTo(email).size();

        assertThat(resend(email).getResponse().getStatus()).isEqualTo(200);

        pause();
        assertThat(mailbox.sentTo(email)).hasSize(mails);
    }

    @Test
    void twoRequestsWithTheSameLink_letExactlyOneThrough() throws Exception {
        String email = newEmail();
        register(email, PASSWORD);
        String token = mailbox.verificationToken(email);

        List<BrowserSession> browsers = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            browsers.add(freshBrowser());
        }
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (BrowserSession each : browsers) {
                Callable<Integer> call = () -> each.send(post("/api/auth/verify")
                        .contentType(MediaType.APPLICATION_JSON).content(json("token", token))).getResponse().getStatus();
                results.add(pool.submit(call));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsOnly(200, 404).containsOnlyOnce(200);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void theMail_holdsALinkToTheFrontend_andNeverThePassword() throws Exception {
        String email = newEmail();
        register(email, PASSWORD);
        mailbox.verificationToken(email);

        RecordingEmailSender.Sent mail = mailbox.sentTo(email).getFirst();
        assertThat(mail.text()).contains("http://localhost:4200/verify#").doesNotContain(PASSWORD);
        assertThat(mail.html()).contains("href=\"http://localhost:4200/verify#").doesNotContain(PASSWORD);
    }

    // ---- helpers

    private String usedLink() throws Exception {
        String other = newEmail();
        register(other, PASSWORD);
        String token = mailbox.verificationToken(other);
        verify(token);
        return token;
    }

    private void verifyWithMailedLink(String email) throws Exception {
        assertThat(verify(mailbox.verificationToken(email)).getResponse().getStatus()).isEqualTo(200);
    }

    private MvcResult register(String email, String password) throws Exception {
        return browser.send(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", email, "password", password, "fullName", "Test User")));
    }

    private MvcResult login(String email, String password) throws Exception {
        return freshBrowser().send(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON).content(json("email", email, "password", password)));
    }

    private BrowserSession freshBrowser() throws Exception {
        BrowserSession fresh = new BrowserSession(mockMvc);
        fresh.send(get("/api/auth/csrf"));
        return fresh;
    }

    private MvcResult verify(String token) throws Exception {
        return browser.send(post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON).content(json("token", token)));
    }

    private MvcResult resend(String email) throws Exception {
        return browser.send(post("/api/auth/verify/resend").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", email)));
    }

    private static String newEmail() {
        return UUID.randomUUID() + "@example.com";
    }

    /** The body without the time, which differs by a second between two calls. */
    private static String withoutTimestamp(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString().replaceAll("\"timestamp\":\"[^\"]*\"", "");
    }

    /** Mail goes out on another thread: give a mail that should not be sent the time to show up. */
    private static void pause() {
        long until = System.nanoTime() + 700_000_000L;
        await().pollDelay(java.time.Duration.ofMillis(700)).until(() -> System.nanoTime() >= until);
    }
}
