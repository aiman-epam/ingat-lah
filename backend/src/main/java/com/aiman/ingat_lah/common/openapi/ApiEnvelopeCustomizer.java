package com.aiman.ingat_lah.common.openapi;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.converter.ResolvedSchema;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.BooleanSchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Map;

/**
 * Describes the real response of every endpoint. Controllers return {@code ResponseEntity<ResponseUtil>}, where
 * {@code data} is an {@code Object}, so by itself Swagger shows an empty box. This reads {@link ApiData} from each
 * controller method and builds the envelope around the real type. It also adds the error responses every endpoint
 * can give, from what the endpoint needs (a login, a body, an id, a CSRF header).
 * <p>
 * An {@code @ApiResponse} on a method adds an error that is specific to that endpoint (for example 409 on register). It
 * only needs a status and a description: this class gives it the error envelope.
 */
@Component
public class ApiEnvelopeCustomizer implements OpenApiCustomizer {

    private static final String JSON = "application/json";
    private static final String ERROR_SCHEMA = "ErrorResponse";
    private static final String APP_PACKAGE = "com.aiman.ingat_lah";

    private final RequestMappingHandlerMapping handlerMapping;

    public ApiEnvelopeCustomizer(RequestMappingHandlerMapping handlerMapping) {
        this.handlerMapping = handlerMapping;
    }

    @Override
    public void customise(OpenAPI openApi) {
        Components components = openApi.getComponents();
        components.addSchemas(ERROR_SCHEMA, errorEnvelope());

        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
            HandlerMethod handler = entry.getValue();
            ApiData data = handler.getMethodAnnotation(ApiData.class);
            if (data == null || !handler.getBeanType().getName().startsWith(APP_PACKAGE)) {
                continue;
            }
            for (String path : entry.getKey().getPathPatternsCondition().getPatternValues()) {
                PathItem item = openApi.getPaths().get(path);
                for (RequestMethod method : entry.getKey().getMethodsCondition().getMethods()) {
                    Operation operation = item == null ? null : operationOf(item, method);
                    if (operation != null) {
                        describe(operation, path, method, data, components);
                    }
                }
            }
        }
        // Every response is described by the envelope now, so Swagger's generic one is no longer used.
        if (components.getSchemas() != null) {
            components.getSchemas().remove("ResponseUtil");
        }
    }

    private void describe(Operation operation, String path, RequestMethod method, ApiData data, Components components) {
        ApiResponses responses = operation.getResponses();
        // Swagger guessed "200". The method may return another status, and the real body is wrapped.
        responses.remove("200");
        responses.addApiResponse(String.valueOf(data.status()), json("Success", successEnvelope(data, components)));

        boolean secured = operation.getSecurity() == null || !operation.getSecurity().isEmpty();
        // Cookies and headers are not validated, so they do not make a 400 possible.
        boolean hasInput = operation.getRequestBody() != null || hasParameterIn(operation, "query") || hasParameterIn(operation, "path");
        if (hasInput) {
            addError(responses, "400", "Validation failed. `data` maps each wrong field to its message.");
        }
        if (secured) {
            addError(responses, "401", "Not logged in, or the access token has expired. Call `POST /api/auth/refresh` once and retry.");
        }
        if (method != RequestMethod.GET) {
            addError(responses, "403", "The `X-XSRF-TOKEN` header is missing or does not match the `XSRF-TOKEN` cookie.");
        }
        if (hasPathParameter(operation)) {
            addError(responses, "404", "Not found. Something that belongs to someone else, or was deleted, looks the same.");
        }
        // Errors declared with @ApiResponse (for example 409) only have a description. Swagger fills in the generic
        // envelope for them, so replace that with the error envelope.
        responses.forEach((status, response) -> {
            if (isError(status)) {
                response.setContent(new Content().addMediaType(JSON, new MediaType().schema(errorRef())));
            }
        });
    }

    private static boolean hasPathParameter(Operation operation) {
        return hasParameterIn(operation, "path");
    }

    private static boolean hasParameterIn(Operation operation, String location) {
        return operation.getParameters() != null && operation.getParameters().stream().anyMatch(p -> location.equals(p.getIn()));
    }

    /** A status code of 400 or more. The key can also be {@code default}, which is not a number. */
    private static boolean isError(String status) {
        return status.chars().allMatch(Character::isDigit) && Integer.parseInt(status) >= 400;
    }

    private static void addError(ApiResponses responses, String status, String description) {
        if (!responses.containsKey(status)) {
            responses.addApiResponse(status, json(description, errorRef()));
        }
    }

    private Schema<?> successEnvelope(ApiData data, Components components) {
        Schema<?> dataSchema = null;
        if (data.value() != Void.class) {
            Schema<?> type = schemaOf(data.value(), components);
            dataSchema = data.page() ? page(type) : type;
        }
        return envelope(true, "Success", dataSchema);
    }

    private static Schema<?> envelope(boolean result, String msg, Schema<?> data) {
        Schema<Object> envelope = new ObjectSchema();
        envelope.addProperty("result", new BooleanSchema().example(result));
        envelope.addProperty("msg", new StringSchema().example(msg));
        envelope.addProperty("timestamp", new StringSchema().description("Malaysia time").example("2026-12-14 16:30:00"));
        if (data != null) {
            envelope.addProperty("data", data);
        }
        return envelope;
    }

    private static Schema<?> errorEnvelope() {
        Schema<?> fieldErrors = new ObjectSchema()
                .additionalProperties(new StringSchema())
                .description("Usually empty. On a 400: each wrong field and its message. On the health check's 503: the status of each part.")
                .example(Json.mapper().createObjectNode().put("title", "must not be blank"));
        return envelope(false, "Validation failed", fieldErrors);
    }

    /** A {@code PageResponse}: the same fields as the record, with {@code content} typed by the item schema. */
    private static Schema<?> page(Schema<?> item) {
        Schema<Object> page = new ObjectSchema();
        page.addProperty("content", new ArraySchema().items(item));
        page.addProperty("page", new IntegerSchema().description("Starts at 0").example(0));
        page.addProperty("size", new IntegerSchema().example(20));
        page.addProperty("totalElements", new IntegerSchema().format("int64").example(42));
        page.addProperty("totalPages", new IntegerSchema().example(3));
        return page;
    }

    /** A reference to the class's schema, which is added to the components when it is not there yet. */
    private static Schema<?> schemaOf(Class<?> type, Components components) {
        ResolvedSchema resolved = ModelConverters.getInstance(true)
                .resolveAsResolvedSchema(new AnnotatedType(type).resolveAsRef(true));
        resolved.referencedSchemas.forEach((name, schema) -> {
            if (components.getSchemas() == null || !components.getSchemas().containsKey(name)) {
                components.addSchemas(name, schema);
            }
        });
        return resolved.schema;
    }

    private static Schema<?> errorRef() {
        return new Schema<>().$ref("#/components/schemas/" + ERROR_SCHEMA);
    }

    private static ApiResponse json(String description, Schema<?> schema) {
        return new ApiResponse().description(description)
                .content(new Content().addMediaType(JSON, new MediaType().schema(schema)));
    }

    private static Operation operationOf(PathItem item, RequestMethod method) {
        return switch (method) {
            case GET -> item.getGet();
            case POST -> item.getPost();
            case PUT -> item.getPut();
            case PATCH -> item.getPatch();
            case DELETE -> item.getDelete();
            default -> null;
        };
    }
}
