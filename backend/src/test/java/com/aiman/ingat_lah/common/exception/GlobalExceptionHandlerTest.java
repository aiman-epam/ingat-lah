package com.aiman.ingat_lah.common.exception;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every error must reach the client as a {@code ResponseUtil} with the right HTTP status.
 * Security filters are off here: this test is about the exception handler only.
 */
@WebMvcTest(controllers = GlobalExceptionHandlerTest.ThrowingController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class, GlobalExceptionHandlerTest.ThrowingController.class})
class GlobalExceptionHandlerTest {

    private static final String TIMESTAMP_PATTERN = "\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void customExceptions_mapToTheirStatus_inTheResponseUtilShape() throws Exception {
        expectError("not-found", 404, "Task not found");
        expectError("forbidden", 403, "Not yours");
        expectError("conflict", 409, "Already exists");
        expectError("bad-request", 400, "Bad sort field");
        expectError("unauthorized", 401, "Invalid refresh token");
    }

    @Test
    void aLostOptimisticLockRace_returns409_withoutTheEntityDetails() throws Exception {
        mockMvc.perform(get("/test/optimistic-lock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value("It was changed at the same time. Reload it and try again"))
                .andExpect(content().string(not(containsString("secret-entity"))));
    }

    @Test
    void securityExceptionsThrownInsideControllers_mapTo401And403() throws Exception {
        expectError("bad-credentials", 401, "Invalid email or password");
        expectError("access-denied", 403, "Access denied");
    }

    @Test
    void unexpectedException_returns500_withoutLeakingDetails() throws Exception {
        mockMvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value("An unexpected error occurred"))
                .andExpect(content().string(not(containsString("secret internals"))));
    }

    @Test
    void uniqueViolation_returns409_withoutTheDatabaseMessage() throws Exception {
        mockMvc.perform(get("/test/unique-violation"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.msg").value("Request conflicts with existing data"))
                .andExpect(content().string(not(containsString("alice@example.com"))));
    }

    @Test
    void otherIntegrityViolations_return500_becauseValidationShouldHaveCaughtThem() throws Exception {
        mockMvc.perform(get("/test/not-null-violation"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.msg").value("An unexpected error occurred"));
    }

    @Test
    void validationErrors_return400_withFieldErrorsInData() throws Exception {
        mockMvc.perform(post("/test/validate").contentType(MediaType.APPLICATION_JSON).content("{\"title\": \" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg").value("Validation failed"))
                .andExpect(jsonPath("$.data.title").value("must not be blank"));
    }

    @Test
    void methodValidation_returnsOneMessagePerField_notPerParameter() throws Exception {
        mockMvc.perform(post("/test/validate-method").param("page", "0")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\": \" \", \"name\": \" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg").value("Validation failed"))
                .andExpect(jsonPath("$.data.page").value("must be greater than or equal to 1"))
                .andExpect(jsonPath("$.data.title").value("must not be blank"))
                .andExpect(jsonPath("$.data.name").value("must not be blank"))
                .andExpect(jsonPath("$.data.body").doesNotExist());
    }

    @Test
    void springMvcErrors_keepTheirStatus_inTheResponseUtilShape() throws Exception {
        mockMvc.perform(get("/nowhere/at-all"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.result").value(false));
        mockMvc.perform(delete("/test/validate"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.result").value(false));
        mockMvc.perform(post("/test/validate").contentType(MediaType.APPLICATION_JSON).content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.result").value(false));
    }

    private void expectError(String path, int status, String message) throws Exception {
        mockMvc.perform(get("/test/" + path))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value(message))
                .andExpect(jsonPath("$.timestamp").value(matchesPattern(TIMESTAMP_PATTERN)))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    record Body(@NotBlank String title) {
    }

    record TwoFields(@NotBlank String title, @NotBlank String name) {
    }

    @RestController
    static class ThrowingController {

        @GetMapping("/test/{kind}")
        String throwing(@PathVariable String kind) {
            switch (kind) {
                case "not-found" -> throw new ResourceNotFoundException("Task not found");
                case "forbidden" -> throw new ForbiddenException("Not yours");
                case "conflict" -> throw new ConflictException("Already exists");
                case "bad-request" -> throw new BadRequestException("Bad sort field");
                case "unauthorized" -> throw new UnauthorizedException("Invalid refresh token");
                case "bad-credentials" -> throw new BadCredentialsException("bad");
                case "optimistic-lock" -> throw new ObjectOptimisticLockingFailureException("secret-entity", 1L);
                case "access-denied" -> throw new AccessDeniedException("denied");
                case "unique-violation" -> throw new DataIntegrityViolationException("could not execute statement",
                        new SQLException("Key (email)=(alice@example.com) already exists.", "23505"));
                case "not-null-violation" -> throw new DataIntegrityViolationException("could not execute statement",
                        new SQLException("null value in column \"title\"", "23502"));
                default -> throw new IllegalStateException("secret internals");
            }
        }

        @PostMapping("/test/validate-method")
        String validateMethod(@RequestParam @Min(1) int page, @Valid @RequestBody TwoFields body) {
            return body.title() + page;
        }

        @PostMapping("/test/validate")
        String validate(@Valid @RequestBody Body body) {
            return body.title();
        }
    }
}
