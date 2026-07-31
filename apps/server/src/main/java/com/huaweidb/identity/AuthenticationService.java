package com.huaweidb.identity;

import com.huaweidb.contracts.v1.TokenResponse;

public interface AuthenticationService {

    TokenResponse login(LocalPasswordCredential credential);

    TokenResponse refresh(String refreshToken);

    void logout(String refreshToken, String authenticatedSubjectId);
}
