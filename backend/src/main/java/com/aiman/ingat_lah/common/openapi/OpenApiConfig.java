package com.aiman.ingat_lah.common.openapi;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The parts of the API description that belong to the whole API: the title, how to log in, and the cookie that
 * protects every endpoint. A public endpoint opts out with an empty {@code @SecurityRequirements}.
 */
@Configuration
public class OpenApiConfig {

    public static final String COOKIE_AUTH = "cookieAuth";
    public static final String ACCESS_TOKEN_COOKIE = "access_token";

    private static final String DESCRIPTION = """
            Every response has the same envelope: `result`, `msg`, `timestamp` (Malaysia time) and `data`.

            **Logging in here.** The API uses cookies, not a bearer token, and the **Authorize** button cannot set a cookie. \
            Instead, in this page: (1) call `GET /api/auth/csrf` once, (2) call `POST /api/auth/login`. \
            The browser keeps the cookies, and every later call from this page sends them. This page also copies the \
            `XSRF-TOKEN` cookie into the `X-XSRF-TOKEN` header, which every POST, PUT, PATCH and DELETE needs.

            **After 15 minutes** the access token expires. Call `POST /api/auth/refresh` and try again.

            The client flow is written out in `docs/api.md`.""";

    @Bean
    OpenAPI ingatLahOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Ingat-lah API").description(DESCRIPTION))
                .components(new Components().addSecuritySchemes(COOKIE_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.COOKIE)
                        .name(ACCESS_TOKEN_COOKIE)
                        .description("A 15-minute JWT in an HttpOnly cookie, set by `POST /api/auth/login` and renewed by "
                                + "`POST /api/auth/refresh`. The browser sends it by itself; you cannot type it in.")))
                .addSecurityItem(new SecurityRequirement().addList(COOKIE_AUTH));
    }
}
