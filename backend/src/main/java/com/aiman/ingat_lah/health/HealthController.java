package com.aiman.ingat_lah.health;

import com.aiman.ingat_lah.common.ResponseUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/health")
@RequiredArgsConstructor
public class HealthController {

    private final HealthService healthService;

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
