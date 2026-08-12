package com.huaweidb.identity.internal;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.DevelopmentSessionRequest;
import com.huaweidb.contracts.v1.TokenResponse;
import com.huaweidb.identity.AuthenticatedIdentity;
import com.huaweidb.identity.AuthenticationRejectedException;
import com.huaweidb.identity.AuthenticationService;
import com.huaweidb.identity.IdentityProvider;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class LocalAuthenticationService implements AuthenticationService {

    private final IdentityProvider identityProvider;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RefreshTokenFactory refreshTokenFactory;
    private final JwtTokenIssuer jwtTokenIssuer;
    private final AuditRecorder auditRecorder;
    private final HuaweiDbProperties.SecuritySettings settings;
    private final HuaweiDbProperties.IdentitySettings identitySettings;

    LocalAuthenticationService(
            IdentityProvider identityProvider,
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            RefreshTokenFactory refreshTokenFactory,
            JwtTokenIssuer jwtTokenIssuer,
            AuditRecorder auditRecorder,
            HuaweiDbProperties properties) {
        this.identityProvider = identityProvider;
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.refreshTokenFactory = refreshTokenFactory;
        this.jwtTokenIssuer = jwtTokenIssuer;
        this.auditRecorder = auditRecorder;
        this.settings = properties.security();
        this.identitySettings = properties.identity();
    }

    @Override
    @Transactional(noRollbackFor = AuthenticationRejectedException.class)
    public TokenResponse startDevelopmentSession(DevelopmentSessionRequest.Role role) {
        try {
            if (!identitySettings.developmentSessionEnabled() || settingsModeIsOidcOnly()) {
                throw new AuthenticationRejectedException();
            }
            String subjectId =
                    switch (role) {
                        case SALES_ANALYST -> "usr-east-analyst";
                        case REGION_MANAGER -> "usr-south-manager";
                        case DATA_ADMIN -> "usr-data-admin";
                    };
            AuthenticatedIdentity identity = identityProvider.resolveActiveIdentity(subjectId);
            TokenResponse response = issueTokenPair(identity, Instant.now());
            auditAuthentication(
                    identity.subjectContext().subjectId(),
                    AuditEvent.Outcome.SUCCESS,
                    "DEVELOPMENT_SESSION_STARTED");
            return response;
        } catch (AuthenticationRejectedException exception) {
            auditAuthentication(null, AuditEvent.Outcome.DENIED, "DEVELOPMENT_SESSION_REJECTED");
            throw exception;
        }
    }

    @Override
    @Transactional(noRollbackFor = AuthenticationRejectedException.class)
    public TokenResponse refresh(String refreshToken) {
        if (settingsModeIsOidcOnly()) {
            throw rejectedRefresh("LOCAL_REFRESH_DISABLED");
        }
        Instant now = Instant.now();
        RefreshTokenEntity current =
                refreshTokenRepository
                        .findByTokenHash(refreshTokenFactory.hash(refreshToken))
                        .orElseThrow(() -> rejectedRefresh("REFRESH_TOKEN_UNKNOWN"));
        if (current.isRevoked()) {
            if (current.wasRotated()) {
                revokeSubjectTokens(current.userId(), now);
            }
            throw rejectedRefresh("REFRESH_TOKEN_REPLAYED");
        }
        if (!current.expiresAt().isAfter(now)) {
            current.revoke(now);
            throw rejectedRefresh("REFRESH_TOKEN_EXPIRED");
        }

        AuthenticatedIdentity identity = identityProvider.resolveActiveIdentity(current.userId());
        if (identity.tokenVersion() != current.tokenVersion()) {
            current.revoke(now);
            throw rejectedRefresh("REFRESH_TOKEN_VERSION_REVOKED");
        }

        RefreshTokenFactory.IssuedRefreshToken next =
                refreshTokenFactory.create(
                        current.userId(), identity.tokenVersion(), now, settings.refreshTokenTtl());
        refreshTokenRepository.saveAndFlush(next.entity());
        current.rotateTo(next.entity().refreshTokenId(), now);
        refreshTokenRepository.flush();
        JwtTokenIssuer.IssuedAccessToken access = jwtTokenIssuer.issue(identity, now);
        auditAuthentication(
                identity.subjectContext().subjectId(),
                AuditEvent.Outcome.SUCCESS,
                "REFRESH_TOKEN_ROTATED");
        return response(access, next, now);
    }

    @Override
    @Transactional(noRollbackFor = AuthenticationRejectedException.class)
    public void logout(String refreshToken, String authenticatedSubjectId) {
        if (settingsModeIsOidcOnly()) {
            throw rejectedRefresh("LOCAL_LOGOUT_DISABLED");
        }
        Instant now = Instant.now();
        RefreshTokenEntity current =
                refreshTokenRepository
                        .findByTokenHash(refreshTokenFactory.hash(refreshToken))
                        .orElseThrow(() -> rejectedRefresh("LOGOUT_TOKEN_UNKNOWN"));
        if (!current.userId().equals(authenticatedSubjectId)) {
            throw rejectedRefresh("LOGOUT_SUBJECT_MISMATCH");
        }
        revokeSubjectTokens(authenticatedSubjectId, now);
        auditAuthentication(
                authenticatedSubjectId, AuditEvent.Outcome.SUCCESS, "TOKEN_FAMILY_REVOKED");
    }

    private TokenResponse issueTokenPair(AuthenticatedIdentity identity, Instant now) {
        RefreshTokenFactory.IssuedRefreshToken refresh =
                refreshTokenFactory.create(
                        identity.subjectContext().subjectId(),
                        identity.tokenVersion(),
                        now,
                        settings.refreshTokenTtl());
        refreshTokenRepository.saveAndFlush(refresh.entity());
        JwtTokenIssuer.IssuedAccessToken access = jwtTokenIssuer.issue(identity, now);
        return response(access, refresh, now);
    }

    private TokenResponse response(
            JwtTokenIssuer.IssuedAccessToken access,
            RefreshTokenFactory.IssuedRefreshToken refresh,
            Instant issuedAt) {
        return new TokenResponse(
                ContractVersions.V1,
                TokenResponse.TokenType.Bearer,
                access.value(),
                secondsBetween(issuedAt, access.expiresAt()),
                refresh.value(),
                secondsBetween(issuedAt, refresh.entity().expiresAt()));
    }

    private static long secondsBetween(Instant start, Instant end) {
        return start.until(end, ChronoUnit.SECONDS);
    }

    private void revokeSubjectTokens(String userId, Instant now) {
        UserEntity user =
                userRepository.findById(userId).orElseThrow(AuthenticationRejectedException::new);
        user.incrementTokenVersion();
        refreshTokenRepository.revokeAllActiveForUser(userId, now);
        userRepository.flush();
        refreshTokenRepository.flush();
    }

    private AuthenticationRejectedException rejectedRefresh(String reasonCode) {
        auditAuthentication(null, AuditEvent.Outcome.DENIED, reasonCode);
        return new AuthenticationRejectedException();
    }

    private void auditAuthentication(
            String actorId, AuditEvent.Outcome outcome, String reasonCode) {
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.AUTHENTICATION,
                        actorId,
                        outcome,
                        "identity",
                        "local-authentication",
                        List.of(new AuditEvent.AuditAttribute("reason_code", reasonCode))));
    }

    private boolean settingsModeIsOidcOnly() {
        return !identitySettings.acceptsLocalTokens(Instant.now());
    }
}
