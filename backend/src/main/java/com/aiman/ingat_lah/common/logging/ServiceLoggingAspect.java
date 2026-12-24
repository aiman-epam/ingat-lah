package com.aiman.ingat_lah.common.logging;

import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.health.HealthService;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Logs every public method call on a {@code @Service} bean and how long it took.
 * Arguments are not logged, so passwords and tokens never reach the logs.
 * <p>
 * Two kinds of call stay out of INFO and WARN. A health probe runs every few seconds, so it is DEBUG. An expected
 * business exception (404, 400, 401, 403, 409, 429) is DEBUG too: {@code GlobalExceptionHandler} or the rate limiter
 * already logs it, and a second line would only say the same thing.
 */
@Slf4j
@Aspect
@Component
public class ServiceLoggingAspect {

    @Around("@within(org.springframework.stereotype.Service) && execution(public * *(..))")
    public Object logExecutionTime(ProceedingJoinPoint joinPoint) throws Throwable {
        String method = joinPoint.getSignature().getDeclaringType().getSimpleName()
                + "." + joinPoint.getSignature().getName() + "()";
        long start = System.nanoTime();
        try {
            Object result = joinPoint.proceed();
            if (joinPoint.getTarget() instanceof HealthService) {
                log.debug("{} completed in {} ms", method, elapsedMs(start));
            } else {
                log.info("{} completed in {} ms", method, elapsedMs(start));
            }
            return result;
        } catch (Throwable ex) {
            if (isExpected(ex)) {
                log.debug("{} rejected in {} ms: {}", method, elapsedMs(start), ex.getClass().getSimpleName());
            } else {
                log.warn("{} failed in {} ms: {}", method, elapsedMs(start), ex.getClass().getSimpleName());
            }
            throw ex;
        }
    }

    private static boolean isExpected(Throwable ex) {
        return ex instanceof ResourceNotFoundException
                || ex instanceof BadRequestException
                || ex instanceof UnauthorizedException
                || ex instanceof ForbiddenException
                || ex instanceof ConflictException
                || ex instanceof TooManyRequestsException;
    }

    private static long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }
}
