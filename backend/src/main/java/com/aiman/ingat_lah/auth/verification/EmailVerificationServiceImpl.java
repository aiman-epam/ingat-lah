package com.aiman.ingat_lah.auth.verification;

import com.aiman.ingat_lah.common.OpaqueTokens;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.mail.MailExecutorConfig;
import com.aiman.ingat_lah.mail.MailTemplates;
import com.aiman.ingat_lah.reminder.EmailSender;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import com.aiman.ingat_lah.user.UserResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * Not transactional itself: each step that writes uses a short {@link TransactionTemplate}, so nothing waits for a mail
 * inside a transaction, and a rolled-back step sends no mail.
 */
@Slf4j
@Service
public class EmailVerificationServiceImpl implements EmailVerificationService {

    private final EmailVerificationRepository repository;
    private final UserRepository userRepository;
    private final EmailVerificationProperties properties;
    private final EmailSender emailSender;
    private final MailTemplates templates;
    private final Executor mailExecutor;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public EmailVerificationServiceImpl(EmailVerificationRepository repository, UserRepository userRepository,
                                        EmailVerificationProperties properties, EmailSender emailSender,
                                        MailTemplates templates,
                                        @Qualifier(MailExecutorConfig.MAIL_EXECUTOR) Executor mailExecutor,
                                        Clock clock, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.properties = properties;
        this.emailSender = emailSender;
        this.templates = templates;
        this.mailExecutor = mailExecutor;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Override
    public void sendLink(UserResponse user) {
        Optional<String> token;
        try {
            token = transactions.execute(status -> issue(user.id()));
        } catch (DataIntegrityViolationException e) {
            // Another request gave this user a link at the same moment. That one sends the mail.
            return;
        }
        if (token != null && token.isPresent()) {
            dispatch(user, token.get());
        }
    }

    @Override
    public void resend(String email) {
        userRepository.findByEmail(User.normalizeEmail(email))
                .filter(user -> !user.isEmailVerified())
                .ifPresent(user -> sendLink(new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.getCreatedAt())));
    }

    @Override
    public void verify(String token) {
        Instant now = clock.instant();
        Boolean used = transactions.execute(status -> {
            Optional<EmailVerification> found = repository.findByTokenHash(OpaqueTokens.hash(token))
                    .filter(v -> v.getExpiresAt().isAfter(now));
            if (found.isEmpty() || repository.deleteOne(found.get().getId()) != 1) {
                return false;
            }
            // Locked first, so this cannot run in the middle of a replaced registration (see UserService).
            User user = userRepository.findByIdForUpdate(found.get().getUser().getId()).orElseThrow();
            if (!user.isEmailVerified()) {
                user.setEmailVerifiedAt(now);
            }
            return true;
        });
        if (!Boolean.TRUE.equals(used)) {
            throw new ResourceNotFoundException("This link is not valid");
        }
    }

    @Override
    public int purgeExpired() {
        Integer deleted = transactions.execute(status -> repository.deleteExpired(clock.instant()));
        return deleted == null ? 0 : deleted;
    }

    /** Replaces the user's link with a new one, or returns empty when one was made within the cooldown. */
    private Optional<String> issue(UUID userId) {
        Instant now = clock.instant();
        if (repository.existsSentAfter(userId, now.minus(properties.resendCooldown()))) {
            return Optional.empty();
        }
        String token = OpaqueTokens.generate();
        repository.deleteByUserId(userId);
        repository.flush();
        repository.save(EmailVerification.of(userRepository.getReferenceById(userId), OpaqueTokens.hash(token),
                now.plus(properties.ttl())));
        return Optional.of(token);
    }

    private void dispatch(UserResponse user, String token) {
        String link = properties.frontendUrl() + "/verify#" + token;
        long hours = properties.ttl().toHours();
        try {
            mailExecutor.execute(() -> send(user, link, hours));
        } catch (RuntimeException e) {
            log.error("Verification mail for user {} dropped: the mail queue is full", user.id());
        }
    }

    private void send(UserResponse user, String link, long hours) {
        try {
            String subject = "Confirm your email for Ingat-lah";
            String text = "Hi " + user.fullName() + ",\n\nConfirm your email to start using Ingat-lah:\n" + link
                    + "\n\nThe link works once and expires in " + hours + " hours.\n\n-- Ingat-lah";
            String html = templates.render("verify", Map.of(
                    "pageTitle", subject,
                    "heading", "Confirm your email",
                    "footer", "You got this because this address was used to sign up for Ingat-lah. If it was not you, ignore this email.",
                    "name", user.fullName(),
                    "link", link,
                    "hours", String.valueOf(hours)));
            emailSender.send(user.email(), subject, text, html);
        } catch (RuntimeException e) {
            // Never the address or the link: both are secrets of the user.
            log.warn("Verification mail for user {} was not sent: {}", user.id(), e.getClass().getSimpleName());
        }
    }
}
