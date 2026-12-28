package com.aiman.ingat_lah.auth.verification;

import com.aiman.ingat_lah.auth.LoginRateLimiter;
import com.aiman.ingat_lah.common.OpaqueTokens;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.mail.MailExecutorConfig;
import com.aiman.ingat_lah.reminder.EmailSender;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserCredentialRepository;
import com.aiman.ingat_lah.user.UserRepository;
import com.aiman.ingat_lah.user.UserResponse;
import com.aiman.ingat_lah.user.UserService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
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
    private final UserService userService;
    private final UserCredentialRepository credentialRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginRateLimiter loginRateLimiter;
    private final EmailVerificationProperties properties;
    private final EmailSender emailSender;
    private final VerificationEmailRenderer renderer;
    private final Executor mailExecutor;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public EmailVerificationServiceImpl(EmailVerificationRepository repository, UserRepository userRepository,
                                        UserService userService, UserCredentialRepository credentialRepository,
                                        PasswordEncoder passwordEncoder, LoginRateLimiter loginRateLimiter,
                                        EmailVerificationProperties properties,
                                        EmailSender emailSender, VerificationEmailRenderer renderer,
                                        @Qualifier(MailExecutorConfig.MAIL_EXECUTOR) Executor mailExecutor,
                                        Clock clock, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.userService = userService;
        this.credentialRepository = credentialRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginRateLimiter = loginRateLimiter;
        this.properties = properties;
        this.emailSender = emailSender;
        this.renderer = renderer;
        this.mailExecutor = mailExecutor;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /** A new link was made: who gets it, and the token. */
    private record Issued(UserResponse user, String token) {
    }

    @Override
    public void sendLink(UserResponse user) {
        Issued issued;
        try {
            issued = transactions.execute(status -> issue(user, true).orElse(null));
        } catch (DataIntegrityViolationException e) {
            // Another request gave this user their first link at the same moment. That one sends the mail.
            return;
        }
        if (issued != null) {
            dispatch(issued.user(), issued.token());
        }
    }

    @Override
    public PendingOutcome replacePendingRegistration(String email, String fullName, String passwordHash) {
        Object[] result = new Object[2];
        try {
            transactions.executeWithoutResult(status -> {
                Optional<UserResponse> pending = userService.lockPendingByEmail(email);
                if (pending.isEmpty()) {
                    result[0] = PendingOutcome.NONE;
                    return;
                }
                // The cap is checked before anything changes: a capped sign-up leaves the password and the link alone.
                Optional<Issued> issued = issue(pending.get(), false);
                if (issued.isEmpty()) {
                    result[0] = PendingOutcome.CAPPED;
                    return;
                }
                userService.replacePendingRegistration(pending.get().id(), fullName, passwordHash);
                result[0] = PendingOutcome.REPLACED;
                result[1] = issued.get();
            });
        } catch (DataIntegrityViolationException e) {
            return PendingOutcome.CAPPED;
        }
        if (result[1] instanceof Issued issued) {
            // The name in the mail is the new one.
            dispatch(new UserResponse(issued.user().id(), issued.user().email(), fullName, issued.user().createdAt()),
                    issued.token());
        }
        return (PendingOutcome) result[0];
    }

    @Override
    public void resend(String email) {
        userRepository.findByEmail(User.normalizeEmail(email))
                .filter(user -> !user.isEmailVerified())
                .ifPresent(user -> sendLink(new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.getCreatedAt())));
    }

    @Override
    public void verify(String token, String password) {
        Instant now = clock.instant();
        String tokenHash = OpaqueTokens.hash(token);
        // Read first and check the password outside any transaction: BCrypt takes about 100 ms of CPU.
        record Candidate(UUID linkId, UUID userId, String email, String passwordHash) {
        }
        Candidate candidate = transactions.execute(status -> repository.findByTokenHash(tokenHash)
                .filter(link -> link.getExpiresAt().isAfter(now))
                .flatMap(link -> credentialRepository.findById(link.getUser().getId())
                        .map(credential -> new Candidate(link.getId(), link.getUser().getId(), link.getUser().getEmail(),
                                credential.getPasswordHash())))
                .orElse(null));
        if (candidate == null) {
            throw new ResourceNotFoundException("This link is not valid");
        }
        // Guessing the password with a valid link is guessing a password: it shares the login limit of this email
        // (a 429 when it is used up), and it is taken before the BCrypt run.
        loginRateLimiter.consume(candidate.email());
        if (!passwordEncoder.matches(password, candidate.passwordHash())) {
            throw new ResourceNotFoundException("This link is not valid");
        }
        Boolean used = transactions.execute(status -> {
            // The account first, like a replaced sign-up does, so the two cannot deadlock or cross.
            User user = userRepository.findByIdForUpdate(candidate.userId()).orElseThrow();
            // A sign-up that replaced the password in between also replaced the token, so this deletes nothing.
            if (repository.deleteIfUnused(candidate.linkId(), tokenHash, now) != 1) {
                return false;
            }
            if (!user.isEmailVerified()) {
                user.setEmailVerifiedAt(now);
            }
            return true;
        });
        if (!Boolean.TRUE.equals(used)) {
            throw new ResourceNotFoundException("This link is not valid");
        }
        loginRateLimiter.reset(candidate.email());
    }

    @Override
    public int purgeExpired() {
        Integer deleted = transactions.execute(status -> repository.deleteExpired(clock.instant()));
        return deleted == null ? 0 : deleted;
    }

    /**
     * Gives the user a new link, in the one row they have, or returns empty when the mail cap (or, if asked, the gap
     * since the last mail) says no. The account is locked first, so two requests for one address count one after the other.
     */
    private Optional<Issued> issue(UserResponse user, boolean respectGap) {
        Instant now = clock.instant();
        userRepository.findByIdForUpdate(user.id()).orElseThrow();
        String token = OpaqueTokens.generate();
        Instant expiresAt = now.plus(properties.ttl());
        Optional<EmailVerification> existing = repository.findByUserId(user.id());
        if (existing.isEmpty()) {
            repository.save(EmailVerification.first(userRepository.getReferenceById(user.id()),
                    OpaqueTokens.hash(token), expiresAt, now));
            return Optional.of(new Issued(user, token));
        }
        EmailVerification link = existing.get();
        if (!link.mayReceiveLink(now, properties.mailWindow(), properties.maxMails(), respectGap, properties.resendCooldown())) {
            return Optional.empty();
        }
        link.replaceLink(OpaqueTokens.hash(token), expiresAt, now, properties.mailWindow());
        return Optional.of(new Issued(user, token));
    }

    private void dispatch(UserResponse user, String token) {
        String link = properties.frontendUrl() + "/verify#" + token;
        long hours = properties.ttl().toHours();
        try {
            mailExecutor.execute(() -> send(user, link, hours));
        } catch (RuntimeException e) {
            log.error("Verification mail for user {} dropped: {}", user.id(), e.getClass().getSimpleName());
        }
    }

    private void send(UserResponse user, String link, long hours) {
        try {
            VerificationEmail email = renderer.render(user.fullName(), link, hours);
            emailSender.send(user.email(), email.subject(), email.text(), email.html());
        } catch (RuntimeException e) {
            // Never the address or the link: both are secrets of the user.
            log.warn("Verification mail for user {} was not sent: {}", user.id(), e.getClass().getSimpleName());
        }
    }
}
