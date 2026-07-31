package com.huaweidb.identity;

import java.util.Objects;

public record LocalPasswordCredential(String username, String password)
        implements AuthenticationCredential {

    public LocalPasswordCredential {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(password, "password");
    }

    @Override
    public String toString() {
        return "LocalPasswordCredential[username=" + username + ", password=[REDACTED]]";
    }
}
