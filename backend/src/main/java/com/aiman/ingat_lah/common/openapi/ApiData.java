package com.aiman.ingat_lah.common.openapi;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Says what a controller method puts in {@code data}. Every endpoint returns the same {@code ResponseUtil} envelope, so
 * Swagger cannot tell the real shape from the return type. {@link ApiEnvelopeCustomizer} wraps this type in the envelope.
 * Each endpoint needs it: a test fails for one that has none.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ApiData {

    /** The type of {@code data}. {@code Void} means the endpoint returns no data. */
    Class<?> value() default Void.class;

    /** {@code data} is a {@code PageResponse} of {@link #value()}. */
    boolean page() default false;

    /** The status the method really returns. It is set with {@code ResponseEntity}, so Swagger cannot see it. */
    int status() default 200;
}
