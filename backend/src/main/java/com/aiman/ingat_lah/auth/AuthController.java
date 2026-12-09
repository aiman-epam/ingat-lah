package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.ResponseUtil;
import com.aiman.ingat_lah.security.AuthCookieManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final AuthCookieManager authCookieManager;

    /**
     * Call once on app start-up, before any POST. The response carries the {@code XSRF-TOKEN} cookie
     * (set by {@code CsrfCookieFilter}). Any other GET does the same; this one exists so clients have an obvious place to get it.
     */
    @GetMapping("/csrf")
    public ResponseEntity<ResponseUtil> csrf() {
        return ResponseEntity.ok(ResponseUtil.success());
    }

    @PostMapping("/register")
    public ResponseEntity<ResponseUtil> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseUtil.success(authService.register(request)));
    }

    @PostMapping("/login")
    public ResponseEntity<ResponseUtil> login(@Valid @RequestBody LoginRequest request,
                                              HttpServletRequest httpRequest,
                                              HttpServletResponse httpResponse) {
        LoginResult result = authService.login(request);
        authCookieManager.writeLoginCookies(result.accessToken(), result.expiresIn(), httpRequest, httpResponse);
        return ResponseEntity.ok(ResponseUtil.success(
                new LoginResponse(result.user(), result.expiresIn().toSeconds())));
    }

    /** Public on purpose: a user with an expired token must still be able to clear the cookie. Still CSRF-protected. */
    @PostMapping("/logout")
    public ResponseEntity<ResponseUtil> logout(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        authCookieManager.clearLoginCookies(httpRequest, httpResponse);
        return ResponseEntity.ok(ResponseUtil.success());
    }
}
