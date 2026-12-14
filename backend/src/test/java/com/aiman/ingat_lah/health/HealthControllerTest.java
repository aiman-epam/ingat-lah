package com.aiman.ingat_lah.health;

import com.aiman.ingat_lah.security.WebMvcSecurityTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HealthController.class)
@Import(WebMvcSecurityTestConfig.class)
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HealthService healthService;

    @Test
    void whenTheDatabaseIsUp_answers200_inTheResponseUtilShape_withoutAToken() throws Exception {
        when(healthService.check()).thenReturn(new HealthResponse(HealthResponse.UP, HealthResponse.UP));

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(true))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.database").value("UP"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void whenTheDatabaseIsDown_answers503_andSaysWhichPartIsDown() throws Exception {
        when(healthService.check()).thenReturn(new HealthResponse(HealthResponse.DOWN, HealthResponse.DOWN));

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value("Service unavailable"))
                .andExpect(jsonPath("$.data.status").value("DOWN"))
                .andExpect(jsonPath("$.data.database").value("DOWN"));
    }
}
