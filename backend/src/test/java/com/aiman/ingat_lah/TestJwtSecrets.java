package com.aiman.ingat_lah;

import org.springframework.test.context.DynamicPropertyRegistrar;

import java.security.SecureRandom;
import java.util.Base64;

/** A fresh random JWT key per test context, so no secret is committed for tests either. */
public final class TestJwtSecrets {

    private TestJwtSecrets() {
    }

    public static DynamicPropertyRegistrar randomSecretRegistrar() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        String secret = Base64.getEncoder().encodeToString(key);
        return registry -> registry.add("app.jwt.secret", () -> secret);
    }
}
