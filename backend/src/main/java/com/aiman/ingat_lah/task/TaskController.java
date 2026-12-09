package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.ResponseUtil;
import com.aiman.ingat_lah.security.AuthUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The owner is always the authenticated user, never a value from the request. */
@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskService taskService;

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
