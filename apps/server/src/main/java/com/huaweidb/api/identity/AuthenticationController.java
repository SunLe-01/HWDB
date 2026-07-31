package com.huaweidb.api.identity;

import com.huaweidb.contracts.v1.LoginRequest;
import com.huaweidb.contracts.v1.LogoutRequest;
import com.huaweidb.contracts.v1.RefreshTokenRequest;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.contracts.v1.TokenResponse;
import com.huaweidb.identity.AuthenticationService;
import com.huaweidb.identity.LocalPasswordCredential;
import com.huaweidb.identity.SubjectContextAccessor;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping
public class AuthenticationController {

    private final AuthenticationService authenticationService;
    private final SubjectContextAccessor subjectContextAccessor;

    public AuthenticationController(
            AuthenticationService authenticationService,
            SubjectContextAccessor subjectContextAccessor) {
        this.authenticationService = authenticationService;
        this.subjectContextAccessor = subjectContextAccessor;
    }

    @PostMapping("/auth/dev/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        TokenResponse response =
                authenticationService.login(
                        new LocalPasswordCredential(request.username(), request.password()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }

    @PostMapping("/api/v1/auth/refresh")
    public ResponseEntity<TokenResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        TokenResponse response = authenticationService.refresh(request.refreshToken());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }

    @PostMapping("/api/v1/auth/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody LogoutRequest request) {
        SubjectContext subject = subjectContextAccessor.requireCurrent();
        authenticationService.logout(request.refreshToken(), subject.subjectId());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/api/v1/identity/me")
    public ResponseEntity<SubjectContext> currentIdentity() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(subjectContextAccessor.requireCurrent());
    }
}
