package com.wheelshiftpro.service;

import com.wheelshiftpro.entity.FileAccessLog;
import com.wheelshiftpro.enums.FileAccessType;
import com.wheelshiftpro.repository.FileAccessLogRepository;
import com.wheelshiftpro.security.CurrentEmployee;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

/**
 * Writes {@code file_access_logs} rows (BL 15.3). Logging never affects the file operation: the row is written
 * after the surrounding transaction commits (an UPLOAD row needs the committed file_metadata row), in its own
 * transaction, and any failure is logged and swallowed.
 *
 * <p>The client IP comes from {@link RequestClientInfo} ({@code getRemoteAddr()}): behind a proxy it is the real
 * client only when {@code server.forward-headers-strategy} trusts that proxy (prod profile), so a spoofed
 * X-Forwarded-For from a direct caller is never recorded.
 */
@Component
@Slf4j
public class FileAccessLogger {

    static final String SIGNED_URL = "signed-url";

    private final FileAccessLogRepository repository;
    private final RequestClientInfo clientInfo;
    private final TransactionTemplate newTransaction;

    public FileAccessLogger(FileAccessLogRepository repository, RequestClientInfo clientInfo,
                            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.clientInfo = clientInfo;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Records an access by the authenticated employee, or by the signed-URL route when {@code signed} is true.
     */
    public void record(String fileId, FileAccessType type, boolean signed) {
        FileAccessLog entry;
        try {
            entry = build(fileId, type, signed);
        } catch (RuntimeException e) {
            log.warn("Could not prepare file access log for {} {}: {}", type, fileId, e.getMessage());
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    write(entry);
                }
            });
        } else {
            write(entry);
        }
    }

    private FileAccessLog build(String fileId, FileAccessType type, boolean signed) {
        String actor = signed ? SIGNED_URL
                : CurrentEmployee.get().map(p -> "employee:" + p.getId()).orElse(null);
        return FileAccessLog.builder()
                .fileId(fileId)
                .accessType(type)
                .accessedBy(actor)
                .ipAddress(clientInfo.ipAddress().orElse(null))
                .userAgent(clientInfo.userAgent().orElse(null))
                .accessedAt(LocalDateTime.now())
                .build();
    }

    private void write(FileAccessLog entry) {
        try {
            newTransaction.executeWithoutResult(status -> repository.save(entry));
        } catch (RuntimeException e) {
            log.warn("Could not write file access log ({} {}): {}", entry.getAccessType(), entry.getFileId(), e.getMessage());
        }
    }
}
