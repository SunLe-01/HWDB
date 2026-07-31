package com.huaweidb.schema.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;

final class HashEmbedding {

    private static final Pattern TOKEN_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}_:.]+");

    private HashEmbedding() {
        throw new UnsupportedOperationException("Utility class");
    }

    static double[] embed(String value, int dimensions) {
        double[] vector = new double[dimensions];
        String normalized =
                Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        Arrays.stream(TOKEN_SEPARATOR.split(normalized))
                .filter(token -> !token.isBlank())
                .forEach(token -> accumulate(vector, token));
        double norm =
                Math.sqrt(Arrays.stream(vector).map(component -> component * component).sum());
        if (norm > 0) {
            for (int index = 0; index < vector.length; index++) {
                vector[index] /= norm;
            }
        }
        return vector;
    }

    static String encode(double[] vector) {
        return Arrays.stream(vector)
                .mapToObj(value -> String.format(Locale.ROOT, "%.8f", value))
                .collect(java.util.stream.Collectors.joining(","));
    }

    static double[] decode(String value, int expectedDimensions) {
        String[] parts = value.split(",", -1);
        if (parts.length != expectedDimensions) {
            return new double[expectedDimensions];
        }
        double[] vector = new double[expectedDimensions];
        try {
            for (int index = 0; index < parts.length; index++) {
                vector[index] = Double.parseDouble(parts[index]);
            }
            return vector;
        } catch (NumberFormatException ignored) {
            return new double[expectedDimensions];
        }
    }

    static double cosine(double[] left, double[] right) {
        double score = 0;
        for (int index = 0; index < Math.min(left.length, right.length); index++) {
            score += left[index] * right[index];
        }
        return Math.max(0, score);
    }

    private static void accumulate(double[] vector, String token) {
        byte[] digest;
        try {
            digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
        for (int offset = 0; offset < digest.length; offset += 4) {
            int hash =
                    ((digest[offset] & 0xff) << 24)
                            | ((digest[offset + 1] & 0xff) << 16)
                            | ((digest[offset + 2] & 0xff) << 8)
                            | (digest[offset + 3] & 0xff);
            int position = Math.floorMod(hash, vector.length);
            vector[position] += (hash & 1) == 0 ? 1.0 : -1.0;
        }
    }
}
