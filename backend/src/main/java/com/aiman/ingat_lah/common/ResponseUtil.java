package com.aiman.ingat_lah.common;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * The single response body shape for every endpoint, success or error.
 * The HTTP status (set via {@code ResponseEntity}) is the only status code.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResponseUtil {

    public static final String SUCCESS_MSG = "Success";
    public static final String FAILED_MSG = "Failed!";

    /** The {@code timestamp} field is always Malaysia time, whatever time zone the server runs in. */
    public static final ZoneId TIMESTAMP_ZONE = ZoneId.of("Asia/Kuala_Lumpur");

    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private boolean result;
    private String msg;
    private String timestamp;
    private Object data;

    public static ResponseUtil success() {
        return success(null);
    }

    public static ResponseUtil success(Object data) {
        return ResponseUtil.builder()
                .result(true)
                .msg(SUCCESS_MSG)
                .timestamp(now())
                .data(data)
                .build();
    }

    public static ResponseUtil failure() {
        return createErrorResponse(FAILED_MSG);
    }

    public static ResponseUtil createErrorResponse(String errorMsg) {
        return createErrorResponse(errorMsg, null);
    }

    public static ResponseUtil createErrorResponse(String errorMsg, Object data) {
        return ResponseUtil.builder()
                .result(false)
                .msg(errorMsg)
                .timestamp(now())
                .data(data)
                .build();
    }

    private static String now() {
        return LocalDateTime.now(TIMESTAMP_ZONE).format(TIMESTAMP_FORMAT);
    }
}
