package com.huaweidb.queryexecution;

import com.huaweidb.contracts.v1.SubjectContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;

/** Produces a stable, non-reversible cache namespace for one effective authorization context. */
public final class AuthorizationScopeHasher {

    private AuthorizationScopeHasher() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static String hash(SubjectContext subject) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, subject.subjectId());
            update(digest, subject.organizationId());
            update(digest, String.valueOf(subject.authorizationVersion()));
            subject.roles().stream().sorted().forEach(role -> update(digest, role));
            subject.attributes().stream()
                    .sorted(
                            Comparator.comparing(SubjectContext.SubjectAttribute::name)
                                    .thenComparing(SubjectContext.SubjectAttribute::value))
                    .forEach(
                            attribute -> {
                                update(digest, attribute.name());
                                update(digest, attribute.value());
                            });
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update((byte) (bytes.length >>> 24));
        digest.update((byte) (bytes.length >>> 16));
        digest.update((byte) (bytes.length >>> 8));
        digest.update((byte) bytes.length);
        digest.update(bytes);
    }
}
