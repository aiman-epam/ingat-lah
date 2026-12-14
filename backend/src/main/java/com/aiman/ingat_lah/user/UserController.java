package com.aiman.ingat_lah.user;

import com.aiman.ingat_lah.common.ResponseUtil;
import com.aiman.ingat_lah.common.openapi.ApiData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.aiman.ingat_lah.security.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Users")
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @Operation(summary = "Get the logged-in user")
    @ApiData(UserResponse.class)
    @GetMapping("/me")
    public ResponseEntity<ResponseUtil> me(@AuthenticationPrincipal AuthUser currentUser) {
        return ResponseEntity.ok(ResponseUtil.success(userService.getById(currentUser.id())));
    }
}
