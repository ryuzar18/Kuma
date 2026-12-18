package com.ishar.kuma;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

final class SubtitleIdentity {
    private SubtitleIdentity() {}
    static boolean matchesTrack(String expected, String actual) {
        return expected != null && actual != null && (actual.equals(expected) || actual.endsWith(":" + expected));
    }
    static String key(String localVideoUri) {
        if (localVideoUri == null || localVideoUri.isEmpty()) throw new IllegalArgumentException("Video URI required");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(localVideoUri.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte b : digest) result.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
