package com.aiman.ingat_lah.health;

import com.aiman.ingat_lah.common.ResponseUtil;
import com.aiman.ingat_lah.common.openapi.ApiData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Health")
@RestController
@RequestMapping("/api/health")
@RequiredArgsConstructor
public class HealthController {

    private final HealthService healthService;

    @Operation(summary = "Check that the API and its database are up", description = "Answers within about 3 seconds even when the database is down.")
    @SecurityRequirements
    @ApiData(HealthResponse.class)
    @ApiResponse(responseCode = "503", description = "The database is down. `data` says which part.")
    @GetMapping
    public ResponseEntity<ResponseUtil> health() {
        HealthResponse health = healthService.check();
        if (HealthResponse.UP.equals(health.status())) {
            return ResponseEntity.ok(ResponseUtil.success(health));
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ResponseUtil.createErrorResponse("Service unavailable", health));
    }
}
