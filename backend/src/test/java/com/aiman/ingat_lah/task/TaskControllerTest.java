package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.PageResponse;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.security.JwtTokenProvider;
import com.aiman.ingat_lah.security.WebMvcSecurityTestConfig;
import com.aiman.ingat_lah.user.UserSummary;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
    void search_returnsAPageInTheResponseUtilShape() throws Exception {
        when(taskService.search(any(), any(), any(), any(), eq(userId)))
                .thenReturn(new PageResponse<>(List.of(taskResponse(TaskStatus.TODO)), 0, 20, 1, 1));

        mockMvc.perform(get("/api/tasks").cookie(accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(true))
                .andExpect(jsonPath("$.data.content[0].id").value(taskId.toString()))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1));
    }

    @Test
    void search_withoutParameters_asksForTheFirstTwenty_andLeavesTheDefaultSortToTheService() throws Exception {
        when(taskService.search(any(), any(), any(), any(), eq(userId))).thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

        mockMvc.perform(get("/api/tasks").cookie(accessToken)).andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(taskService).search(eq(null), eq(null), eq(null), pageable.capture(), eq(userId));
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().isUnsorted()).isTrue();
    }

    @Test
    void search_passesTheFiltersPageAndSortToTheService() throws Exception {
        when(taskService.search(any(), any(), any(), any(), eq(userId))).thenReturn(new PageResponse<>(List.of(), 2, 5, 0, 0));

        mockMvc.perform(get("/api/tasks").cookie(accessToken)
                        .param("status", "TODO").param("priority", "HIGH")
                        .param("page", "2").param("size", "5").param("sort", "dueDate,asc"))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(taskService).search(eq(TaskStatus.TODO), eq(TaskPriority.HIGH), eq(null), pageable.capture(), eq(userId));
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
        assertThat(pageable.getValue().getSort()).containsExactly(Sort.Order.asc("dueDate"));
    }

    @Test
    void search_capsThePageSizeAt100() throws Exception {
        when(taskService.search(any(), any(), any(), any(), eq(userId))).thenReturn(new PageResponse<>(List.of(), 0, 100, 0, 0));

        mockMvc.perform(get("/api/tasks").cookie(accessToken).param("size", "100000")).andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(taskService).search(any(), any(), eq(null), pageable.capture(), eq(userId));
        assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
    }

    @Test
    void search_withAnUnknownStatusOrPriority_returns400_withFieldErrors() throws Exception {
        mockMvc.perform(get("/api/tasks").cookie(accessToken).param("status", "WRONG").param("priority", "URGENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value("Validation failed"))
                .andExpect(jsonPath("$.data.status").value("must be one of [TODO, IN_PROGRESS, IN_REVIEW, DONE]"));
        verifyNoInteractions(taskService);
    }

    @Test
    void search_withASortFieldThatIsNotAllowed_returns400() throws Exception {
        when(taskService.search(any(), any(), any(), any(), eq(userId)))
                .thenThrow(new BadRequestException("Cannot sort by 'password'. Allowed: [createdAt, dueDate]"));

        mockMvc.perform(get("/api/tasks").cookie(accessToken).param("sort", "password,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value("Cannot sort by 'password'. Allowed: [createdAt, dueDate]"));
    }

    @Test
    void search_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/tasks")).andExpect(status().isUnauthorized());
        verifyNoInteractions(taskService);
    }

    @Test
    void history_returnsAPageInTheResponseUtilShape() throws Exception {
        when(taskService.history(any(), any(), eq(userId)))
                .thenReturn(new PageResponse<>(List.of(taskResponse(TaskStatus.DONE)), 0, 20, 1, 1));

        mockMvc.perform(get("/api/tasks/history").cookie(accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(true))
                .andExpect(jsonPath("$.data.content[0].id").value(taskId.toString()))
                .andExpect(jsonPath("$.data.totalElements").value(1));
        verify(taskService, never()).get(any(), any());
    }

    @Test
    void history_asksForTheFirstTwenty_andLeavesTheDefaultSortToTheService() throws Exception {
        when(taskService.history(any(), any(), eq(userId))).thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

        mockMvc.perform(get("/api/tasks/history").cookie(accessToken)).andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(taskService).history(eq(HistoryScope.ALL), pageable.capture(), eq(userId));
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().isUnsorted()).isTrue();
    }

    @Test
    void history_passesPageAndSortToTheService_andCapsTheSizeAt100() throws Exception {
        when(taskService.history(any(), any(), eq(userId))).thenReturn(new PageResponse<>(List.of(), 1, 100, 0, 0));

        mockMvc.perform(get("/api/tasks/history").cookie(accessToken)
                        .param("page", "1").param("size", "100000").param("sort", "completedAt,asc"))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(taskService).history(eq(HistoryScope.ALL), pageable.capture(), eq(userId));
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(1);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
        assertThat(pageable.getValue().getSort()).containsExactly(Sort.Order.asc("completedAt"));
    }

    @Test
    void history_passesTheScope_andRejectsAnUnknownOne() throws Exception {
        when(taskService.history(any(), any(), eq(userId))).thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

        mockMvc.perform(get("/api/tasks/history").cookie(accessToken).param("scope", "team")).andExpect(status().isOk());
        verify(taskService).history(eq(HistoryScope.TEAM), any(), eq(userId));

        mockMvc.perform(get("/api/tasks/history").cookie(accessToken).param("scope", "everything"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void history_withASortFieldThatIsNotAllowed_returns400() throws Exception {
        when(taskService.history(any(), any(), eq(userId)))
                .thenThrow(new BadRequestException(
                        "Cannot sort by 'password'. Allowed: [completedAt, createdAt, dueDate, priority, status, title]"));

        mockMvc.perform(get("/api/tasks/history").cookie(accessToken).param("sort", "password"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.result").value(false));
    }

    @Test
    void history_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/tasks/history"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.result").value(false));
        verifyNoInteractions(taskService);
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
                                {"version": 0, "title": "Buy milk", "status": "IN_PROGRESS", "priority": "MEDIUM"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));
    }

    @Test
    void update_withoutVersion_returns400WithFieldError() throws Exception {
        mockMvc.perform(put("/api/tasks/{id}", taskId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Buy milk", "status": "IN_PROGRESS", "priority": "MEDIUM"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.version").value("must not be null"));
        verifyNoInteractions(taskService);
    }

    @Test
    void update_fromAStaleVersion_returns409InResponseUtilShape() throws Exception {
        when(taskService.update(eq(taskId), any(UpdateTaskRequest.class), eq(userId)))
                .thenThrow(new ConflictException("The task was changed since you loaded it"));

        mockMvc.perform(put("/api/tasks/{id}", taskId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": 0, "title": "Buy milk", "status": "IN_PROGRESS", "priority": "MEDIUM"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.data").doesNotExist());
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
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.data.id").value("has an invalid value"))
                .andExpect(content().string(not(containsString("java.util.UUID"))));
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
    void changeStatus_returns200WithTheTask() throws Exception {
        when(taskService.changeStatus(taskId, TaskStatus.IN_PROGRESS, userId)).thenReturn(taskResponse(TaskStatus.IN_PROGRESS));

        mockMvc.perform(patch("/api/tasks/{id}/status", taskId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "IN_PROGRESS"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(true))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));
    }

    @Test
    void changeStatus_withoutAStatus_returns400WithAFieldError() throws Exception {
        mockMvc.perform(patch("/api/tasks/{id}/status", taskId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.data.status").value("must not be null"));
        verify(taskService, never()).changeStatus(any(), any(), any());
    }

    @Test
    void changeStatus_withAnUnknownStatus_returns400WithTheAllowedValues() throws Exception {
        mockMvc.perform(patch("/api/tasks/{id}/status", taskId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "WRONG"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.status").value("must be one of [TODO, IN_PROGRESS, IN_REVIEW, DONE]"));
        verify(taskService, never()).changeStatus(any(), any(), any());
    }

    @Test
    void changeStatus_withoutAToken_returns401() throws Exception {
        mockMvc.perform(patch("/api/tasks/{id}/status", taskId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "DONE"}
                                """))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(taskService);
    }

    @Test
    void changeStatus_withoutTheCsrfHeader_returns403() throws Exception {
        mockMvc.perform(patch("/api/tasks/{id}/status", taskId).cookie(accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "DONE"}
                                """))
                .andExpect(status().isForbidden());
        verifyNoInteractions(taskService);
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

    @Test
    void timeline_returnsTheEntriesAndTheDurations() throws Exception {
        UserSummary me = new UserSummary(userId, "Aiman");
        when(taskService.timeline(taskId, userId)).thenReturn(new TaskTimelineResponse(
                List.of(new TimelineEntry(TaskHistoryAction.COMPLETED, "status", "IN_PROGRESS", "DONE", me, Instant.parse("2026-12-15T02:00:00Z"))),
                new TimelineDurations(60L, 120L, 180L, true, userId)));

        mockMvc.perform(get("/api/tasks/{id}/history", taskId).cookie(accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entries[0].action").value("COMPLETED"))
                .andExpect(jsonPath("$.data.entries[0].changedBy.fullName").value("Aiman"))
                .andExpect(jsonPath("$.data.durations.leadTimeSeconds").value(180))
                .andExpect(jsonPath("$.data.durations.finishedOnTime").value(true));
    }

    @Test
    void timeline_ofAPersonalTaskOrSomeoneElsesTask_returns404() throws Exception {
        when(taskService.timeline(taskId, userId)).thenThrow(new ResourceNotFoundException("Task not found"));

        mockMvc.perform(get("/api/tasks/{id}/history", taskId).cookie(accessToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.result").value(false));
    }

    @Test
    void timeline_withoutAToken_returns401() throws Exception {
        mockMvc.perform(get("/api/tasks/{id}/history", taskId)).andExpect(status().isUnauthorized());
        verifyNoInteractions(taskService);
    }

    @Test
    void assign_returnsTheTask() throws Exception {
        UUID assignee = UUID.randomUUID();
        when(taskService.assign(taskId, assignee, userId)).thenReturn(taskResponse(TaskStatus.TODO));

        mockMvc.perform(put("/api/tasks/{id}/assignee", taskId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\": \"" + assignee + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(taskId.toString()));
    }

    @Test
    void assign_withoutAnAssignee_returns400() throws Exception {
        mockMvc.perform(put("/api/tasks/{id}/assignee", taskId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.assigneeId").exists());
        verifyNoInteractions(taskService);
    }

    @Test
    void assign_toSomeoneOutsideTheTeam_returns400() throws Exception {
        UUID outsider = UUID.randomUUID();
        when(taskService.assign(taskId, outsider, userId)).thenThrow(new BadRequestException("The assignee must be a member of the team"));

        mockMvc.perform(put("/api/tasks/{id}/assignee", taskId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\": \"" + outsider + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg").value("The assignee must be a member of the team"));
    }

    @Test
    void delete_ofATeamTaskByAMemberWhoIsNotTheOwnerOrLeader_returns403() throws Exception {
        doThrow(new ForbiddenException("Only the task owner or the team leader can delete a team task"))
                .when(taskService).delete(taskId, userId);

        mockMvc.perform(delete("/api/tasks/{id}", taskId).cookie(accessToken).with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.result").value(false));
    }

    @Test
    void search_passesTheTeamIdToTheService() throws Exception {
        UUID teamId = UUID.randomUUID();
        when(taskService.search(any(), any(), any(), any(), eq(userId))).thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

        mockMvc.perform(get("/api/tasks").cookie(accessToken).param("teamId", teamId.toString()))
                .andExpect(status().isOk());

        verify(taskService).search(eq(null), eq(null), eq(teamId), any(Pageable.class), eq(userId));
    }

    @Test
    void assign_withoutAToken_returns401() throws Exception {
        mockMvc.perform(put("/api/tasks/{id}/assignee", taskId).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\": \"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(taskService);
    }

    private TaskResponse taskResponse(TaskStatus status) {
        UserSummary me = new UserSummary(userId, "Aiman");
        Instant now = Instant.now();
        return new TaskResponse(taskId, 0L, "Buy milk", null, status, TaskPriority.MEDIUM, null, null,
                me, me, status == TaskStatus.DONE ? now : null, now, now);
    }
}
