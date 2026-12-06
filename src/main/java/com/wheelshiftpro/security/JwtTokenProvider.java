package com.wheelshiftpro.security;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT Token Provider for generating and validating JWT tokens.
 *
 * <p>Tokens carry {@code sub} (employee ID), {@code email} and {@code ver}, the employee's token version
 * at issue time. {@link JwtAuthenticationFilter} rejects a token whose {@code ver} no longer matches the
 * employee's current version, which is how tokens are revoked (see {@code Employee#revokeTokens()}).
 */
@Component
@Slf4j
public class JwtTokenProvider {

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Value("${jwt.expiration:86400000}") // 24 hours default
    private long jwtExpirationMs;

    /** Claim holding the employee's token version. Absent in tokens issued before V28 (read as 0). */
    static final String VERSION_CLAIM = "ver";

    /**
     * Generate JWT token from authentication
     */
    public String generateToken(Authentication authentication) {
        EmployeeUserDetails userPrincipal = (EmployeeUserDetails) authentication.getPrincipal();
        return generateTokenFromEmployeeId(userPrincipal.getId(), userPrincipal.getEmail(),
                userPrincipal.getTokenVersion());
    }

    /**
     * Generate JWT token from employee ID, with token version 0.
     */
    public String generateTokenFromEmployeeId(Long employeeId, String email) {
        return generateTokenFromEmployeeId(employeeId, email, 0);
    }

    /**
     * Generate JWT token from employee ID for the given token version (the employee's current one).
     */
    public String generateTokenFromEmployeeId(Long employeeId, String email, int tokenVersion) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + jwtExpirationMs);

        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));

        return Jwts.builder()
                .subject(Long.toString(employeeId))
                .claim("email", email)
                .claim(VERSION_CLAIM, tokenVersion)
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(key)
                .compact();
    }

    /**
     * Get employee ID from JWT token
     */
    public Long getEmployeeIdFromToken(String token) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        return Long.parseLong(claims.getSubject());
    }

    /**
     * Token version the token was issued for ({@code ver} claim); 0 for tokens issued before versions existed.
     */
    public int getTokenVersionFromToken(String token) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));

        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        Number version = claims.get(VERSION_CLAIM, Number.class);
        return version != null ? version.intValue() : 0;
    }

    /**
     * Get email from JWT token
     */
    public String getEmailFromToken(String token) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        return claims.get("email", String.class);
    }

    /**
     * Validate JWT token
     */
    public boolean validateToken(String authToken) {
        return checkToken(authToken) == TokenStatus.VALID;
    }

    /** Outcome of checking a presented JWT. */
    public enum TokenStatus { VALID, EXPIRED, INVALID }

    /**
     * Check a JWT and say <i>why</i> it was rejected, so the API can answer 401 with
     * {@code TOKEN_EXPIRED} or {@code INVALID_TOKEN} instead of a generic code.
     */
    public TokenStatus checkToken(String authToken) {
        try {
            SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));

            Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(authToken);

            return TokenStatus.VALID;
        } catch (ExpiredJwtException ex) {
            log.warn("Expired JWT token");
            return TokenStatus.EXPIRED;
        } catch (SecurityException ex) {
            log.warn("Invalid JWT signature");
        } catch (MalformedJwtException ex) {
            log.warn("Invalid JWT token");
        } catch (UnsupportedJwtException ex) {
            log.warn("Unsupported JWT token");
        } catch (JwtException ex) {
            // e.g. io.jsonwebtoken.security.SignatureException (token signed with another key / tampered)
            log.warn("Invalid JWT token: {}", ex.getMessage());
        } catch (IllegalArgumentException ex) {
            log.warn("JWT claims string is empty");
        }
        return TokenStatus.INVALID;
    }

    /**
     * Get expiration time from token
     */
    public Date getExpirationFromToken(String token) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        return claims.getExpiration();
    }
}
