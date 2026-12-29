package com.aiman.ingat_lah.common.openapi;

import com.aiman.ingat_lah.BrowserSession;
import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Keeps the API description honest. It reads the real {@code /v3/api-docs} of the running app, so a new endpoint, a DTO
 * field without an example, or a public endpoint that lost its opt-out fails here, not in front of the person who reads
 * Swagger. Nobody is logged in: the description and the Swagger page are public.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpenApiDocsTest {

    private static final Set<String> ENDPOINTS = Set.of(
            "GET /api/health",
            "GET /api/auth/csrf", "POST /api/auth/register", "POST /api/auth/login", "POST /api/auth/refresh", "POST /api/auth/logout",
            "POST /api/auth/verify", "POST /api/auth/verify/resend",
            "GET /api/users/me",
            "GET /api/tasks", "POST /api/tasks", "GET /api/tasks/history",
            "GET /api/tasks/{id}", "PUT /api/tasks/{id}", "PATCH /api/tasks/{id}/complete", "PATCH /api/tasks/{id}/status", "PUT /api/tasks/{id}/assignee", "GET /api/tasks/{id}/history", "DELETE /api/tasks/{id}",
            "POST /api/teams", "GET /api/teams", "GET /api/teams/{id}", "DELETE /api/teams/{id}", "GET /api/teams/{id}/members",
            "DELETE /api/teams/{id}/members/me", "DELETE /api/teams/{id}/members/{userId}", "PUT /api/teams/{id}/leader", "PATCH /api/teams/{id}",
            "POST /api/teams/{id}/invite", "DELETE /api/teams/{id}/invite", "POST /api/teams/join");

    /** The endpoints a person can call without a login: the same ones {@code SecurityConfig} permits. */
    private static final Set<String> PUBLIC = Set.of(
            "GET /api/health", "GET /api/auth/csrf", "POST /api/auth/register", "POST /api/auth/login",
            "POST /api/auth/verify", "POST /api/auth/verify/resend",
            "POST /api/auth/refresh", "POST /api/auth/logout");

    /** The endpoints that answer 201. Every other one answers 200, and a change must be made here and in {@code @ApiData}. */
    private static final Set<String> CREATED = Set.of("POST /api/tasks", "POST /api/teams", "POST /api/teams/{id}/invite");

    /** The endpoints that answer 202: the work is accepted, and the answer says nothing about the account. */
    private static final Set<String> ACCEPTED = Set.of("POST /api/auth/register");

    /** Endpoints whose success response has nothing in {@code data}. */
    private static final Set<String> NO_DATA = Set.of("GET /api/auth/csrf", "POST /api/auth/logout", "POST /api/auth/register", "POST /api/auth/verify", "POST /api/auth/verify/resend", "DELETE /api/tasks/{id}",
            "DELETE /api/teams/{id}", "DELETE /api/teams/{id}/members/me", "DELETE /api/teams/{id}/members/{userId}", "PUT /api/teams/{id}/leader",
            "DELETE /api/teams/{id}/invite");

    @Autowired
    private MockMvc mockMvc;

    private DocumentContext docs;

    @BeforeEach
    void readTheDocs() throws Exception {
        String body = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        docs = JsonPath.parse(body);
    }

    @Test
    void theDocsListEveryEndpointOfTheApi_andNothingElse() {
        assertThat(operations().keySet()).containsExactlyInAnyOrderElementsOf(ENDPOINTS);
    }

    @Test
    void everyEndpointHasASummaryATag_andAnEnvelopeAroundItsData() {
        operations().forEach((name, operation) -> {
            assertThat(operation.get("summary")).as("%s summary", name).asString().isNotBlank();
            assertThat(operation.get("tags")).as("%s tags", name).asInstanceOf(InstanceOfAssertFactories.LIST).isNotEmpty();

            String success = successStatus(name, operation);
            Map<String, Object> properties = docs.read(path(name) + ".responses." + success + ".content['application/json'].schema.properties");
            assertThat(properties.keySet()).as("%s envelope", name).contains("result", "msg", "timestamp");
            if (NO_DATA.contains(name)) {
                assertThat(properties).as("%s has no data", name).doesNotContainKey("data");
            } else {
                assertThat(properties).as("%s has data", name).containsKey("data");
            }
        });
    }

    @Test
    void eachEndpointDocumentsOneSuccessStatus_theOneItReallyReturns() {
        operations().keySet().forEach(name -> {
            List<String> successes = responses(name).keySet().stream().filter(status -> status.startsWith("2")).toList();
            assertThat(successes).as("%s success statuses", name).containsExactly(CREATED.contains(name) ? "201" : ACCEPTED.contains(name) ? "202" : "200");
        });
    }

    @Test
    void everyErrorUsesTheErrorEnvelope_andRegisterNeverSaysTheEmailIsTaken() {
        assertThat(responses("POST /api/auth/register").keySet()).doesNotContain("409");
        assertThat(responses("POST /api/auth/login").keySet()).contains("403");
        assertThat(responses("POST /api/auth/verify").keySet()).contains("404");

        operations().forEach((name, operation) ->
                responses(name).forEach((status, response) -> {
                    if (status.compareTo("400") >= 0) {
                        String schema = docs.read(path(name) + ".responses." + status + ".content['application/json'].schema.$ref");
                        assertThat(schema).as("%s %s", name, status).endsWith("/ErrorResponse");
                    }
                }));
    }

    @Test
    void publicEndpointsOptOutOfTheCookie_andTheRestNeedIt() {
        assertThat(docs.read("$.components.securitySchemes.cookieAuth.type", String.class)).isEqualTo("apiKey");
        assertThat(docs.read("$.components.securitySchemes.cookieAuth.in", String.class)).isEqualTo("cookie");
        assertThat(docs.read("$.components.securitySchemes.cookieAuth.name", String.class)).isEqualTo("access_token");
        assertThat(docs.read("$.security[0].cookieAuth", List.class)).isEmpty();

        operations().forEach((name, operation) -> {
            if (PUBLIC.contains(name)) {
                assertThat(operation.get("security")).as("%s is public", name).isEqualTo(List.of());
            } else {
                assertThat(operation).as("%s uses the global cookie requirement", name).doesNotContainKey("security");
                assertThat(responses(name).keySet()).as("%s can answer 401", name).contains("401");
            }
        });
    }

    @Test
    void theDocsAgreeWithTheServer_aboutWhichEndpointsNeedALogin() throws Exception {
        BrowserSession nobody = new BrowserSession(mockMvc);
        nobody.send(get("/api/auth/csrf"));

        operations().forEach((name, operation) -> {
            String[] parts = name.split(" ", 2);
            try {
                MvcResult result = nobody.send(request(HttpMethod.valueOf(parts[0]), parts[1].replace("{id}", UUID.randomUUID().toString()).replace("{userId}", UUID.randomUUID().toString()))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"));
                boolean stoppedForNoLogin = result.getResponse().getStatus() == 401
                        && "Authentication required".equals(JsonPath.read(result.getResponse().getContentAsString(), "$.msg"));
                boolean documentedAsSecured = !List.of().equals(operation.get("security"));

                assertThat(stoppedForNoLogin).as("%s: the server asks for a login, the docs say it needs one", name).isEqualTo(documentedAsSecured);
            } catch (Exception e) {
                throw new AssertionError(name, e);
            }
        });
    }

    @Test
    void everyFieldOfEveryDtoHasAnExample() {
        Map<String, Map<String, Object>> schemas = docs.read("$.components.schemas");
        assertThat(schemas.keySet()).contains("CreateTaskRequest", "UpdateTaskRequest", "TaskResponse", "RegisterRequest", "LoginRequest",
                "LoginResponse", "UserResponse", "UserSummary", "HealthResponse", "ErrorResponse");
        assertThat(schemas).doesNotContainKey("ResponseUtil").doesNotContainKey("Pageable");

        List<String> withoutExample = new ArrayList<>();
        schemas.forEach((schemaName, schema) -> {
            @SuppressWarnings("unchecked")
            Map<String, Map<String, Object>> properties = (Map<String, Map<String, Object>>) schema.get("properties");
            if (properties == null) {
                return;
            }
            properties.forEach((property, definition) -> {
                boolean listOfReferences = definition.get("items") instanceof Map<?, ?> items && items.containsKey("$ref");
                if (!definition.containsKey("$ref") && !definition.containsKey("example") && !listOfReferences) {
                    withoutExample.add(schemaName + "." + property);
                }
            });
        });
        assertThat(withoutExample).as("fields without an example or a reference").isEmpty();
    }

    @Test
    void thePagedListsShowPageSizeAndSort_notOnePageableObject() {
        for (String endpoint : List.of("GET /api/tasks", "GET /api/tasks/history")) {
            List<String> names = docs.read(path(endpoint) + ".parameters[*].name");
            assertThat(names).as(endpoint).contains("page", "size", "sort").doesNotContain("pageable");
        }
        List<String> filters = docs.read(path("GET /api/tasks") + ".parameters[*].name");
        assertThat(filters).contains("status", "priority");
    }

    @Test
    void theSwaggerPageIsPublic_andSendsTheCsrfHeaderBack() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        String initializer = mockMvc.perform(get("/swagger-ui/swagger-initializer.js")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(initializer).as("the helper that copies the XSRF-TOKEN cookie into the header")
                .contains("XSRF-TOKEN").contains("X-XSRF-TOKEN");
    }

    private Map<String, Map<String, Object>> operations() {
        Map<String, Map<String, Object>> paths = docs.read("$.paths");
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        paths.forEach((path, item) -> item.forEach((method, operation) -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> asMap = (Map<String, Object>) operation;
            result.put(method.toUpperCase() + " " + path, asMap);
        }));
        return result;
    }

    private Map<String, Object> responses(String endpoint) {
        return docs.read(path(endpoint) + ".responses");
    }

    private String successStatus(String endpoint, Map<String, Object> operation) {
        Set<String> statuses = new TreeSet<>(responses(endpoint).keySet());
        return statuses.stream().filter(s -> s.startsWith("2")).findFirst()
                .orElseThrow(() -> new AssertionError(endpoint + " has no 2xx response: " + statuses));
    }

    /** A JsonPath to one operation. The path contains braces and slashes, so it is quoted. */
    private static String path(String endpoint) {
        String[] parts = endpoint.split(" ", 2);
        return "$.paths['" + parts[1] + "']." + parts[0].toLowerCase();
    }
}
