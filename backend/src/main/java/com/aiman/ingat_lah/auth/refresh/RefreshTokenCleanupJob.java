package com.aiman.ingat_lah.auth.refresh;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Keeps the refresh_tokens table from growing forever. Safe to run on several instances at once (it's just a DELETE). */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefreshTokenCleanupJob {

    private final RefreshTokenService refreshTokenService;

    @Scheduled(cron = "${app.refresh-token.purge-cron:0 0 3 * * *}")
    public void purgeExpired() {
        int deleted = refreshTokenService.purgeExpired();
        log.info("Purged {} expired refresh token(s)", deleted);
    }
}
