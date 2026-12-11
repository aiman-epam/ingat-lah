package com.aiman.ingat_lah.common.logging;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Logs every public method call on a {@code @Service} bean and how long it took.
 * Arguments are not logged, so passwords and tokens never reach the logs.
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
            log.info("{} completed in {} ms", method, elapsedMs(start));
            return result;
        } catch (Throwable ex) {
            log.warn("{} failed in {} ms: {}", method, elapsedMs(start), ex.getClass().getSimpleName());
            throw ex;
        }
    }

    private static long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }
}
