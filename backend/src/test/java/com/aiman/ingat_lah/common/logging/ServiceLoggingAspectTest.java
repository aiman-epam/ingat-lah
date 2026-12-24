package com.aiman.ingat_lah.common.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.health.HealthResponse;
import com.aiman.ingat_lah.health.HealthService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.stereotype.Service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The aspect keeps health probes and expected errors out of INFO and WARN. */
class ServiceLoggingAspectTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(ServiceLoggingAspect.class);
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachAppender() {
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
    }

    private static <T> T proxy(T target) {
        AspectJProxyFactory factory = new AspectJProxyFactory(target);
        factory.addAspect(new ServiceLoggingAspect());
        return factory.getProxy();
    }

    private long countAt(Level level) {
        return appender.list.stream().filter(e -> e.getLevel() == level).count();
    }

    @Test
    void healthProbeWritesNoInfoLine() {
        HealthService service = proxy(new FakeHealthService());
        service.check();

        assertThat(countAt(Level.INFO)).isZero();
        assertThat(countAt(Level.DEBUG)).isEqualTo(1);
    }

    @Test
    void otherServiceCallStillWritesInfo() {
        proxy(new FakeService()).work();

        assertThat(countAt(Level.INFO)).isEqualTo(1);
    }

    @Test
    void expectedBusinessExceptionWritesNoWarn() {
        FakeService service = proxy(new FakeService());

        assertThatThrownBy(service::notFound).isInstanceOf(ResourceNotFoundException.class);

        assertThat(countAt(Level.WARN)).isZero();
        assertThat(countAt(Level.DEBUG)).isEqualTo(1);
    }

    @Test
    void unexpectedExceptionStillWritesWarn() {
        FakeService service = proxy(new FakeService());

        assertThatThrownBy(service::broken).isInstanceOf(IllegalStateException.class);

        assertThat(countAt(Level.WARN)).isEqualTo(1);
    }

    @Service
    static class FakeService {
        public void work() {
        }

        public void notFound() {
            throw new ResourceNotFoundException("Task not found");
        }

        public void broken() {
            throw new IllegalStateException("boom");
        }
    }

    @Service
    static class FakeHealthService implements HealthService {
        @Override
        public HealthResponse check() {
            return new HealthResponse(HealthResponse.UP, HealthResponse.UP);
        }
    }
}
