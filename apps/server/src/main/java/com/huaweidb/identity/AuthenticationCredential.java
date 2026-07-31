package com.huaweidb.identity;

public sealed interface AuthenticationCredential
        permits LocalPasswordCredential, FederatedCredential {}
