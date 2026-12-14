package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** The task endpoints' documentation of {@code sort} and {@code size} must say what the API really accepts. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TaskApiDocsTest {

    @Autowired
    private MockMvc mockMvc;

    @Value("${spring.data.web.pageable.max-page-size}")
    private int maxPageSize;

    @Test
    void sortListsExactlyTheFieldsThePolicyAllows_onTheListAndOnTheHistory() throws Exception {
        String docs = mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        String allowed = String.join(", ", TaskSortPolicy.sortableFields());

        for (String endpoint : new String[]{"/api/tasks", "/api/tasks/history"}) {
            List<String> descriptions = JsonPath.read(docs, "$.paths['" + endpoint + "'].get.parameters[?(@.name=='sort')].description");
            assertThat(descriptions).as(endpoint).singleElement().asString().contains("Allowed fields: " + allowed + ".");
        }
    }

    @Test
    void sizeSaysWhereTheCapIs() throws Exception {
        String docs = mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();

        List<String> descriptions = JsonPath.read(docs, "$.paths['/api/tasks'].get.parameters[?(@.name=='size')].description");
        assertThat(descriptions).singleElement().asString().contains("capped to " + maxPageSize);
    }
}
