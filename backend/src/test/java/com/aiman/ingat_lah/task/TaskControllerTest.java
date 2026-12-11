package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.security.JwtTokenProvider;
import com.aiman.ingat_lah.security.WebMvcSecurityTestConfig;
import com.aiman.ingat_lah.user.UserSummary;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TaskController.class)
@Import(WebMvcSecurityTestConfig.class)
class TaskControllerTest {

    private static final String TIMESTAMP_PATTERN = "\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider tokenProvider;

    @MockitoBean
    private TaskService taskService;

    private final UUID userId = UUID.randomUUID();
    private final UUID taskId = UUID.randomUUID();
    private Cookie accessToken;

    @BeforeEach
    void setUp() {
        accessToken = WebMvcSecurityTestConfig.accessTokenCookie(tokenProvider, userId);
    }

    @Test
    void create_returns201WithTheTaskInResponseUtilShape() throws Exception {
        when(taskService.create(any(CreateTaskRequest.class), eq(userId))).thenReturn(taskResponse(TaskStatus.TODO));

        mockMvc.perform(post("/api/tasks").cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Buy milk"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result").value(true))
                .andExpect(jsonPath("$.msg").value("Success"))
                .andExpect(jsonPath("$.timestamp").value(org.hamcrest.Matchers.matchesPattern(TIMESTAMP_PATTERN)))
                .andExpect(jsonPath("$.data.id").value(taskId.toString()))
                .andExpect(jsonPath("$.data.status").value("TODO"))
                .andExpect(jsonPath("$.data.priority").value("MEDIUM"))
                .andExpect(jsonPath("$.data.assignee.id").value(userId.toString()))
                .andExpect(jsonPath("$.data.owner.email").doesNotExist());
    }

    @Test
    void create_withBlankTitle_returns400WithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/tasks").cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "  ", "description": "%s"}
                                """.formatted("x".repeat(2001))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value("Validation failed"))
                .andExpect(jsonPath("$.data.title").value("must not be blank"))
                .andExpect(jsonPath("$.data.description").value("size must be between 0 and 2000"));
        verifyNoInteractions(taskService);
    }

    @Test
    void create_withUnknownEnum_returns400WithFieldError() throws Exception {
        mockMvc.perform(post("/api/tasks").cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Buy milk", "priority": "URGENT"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg").value("Validation failed"))
                .andExpect(jsonPath("$.data.priority").value("must be one of [LOW, MEDIUM, HIGH]"));
        verifyNoInteractions(taskService);
    }

    @Test
    void create_withAnUnparseableDate_returns400_withTheExpectedFormat() throws Exception {
        mockMvc.perform(post("/api/tasks").cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Buy milk", "dueDate": "tomorrow"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.dueDate").value("must be a date like 2026-12-31"));
        verifyNoInteractions(taskService);
    }

    @Test
    void create_withABodyThatIsNotAnObject_returns400_inTheResponseUtilShape() throws Exception {
        mockMvc.perform(post("/api/tasks").cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[1]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").isNotEmpty());
        verifyNoInteractions(taskService);
    }

    @Test
    void update_withoutStatus_returns400WithFieldError() throws Exception {
        mockMvc.perform(put("/api/tasks/{id}", taskId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Buy milk", "priority": "LOW"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.status").value("must not be null"));
        verifyNoInteractions(taskService);
    }

    @Test
    void update_returns200WithTheUpdatedTask() throws Exception {
        when(taskService.update(eq(taskId), any(UpdateTaskRequest.class), eq(userId)))
                .thenReturn(taskResponse(TaskStatus.IN_PROGRESS));

        mockMvc.perform(put("/api/tasks/{id}", taskId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Buy milk", "status": "IN_PROGRESS", "priority": "MEDIUM"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));
    }

    @Test
    void get_unknownOrSomeoneElsesTask_returns404InResponseUtilShape() throws Exception {
        when(taskService.get(taskId, userId)).thenThrow(new ResourceNotFoundException("Task not found"));

        mockMvc.perform(get("/api/tasks/{id}", taskId).cookie(accessToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value("Task not found"))
                .andExpect(jsonPath("$.timestamp").value(org.hamcrest.Matchers.matchesPattern(TIMESTAMP_PATTERN)))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void get_withInvalidId_returns400() throws Exception {
        mockMvc.perform(get("/api/tasks/not-a-uuid").cookie(accessToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.result").value(false));
        verifyNoInteractions(taskService);
    }

    @Test
    void complete_returns200WithStatusDone() throws Exception {
        when(taskService.complete(taskId, userId)).thenReturn(taskResponse(TaskStatus.DONE));

        mockMvc.perform(patch("/api/tasks/{id}/complete", taskId).cookie(accessToken).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DONE"));
    }

    @Test
    void delete_returns200WithoutData() throws Exception {
        mockMvc.perform(delete("/api/tasks/{id}", taskId).cookie(accessToken).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());
        verify(taskService).delete(taskId, userId);
    }

    @Test
    void withoutToken_returns401InResponseUtilShape() throws Exception {
        mockMvc.perform(get("/api/tasks/{id}", taskId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").value(org.hamcrest.Matchers.matchesPattern(TIMESTAMP_PATTERN)));
        verifyNoInteractions(taskService);
    }

    @Test
    void writeWithoutCsrfToken_returns403() throws Exception {
        mockMvc.perform(delete("/api/tasks/{id}", taskId).cookie(accessToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.msg").value("Invalid or missing CSRF token"));
        verifyNoInteractions(taskService);
    }

    private TaskResponse taskResponse(TaskStatus status) {
        UserSummary me = new UserSummary(userId, "Aiman");
        Instant now = Instant.now();
        return new TaskResponse(taskId, "Buy milk", null, status, TaskPriority.MEDIUM, null,
                me, me, status == TaskStatus.DONE ? now : null, now, now);
    }
}
