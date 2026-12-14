package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.ResponseUtil;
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

/** The owner is always the authenticated user, never a value from the request. */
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
    @GetMapping
    public ResponseEntity<ResponseUtil> search(
            @RequestParam(required = false) TaskStatus status,
            @RequestParam(required = false) TaskPriority priority,
            @PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(
                taskService.search(status, priority, pageable, currentUser.id())));
    }

    /**
     * The finished tasks, most recently finished first. Paging and {@code sort} work as on the list, for example
     * {@code ?sort=title,asc&page=0&size=20}. A literal path, so it is never read as a task id.
     */
    @GetMapping("/history")
    public ResponseEntity<ResponseUtil> history(
            @PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.history(pageable, currentUser.id())));
    }

    @PostMapping
    public ResponseEntity<ResponseUtil> create(
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseUtil.success(taskService.create(request, currentUser.id())));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ResponseUtil> get(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.get(id, currentUser.id())));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ResponseUtil> update(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTaskRequest request,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.update(id, request, currentUser.id())));
    }

    @PatchMapping("/{id}/complete")
    public ResponseEntity<ResponseUtil> complete(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        return ResponseEntity.ok(ResponseUtil.success(taskService.complete(id, currentUser.id())));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ResponseUtil> delete(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthUser currentUser
    ) {
        taskService.delete(id, currentUser.id());
        return ResponseEntity.ok(ResponseUtil.success());
    }
}
