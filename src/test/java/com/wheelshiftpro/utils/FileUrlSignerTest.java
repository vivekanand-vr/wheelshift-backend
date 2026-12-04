package com.wheelshiftpro.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileUrlSignerTest {

    private static final String SECRET = "unit-test-secret";
    private static final String FILE_ID = "550e8400-e29b-41d4-a716-446655440000";
    private static final Duration TTL = Duration.ofHours(2);
    private static final Duration BUCKET = Duration.ofHours(1);

    private static FileUrlSigner signerAt(Instant now) {
        return new FileUrlSigner(SECRET, TTL, BUCKET, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("valid signature before expiry verifies")
    void validSignatureVerifies() {
        FileUrlSigner signer = signerAt(Instant.parse("2026-12-04T10:15:00Z"));
        long exp = signer.currentExpiry();

        assertThat(signer.verify(FILE_ID, exp, signer.sign(FILE_ID, exp))).isTrue();
    }

    @Test
    @DisplayName("expiry is end of current bucket + ttl, identical within a bucket")
    void expiryIsBucketed() {
        long early = signerAt(Instant.parse("2026-12-04T10:01:00Z")).currentExpiry();
        long late = signerAt(Instant.parse("2026-12-04T10:59:00Z")).currentExpiry();

        assertThat(early).isEqualTo(late)
                .isEqualTo(Instant.parse("2026-12-04T13:00:00Z").getEpochSecond());
    }

    @Test
    @DisplayName("URL generated at the end of a bucket is still valid for at least ttl")
    void minimumValidityIsTtl() {
        Instant generatedAt = Instant.parse("2026-12-04T10:59:59Z");
        long exp = signerAt(generatedAt).currentExpiry();

        assertThat(exp - generatedAt.getEpochSecond()).isGreaterThanOrEqualTo(TTL.toSeconds());
    }

    @Test
    @DisplayName("expired URL is rejected")
    void expiredRejected() {
        FileUrlSigner issuer = signerAt(Instant.parse("2026-12-04T10:00:00Z"));
        long exp = issuer.currentExpiry();
        String sig = issuer.sign(FILE_ID, exp);

        FileUrlSigner later = signerAt(Instant.ofEpochSecond(exp + 1));
        assertThat(later.verify(FILE_ID, exp, sig)).isFalse();
    }

    @Test
    @DisplayName("tampered file id, expiry or signature is rejected")
    void tamperingRejected() {
        FileUrlSigner signer = signerAt(Instant.parse("2026-12-04T10:00:00Z"));
        long exp = signer.currentExpiry();
        String sig = signer.sign(FILE_ID, exp);

        assertThat(signer.verify("other-file", exp, sig)).isFalse();
        assertThat(signer.verify(FILE_ID, exp + 3600, sig)).isFalse();
        assertThat(signer.verify(FILE_ID, exp, sig.substring(1) + "A")).isFalse();
        assertThat(signer.verify(FILE_ID, exp, null)).isFalse();
    }

    @Test
    @DisplayName("signature from a different secret is rejected")
    void differentSecretRejected() {
        Instant now = Instant.parse("2026-12-04T10:00:00Z");
        FileUrlSigner other = new FileUrlSigner("another-secret", TTL, BUCKET, Clock.fixed(now, ZoneOffset.UTC));
        FileUrlSigner signer = signerAt(now);
        long exp = signer.currentExpiry();

        assertThat(signer.verify(FILE_ID, exp, other.sign(FILE_ID, exp))).isFalse();
    }

    @Test
    @DisplayName("blank secret is refused at construction")
    void blankSecretRefused() {
        assertThatThrownBy(() -> new FileUrlSigner(" ", TTL, BUCKET, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
