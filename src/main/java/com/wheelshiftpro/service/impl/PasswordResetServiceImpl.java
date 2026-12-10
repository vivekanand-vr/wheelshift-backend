package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.PasswordResetToken;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.PasswordResetTokenRepository;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.LoginAttemptService;
import com.wheelshiftpro.service.PasswordResetService;
import com.wheelshiftpro.service.mail.MailService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.Executor;

@Service
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class PasswordResetServiceImpl implements PasswordResetService {

    static final String INVALID_TOKEN = "INVALID_RESET_TOKEN";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final PasswordResetTokenRepository tokenRepository;
    private final EmployeeRepository employeeRepository;
    private final PasswordEncoder passwordEncoder;
    private final MailService mailService;
    private final LoginAttemptService loginAttemptService;
    private final AuditService auditService;
    private final Executor mailExecutor;
    private final String resetUrl;
    private final String invitationUrl;
    private final long resetTtlMinutes;
    private final long invitationTtlHours;

    public PasswordResetServiceImpl(PasswordResetTokenRepository tokenRepository,
                                    EmployeeRepository employeeRepository,
                                    PasswordEncoder passwordEncoder,
                                    MailService mailService,
                                    LoginAttemptService loginAttemptService,
                                    AuditService auditService,
                                    @Qualifier("notificationExecutor") Executor mailExecutor,
                                    @Value("${auth.password-reset.url:http://localhost:3000/reset-password}") String resetUrl,
                                    @Value("${auth.invitation.url:http://localhost:3000/set-password}") String invitationUrl,
                                    @Value("${auth.password-reset.ttl-minutes:30}") long resetTtlMinutes,
                                    @Value("${auth.invitation.ttl-hours:72}") long invitationTtlHours) {
        this.tokenRepository = tokenRepository;
        this.employeeRepository = employeeRepository;
        this.passwordEncoder = passwordEncoder;
        this.mailService = mailService;
        this.loginAttemptService = loginAttemptService;
        this.auditService = auditService;
        this.mailExecutor = mailExecutor;
        this.resetUrl = resetUrl;
        this.invitationUrl = invitationUrl;
        this.resetTtlMinutes = resetTtlMinutes;
        this.invitationTtlHours = invitationTtlHours;
    }

    @Override
    public void requestReset(String email, String clientIp) {
        String key = "forgot:" + email.trim().toLowerCase();
        // Throttled per IP (shared with login) and per email; every request counts against the email
        loginAttemptService.checkAllowed(key, clientIp);
        loginAttemptService.recordFailure(key, clientIp);

        employeeRepository.findByEmail(email.trim())
                .filter(employee -> employee.getStatus() == EmployeeStatus.ACTIVE)
                .ifPresentOrElse(employee -> {
                    String token = issue(employee, PasswordResetToken.Purpose.RESET,
                            LocalDateTime.now().plusMinutes(resetTtlMinutes));
                    auditService.log(AuditCategory.EMPLOYEE, employee.getId(), "PASSWORD_RESET_REQUESTED",
                            AuditLevel.HIGH, null, "Reset link emailed");
                    sendAfterCommit(employee.getEmail(), "Reset your WheelShift password",
                            "Someone (hopefully you) asked to reset your WheelShift password.\n\n"
                                    + "Open this link within " + resetTtlMinutes + " minutes to choose a new one:\n"
                                    + link(resetUrl, token) + "\n\n"
                                    + "If you did not ask for this, ignore this email; your password stays the same.");
                }, () -> log.info("Password reset requested for an unknown or inactive email"));
        // Same response either way: nothing reveals whether the email exists
    }

    @Override
    public void resetPassword(String token, String newPassword, String clientIp) {
        String key = "reset-token:" + clientIp;
        loginAttemptService.checkAllowed(key, clientIp);

        PasswordResetToken stored = tokenRepository.findByTokenHash(hash(token)).orElse(null);
        if (stored == null || stored.getUsedAt() != null || !stored.getExpiresAt().isAfter(LocalDateTime.now())
                || stored.getEmployee().getStatus() != EmployeeStatus.ACTIVE) {
            loginAttemptService.recordFailure(key, clientIp);
            throw new BusinessException("This link is invalid or has expired; request a new one", INVALID_TOKEN);
        }

        Employee employee = stored.getEmployee();
        employee.setPasswordHash(passwordEncoder.encode(newPassword));
        employee.revokeTokens(); // every existing session ends
        employeeRepository.save(employee);
        tokenRepository.deleteByEmployeeId(employee.getId()); // single use, and older links die too

        boolean invitation = stored.getPurpose() == PasswordResetToken.Purpose.INVITE;
        auditService.log(AuditCategory.EMPLOYEE, employee.getId(),
                invitation ? "INVITATION_ACCEPTED" : "PASSWORD_RESET", AuditLevel.CRITICAL, employee,
                invitation ? "Password set from the invitation link" : "Password reset from an emailed link; sessions revoked");
        log.info("Password {} for employee {}", invitation ? "set (invitation)" : "reset", employee.getId());
    }

    @Override
    public void sendInvitation(Employee employee) {
        String token = issue(employee, PasswordResetToken.Purpose.INVITE,
                LocalDateTime.now().plusHours(invitationTtlHours));
        sendAfterCommit(employee.getEmail(), "Your WheelShift account",
                "Hello " + employee.getName() + ",\n\nAn account was created for you on WheelShift.\n"
                        + "Open this link within " + invitationTtlHours + " hours to set your password:\n"
                        + link(invitationUrl, token) + "\n");
        log.info("Invitation emailed to employee {}", employee.getId());
    }

    /** Replaces the employee's open links with a new one; returns the raw token (stored only as a hash). */
    private String issue(Employee employee, PasswordResetToken.Purpose purpose, LocalDateTime expiresAt) {
        tokenRepository.deleteByEmployeeId(employee.getId());
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokenRepository.save(PasswordResetToken.builder()
                .employee(employee)
                .tokenHash(hash(token))
                .purpose(purpose)
                .expiresAt(expiresAt)
                .createdAt(LocalDateTime.now())
                .build());
        return token;
    }

    /**
     * Sends after commit on the notification executor: the token row exists before the link is usable, and the
     * request takes the same time whether or not the email exists (no timing hint).
     */
    private void sendAfterCommit(String to, String subject, String body) {
        Runnable mail = () -> {
            try {
                mailService.send(to, subject, body);
            } catch (RuntimeException e) {
                log.error("Could not send '{}' email: {}", subject, e.getMessage());
            }
        };
        Runnable send = () -> {
            try {
                mailExecutor.execute(mail);
            } catch (java.util.concurrent.RejectedExecutionException e) {
                mail.run(); // executor full: a reset/invitation email must not be dropped
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    private static String link(String base, String token) {
        return base + (base.contains("?") ? "&" : "?") + "token=" + token;
    }

    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
