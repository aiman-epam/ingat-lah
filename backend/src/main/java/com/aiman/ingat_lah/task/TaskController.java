package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.ResponseUtil;
import com.aiman.ingat_lah.common.openapi.ApiData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import com.aiman.ingat_lah.security.AuthUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The owner and the current user are always the authenticated user, never a value from the request. */
@Tag(name = "Tasks", description = "My personal tasks and the tasks of my teams. A personal task is for its owner only. A team task is for every member of the team.")
@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private static final int DEFAULT_PAGE_SIZE = 20;

    private final TaskService taskService;

    /**
     * Examples: {@code ?status=TODO&priority=HIGH&page=0&size=20&sort=dueDate,asc}. Pages count from 0, the default
     * is 20 tasks (newest first, decided in {@code TaskSortPolicy}), and a larger {@code size} is capped (see {@code spring.data.web.pageable}).
     */
    @Operation(summary = "List my tasks", description = "My personal tasks that are not done. Team tasks are on the board, and finished tasks are in the history. With `teamId`, every task of that team (the board; a team that is not mine gives an empty page). Filter by status, priority and team, sort, and page. Newest first unless `sort` says otherwise.")
    @ApiData(value = TaskResponse.class, page = true)
    @GetMapping
    public ResponseEntity<ResponseUtil> search(
            @RequestParam(required = false) TaskStatus status,
            @RequestParam(required = false) TaskPriority priority,
            @RequestParam(required = false) UUID teamId,
            @ParameterObject @PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(
                taskService.search(status, priority, teamId, pageable, currentUser.id())));
    }

    /**
     * The finished tasks, most recently finished first. Paging and {@code sort} work as on the list, for example
     * {@code ?sort=title,asc&page=0&size=20}. A literal path, so it is never read as a task id.
     */
    @Operation(summary = "List my finished tasks", description = "My finished tasks (DONE): personal ones and team tasks assigned to me now. `scope` is `all` (default), `personal` or `team`, anything else is a 400. Last finished first. Same paging and sorting as the list.")
    @ApiData(value = TaskResponse.class, page = true)
    @GetMapping("/history")
    public ResponseEntity<ResponseUtil> history(
            @RequestParam(required = false, defaultValue = "all") String scope,
            @ParameterObject @PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.history(HistoryScope.parse(scope), pageable, currentUser.id())));
    }

    @Operation(summary = "Create a task", description = "The owner is you. The status starts as TODO, and the assignee is you.")
    @ApiData(value = TaskResponse.class, status = 201)
    @PostMapping
    public ResponseEntity<ResponseUtil> create(
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseUtil.success(taskService.create(request, currentUser.id())));
    }

    @Operation(summary = "Get one of my tasks")
    @ApiData(TaskResponse.class)
    @GetMapping("/{id}")
    public ResponseEntity<ResponseUtil> get(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.get(id, currentUser.id())));
    }

    @Operation(summary = "Replace a task's fields", description = "A missing description or due date clears it.")
    @ApiData(TaskResponse.class)
    @PutMapping("/{id}")
    public ResponseEntity<ResponseUtil> update(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTaskRequest request,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.update(id, request, currentUser.id())));
    }

    @Operation(summary = "Mark a task done", description = "Completing a task that is already done changes nothing.")
    @ApiData(TaskResponse.class)
    @PatchMapping("/{id}/complete")
    public ResponseEntity<ResponseUtil> complete(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.complete(id, currentUser.id())));
    }

    @Operation(summary = "Set a task's status", description = "Start, finish or reopen a task without sending its other fields. Asking for the status it already has changes nothing.")
    @ApiData(TaskResponse.class)
    @PatchMapping("/{id}/status")
    public ResponseEntity<ResponseUtil> changeStatus(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTaskStatusRequest request,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.changeStatus(id, request.status(), currentUser.id())));
    }

    @Operation(summary = "Get the timeline of a team task", description = "Every change, oldest first, and the durations of the last completion (time to start, time to finish, lead time, finished on time). Every member of the team can read it. A personal task has no history, so it is a 404.")
    @ApiData(TaskTimelineResponse.class)
    @GetMapping("/{id}/history")
    public ResponseEntity<ResponseUtil> timeline(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.timeline(id, currentUser.id())));
    }

    @Operation(summary = "Assign a task", description = "A team task: to a current member of the team (400 otherwise). A personal task: only to its owner. Assigning the current assignee changes nothing.")
    @ApiData(TaskResponse.class)
    @PutMapping("/{id}/assignee")
    public ResponseEntity<ResponseUtil> assign(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateAssigneeRequest request,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.assign(id, request.assigneeId(), currentUser.id())));
    }

    @Operation(summary = "Delete a task", description = "A soft delete: the task disappears from every list and from the history. A team task can only be deleted by its owner or the team leader (403 for other members).")
    @ApiData
    @DeleteMapping("/{id}")
    public ResponseEntity<ResponseUtil> delete(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        taskService.delete(id, currentUser.id());
        return ResponseEntity.ok(ResponseUtil.success());
    }
}
