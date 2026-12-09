package com.aiman.ingat_lah.security;

import java.time.Duration;

/** What {@link AuthCookieManager} needs to write the two auth cookies. */
public interface AuthTokens {

    String accessToken();

    Duration accessTokenExpiresIn();

    String refreshToken();

    Duration refreshTokenExpiresIn();
}
