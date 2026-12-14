package com.aiman.ingat_lah.common.openapi;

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
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
            "GET /api/users/me",
            "GET /api/tasks", "POST /api/tasks", "GET /api/tasks/history",
            "GET /api/tasks/{id}", "PUT /api/tasks/{id}", "PATCH /api/tasks/{id}/complete", "DELETE /api/tasks/{id}");

    /** The endpoints a person can call without a login: the same ones {@code SecurityConfig} permits. */
    private static final Set<String> PUBLIC = Set.of(
            "GET /api/health", "GET /api/auth/csrf", "POST /api/auth/register", "POST /api/auth/login",
            "POST /api/auth/refresh", "POST /api/auth/logout");

    /** Endpoints whose success response has nothing in {@code data}. */
    private static final Set<String> NO_DATA = Set.of("GET /api/auth/csrf", "POST /api/auth/logout", "DELETE /api/tasks/{id}");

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
    void createsAnswer201_andEveryErrorUsesTheErrorEnvelope() {
        assertThat(responses("POST /api/tasks").keySet()).contains("201").doesNotContain("200");
        assertThat(responses("POST /api/auth/register").keySet()).contains("201", "409");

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
    void everyFieldOfEveryDtoHasAnExample() {
        Map<String, Map<String, Object>> schemas = docs.read("$.components.schemas");
        assertThat(schemas.keySet()).contains("CreateTaskRequest", "UpdateTaskRequest", "TaskResponse", "RegisterRequest", "LoginRequest",
                "LoginResponse", "UserResponse", "UserSummary", "HealthResponse", "ErrorResponse");
        assertThat(schemas).doesNotContainKey("ResponseUtil").doesNotContainKey("Pageable");

        List<String> withoutExample = new ArrayList<>();
        schemas.forEach((schemaName, schema) -> {
            @SuppressWarnings("unchecked")
            Map<String, Map<String, Object>> properties = (Map<String, Map<String, Object>>) schema.get("properties");
            properties.forEach((property, definition) -> {
                if (!definition.containsKey("$ref") && !definition.containsKey("example")) {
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
