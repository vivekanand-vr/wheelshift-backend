package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.RefreshToken;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.exception.SessionExpiredException;
import com.wheelshiftpro.repository.RefreshTokenRepository;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.RefreshTokenService;
import com.wheelshiftpro.utils.SecretTokens;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class RefreshTokenServiceImpl implements RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final AuditService auditService;

    /** A device that is not used for this long has to sign in again. */
    @Value("${auth.refresh-token.ttl-days:30}")
    private long ttlDays = 30;

    /**
     * A used token is accepted again for this long: on a poor mobile connection the answer with the new token can
     * get lost, and the app has only the old one to retry with.
     */
    @Value("${auth.refresh-token.reuse-grace-seconds:30}")
    private long reuseGraceSeconds = 30;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Issued issue(Employee employee) {
        refreshTokenRepository.deleteUnusable(employee.getId(), LocalDateTime.now(), employee.getTokenVersion());
        return issue(employee, UUID.randomUUID().toString());
    }

    private Issued issue(Employee employee, String familyId) {
        String token = SecretTokens.generate();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = now.plusDays(ttlDays);
        refreshTokenRepository.save(RefreshToken.builder()
                .employee(employee)
                .tokenHash(SecretTokens.hash(token))
                .familyId(familyId)
                .tokenVersion(employee.getTokenVersion())
                .expiresAt(expiresAt)
                .createdAt(now)
                .build());
        return new Issued(employee, token, expiresAt.atZone(ZoneId.systemDefault()).toInstant());
    }

    /** {@code noRollbackFor}: ending the session of a reused token must be saved although the call is refused. */
    @Override
    @Transactional(rollbackFor = Exception.class, noRollbackFor = SessionExpiredException.class)
    public Issued rotate(String token) {
        LocalDateTime now = LocalDateTime.now();
        RefreshToken stored = refreshTokenRepository.findByTokenHash(SecretTokens.hash(token))
                .orElseThrow(() -> new SessionExpiredException("Unknown refresh token"));
        Employee employee = stored.getEmployee();

        if (!stored.getExpiresAt().isAfter(now) || employee.getStatus() != EmployeeStatus.ACTIVE
                || stored.getTokenVersion() != employee.getTokenVersion()) {
            throw new SessionExpiredException("Refresh token expired or revoked");
        }
        if (stored.getUsedAt() != null && stored.getUsedAt().plusSeconds(reuseGraceSeconds).isBefore(now)) {
            refreshTokenRepository.deleteByFamilyId(stored.getFamilyId());
            auditService.log(AuditCategory.EMPLOYEE, employee.getId(), "REFRESH_TOKEN_REUSED", AuditLevel.HIGH,
                    employee, "A used refresh token was presented again; that device was signed out");
            log.warn("Refresh token of employee {} reused; its session was ended", employee.getId());
            throw new SessionExpiredException("Refresh token was already used");
        }
        if (stored.getUsedAt() == null) {
            stored.setUsedAt(now);
            refreshTokenRepository.save(stored);
        }
        return issue(employee, stored.getFamilyId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void revoke(String token) {
        refreshTokenRepository.findByTokenHash(SecretTokens.hash(token))
                .ifPresent(stored -> refreshTokenRepository.deleteByFamilyId(stored.getFamilyId()));
    }
}
