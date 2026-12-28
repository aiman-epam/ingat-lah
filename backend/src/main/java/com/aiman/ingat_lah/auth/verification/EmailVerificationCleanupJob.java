package com.aiman.ingat_lah.auth.verification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Keeps the email_verifications table from holding links nobody used. Safe on several instances (it is one DELETE). */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmailVerificationCleanupJob {

    private final EmailVerificationService service;

    @Scheduled(cron = "${app.email-verification.purge-cron:0 30 3 * * *}")
    public void purgeExpired() {
        log.info("Purged {} expired verification link(s)", service.purgeExpired());
    }
}
