package com.wheelshiftpro.utils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;

/**
 * Signs and verifies expiring file URLs with HMAC-SHA256 over {@code fileId:exp}.
 *
 * <p>Expiry is <b>time-bucketed</b>: every URL generated within the same bucket gets the same
 * {@code exp} (end of the bucket + TTL). This keeps URLs stable for browser/CDN caching and
 * guarantees a URL stays valid for at least {@code ttl} after it was generated, so responses
 * held in the Redis cache (max TTL 1 h) never contain an expired link as long as
 * {@code ttl} &gt; the longest cache TTL.
 */
public class FileUrlSigner {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;
    private final long ttlSeconds;
    private final long bucketSeconds;
    private final Clock clock;

    public FileUrlSigner(String secret, Duration ttl, Duration bucket, Clock clock) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("File URL signing secret must not be blank");
        }
        if (ttl.isNegative() || ttl.isZero() || bucket.isNegative() || bucket.isZero()) {
            throw new IllegalArgumentException("File URL ttl and bucket must be positive");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
        this.ttlSeconds = ttl.toSeconds();
        this.bucketSeconds = bucket.toSeconds();
        this.clock = clock;
    }

    /** @return the expiry (epoch seconds) to embed in a URL generated now */
    public long currentExpiry() {
        long now = clock.instant().getEpochSecond();
        long bucketEnd = (now / bucketSeconds + 1) * bucketSeconds;
        return bucketEnd + ttlSeconds;
    }

    /** @return URL-safe Base64 HMAC of {@code fileId:exp} */
    public String sign(String fileId, long exp) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(key);
            byte[] digest = mac.doFinal((fileId + ":" + exp).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to sign file URL", e);
        }
    }

    /**
     * @return true when the signature matches (constant-time compare) and the URL has not expired
     */
    public boolean verify(String fileId, long exp, String signature) {
        if (fileId == null || signature == null) {
            return false;
        }
        if (clock.instant().getEpochSecond() > exp) {
            return false;
        }
        byte[] expected = sign(fileId, exp).getBytes(StandardCharsets.US_ASCII);
        byte[] actual = signature.getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, actual);
    }
}
