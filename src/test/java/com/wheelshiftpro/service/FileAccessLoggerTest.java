package com.wheelshiftpro.service;

import com.wheelshiftpro.entity.FileAccessLog;
import com.wheelshiftpro.enums.FileAccessType;
import com.wheelshiftpro.repository.FileAccessLogRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Issue 030: one row per upload / view / download / delete, with actor and IP; never breaks the operation. */
@DisplayName("FileAccessLogger")
class FileAccessLoggerTest {

    private final FileAccessLogRepository repository = mock(FileAccessLogRepository.class);
    private final FileAccessLogger logger = new FileAccessLogger(repository,
            new com.wheelshiftpro.security.HttpRequestClientInfo(), mock(PlatformTransactionManager.class));

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    private void request(String ip, String userAgent) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(ip);
        request.addHeader("User-Agent", userAgent);
        request.addHeader("X-Forwarded-For", "6.6.6.6"); // not trusted unless the server is configured for it
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private FileAccessLog saved() {
        ArgumentCaptor<FileAccessLog> captor = ArgumentCaptor.forClass(FileAccessLog.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("an employee's download records the employee, IP and user agent")
    void employeeDownload() {
        EmployeeUserDetails principal = mock(EmployeeUserDetails.class);
        when(principal.getId()).thenReturn(42L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, Collections.emptyList()));
        request("10.0.0.5", "Firefox");

        logger.record("f1", FileAccessType.DOWNLOAD, false);

        FileAccessLog entry = saved();
        assertThat(entry.getFileId()).isEqualTo("f1");
        assertThat(entry.getAccessType()).isEqualTo(FileAccessType.DOWNLOAD);
        assertThat(entry.getAccessedBy()).isEqualTo("employee:42");
        assertThat(entry.getIpAddress()).isEqualTo("10.0.0.5");
        assertThat(entry.getUserAgent()).isEqualTo("Firefox");
        assertThat(entry.getAccessedAt()).isNotNull();
    }

    @Test
    @DisplayName("the public signed route is recorded as signed-url")
    void signedView() {
        request("1.2.3.4", "curl");

        logger.record("f1", FileAccessType.VIEW, true);

        assertThat(saved().getAccessedBy()).isEqualTo("signed-url");
    }

    @Test
    @DisplayName("inside a transaction the row is written only after commit")
    void afterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            logger.record("f1", FileAccessType.UPLOAD, false);
            verify(repository, never()).save(any());

            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            assertThat(saved().getAccessType()).isEqualTo(FileAccessType.UPLOAD);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("a logging failure is swallowed")
    void failureSwallowed() {
        when(repository.save(any())).thenThrow(new IllegalStateException("db down"));

        assertThatCode(() -> logger.record("f1", FileAccessType.VIEW, false)).doesNotThrowAnyException();
    }
}
