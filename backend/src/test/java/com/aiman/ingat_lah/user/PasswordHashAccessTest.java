package com.aiman.ingat_lah.user;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The password hash is read by login and written by register, and by nothing else. This drives the whole API like a
 * browser (CSRF cookie, then cookies on every call) against a real PostgreSQL, records every SQL statement Hibernate
 * sends, and checks which ones mention {@code password_hash}.
 * <p>
 * If a new query (or a new join) loads the hash, or the column moves back onto {@code users}, this fails.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, PasswordHashAccessTest.RecordSql.class})
class PasswordHashAccessTest {

    private static final String HASH_COLUMN = "password_hash";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SqlRecorder sql;

    private final Map<String, String> cookies = new LinkedHashMap<>();

    @Test
    void onlyRegisterWritesTheHash_onlyLoginReadsIt_andNothingElseTouchesIt() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        assertThat(send(get("/api/auth/csrf")).getResponse().getStatus()).isEqualTo(200);

        sql.clear();
        MvcResult register = send(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", email, "password", "supersecret1", "fullName", "Test User")));
        assertThat(register.getResponse().getStatus()).isEqualTo(201);
        List<String> registerHash = statementsMentioningTheHash();
        assertThat(registerHash).as("register").hasSize(1);
        assertThat(registerHash.getFirst()).startsWith("insert into user_credentials");

        sql.clear();
        MvcResult login = send(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", email, "password", "supersecret1")));
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        List<String> loginHash = statementsMentioningTheHash();
        assertThat(loginHash).as("login").hasSize(1);
        assertThat(loginHash.getFirst()).startsWith("select").contains("from user_credentials");

        // Everything else: the logged-in user's normal use of the API.
        sql.clear();
        assertThat(send(get("/api/users/me")).getResponse().getStatus()).isEqualTo(200);

        MvcResult created = send(post("/api/tasks").contentType(MediaType.APPLICATION_JSON)
                .content(json("title", "Write the report", "priority", "HIGH")));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        String taskId = JsonPath.read(created.getResponse().getContentAsString(), "$.data.id");

        assertThat(send(get("/api/tasks?status=TODO&sort=priority,desc")).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(get("/api/tasks/" + taskId)).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(put("/api/tasks/" + taskId).contentType(MediaType.APPLICATION_JSON)
                .content(json("title", "Write the final report", "status", "IN_PROGRESS", "priority", "HIGH")))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(send(patch("/api/tasks/" + taskId + "/complete")).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(delete("/api/tasks/" + taskId)).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(post("/api/auth/refresh")).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(post("/api/auth/logout")).getResponse().getStatus()).isEqualTo(200);

        assertThat(sql.statements()).as("the recorder saw the queries of the flow")
                .anyMatch(statement -> statement.contains("from users"))
                .anyMatch(statement -> statement.contains("from tasks"))
                .anyMatch(statement -> statement.contains("refresh_tokens"));
        assertThat(statementsMentioningTheHash()).as("every other call").isEmpty();
    }

    private List<String> statementsMentioningTheHash() {
        return sql.statements().stream()
                .filter(statement -> statement.toLowerCase().contains(HASH_COLUMN))
                .toList();
    }

    /** Sends the cookies a browser would, plus the CSRF header, and keeps the cookies the response sets. */
    private MvcResult send(MockHttpServletRequestBuilder request) throws Exception {
        request.header("X-XSRF-TOKEN", cookies.getOrDefault("XSRF-TOKEN", ""));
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

    private static String json(String... keysAndValues) {
        StringBuilder body = new StringBuilder("{");
        for (int i = 0; i < keysAndValues.length; i += 2) {
            body.append(i == 0 ? "" : ",")
                    .append('"').append(keysAndValues[i]).append("\":\"").append(keysAndValues[i + 1]).append('"');
        }
        return body.append('}').toString();
    }

    /** Collects every SQL statement Hibernate prepares. */
    static class SqlRecorder implements StatementInspector {

        private final List<String> statements = new CopyOnWriteArrayList<>();

        @Override
        public String inspect(String sql) {
            statements.add(sql);
            return sql;
        }

        List<String> statements() {
            return List.copyOf(statements);
        }

        void clear() {
            statements.clear();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class RecordSql {

        @Bean
        SqlRecorder sqlRecorder() {
            return new SqlRecorder();
        }

        @Bean
        HibernatePropertiesCustomizer recordStatements(SqlRecorder recorder) {
            return properties -> properties.put(AvailableSettings.STATEMENT_INSPECTOR, recorder);
        }
    }
}
