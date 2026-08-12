package com.huaweidb.identity;

import com.huaweidb.contracts.v1.DevelopmentSessionRequest;
import com.huaweidb.contracts.v1.TokenResponse;

public interface AuthenticationService {

    TokenResponse startDevelopmentSession(DevelopmentSessionRequest.Role role);

    TokenResponse refresh(String refreshToken);

    void logout(String refreshToken, String authenticatedSubjectId);
}
