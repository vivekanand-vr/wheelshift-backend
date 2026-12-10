package com.wheelshiftpro.messaging;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import com.wheelshiftpro.service.mail.MailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.mail.MailSendException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Issue 025: EMAIL jobs are sent, retried on failure and marked FAILED after the last attempt. */
@DisplayName("EmailNotificationConsumer")
class EmailNotificationConsumerTest {

    private final NotificationJobRepository jobs = mock(NotificationJobRepository.class);
    private final EmployeeRepository employees = mock(EmployeeRepository.class);
    private final MailService mail = mock(MailService.class);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private final EmailNotificationConsumer consumer =
            new EmailNotificationConsumer(jobs, employees, mock(ClientRepository.class), mail, 3);
    private NotificationJob job;

    @BeforeEach
    void setUp() {
        job = NotificationJob.builder().id(5L).recipientType(RecipientType.EMPLOYEE).recipientId(42L)
                .channel(NotificationChannel.EMAIL).status(NotificationStatus.PENDING).retries(0).build();
        when(jobs.findById(5L)).thenReturn(Optional.of(job));
        Employee e = new Employee();
        e.setEmail("e@x.com");
        when(employees.findById(42L)).thenReturn(Optional.of(e));
    }

    private NotificationJobMessage message() {
        return NotificationJobMessage.builder().jobId(5L).eventType(NotificationEventType.SALE_COMPLETED)
                .recipientType(RecipientType.EMPLOYEE).recipientId(42L).channel(NotificationChannel.EMAIL)
                .title("New Sale Recorded").message("Sale #1 ...").build();
    }

    @Test
    @DisplayName("a pending job is mailed and marked SENT")
    void sent() {
        consumer.consumeEmail(message(), ack);

        verify(mail).send("e@x.com", "New Sale Recorded", "Sale #1 ...");
        assertThat(job.getStatus()).isEqualTo(NotificationStatus.SENT);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("a failure is counted and retried; the last attempt marks the job FAILED")
    void retriesThenFailed() {
        doThrow(new MailSendException("smtp down")).when(mail).send(any(), any(), any());

        assertThatThrownBy(() -> consumer.consumeEmail(message(), ack)).isInstanceOf(MailSendException.class);
        assertThatThrownBy(() -> consumer.consumeEmail(message(), ack)).isInstanceOf(MailSendException.class);
        assertThat(job.getRetries()).isEqualTo(2);
        assertThat(job.getLastError()).contains("smtp down");
        verify(ack, never()).acknowledge();

        consumer.consumeEmail(message(), ack); // third attempt
        assertThat(job.getStatus()).isEqualTo(NotificationStatus.FAILED);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("a recipient without an address fails the job at once")
    void noAddress() {
        when(employees.findById(42L)).thenReturn(Optional.empty());

        consumer.consumeEmail(message(), ack);

        assertThat(job.getStatus()).isEqualTo(NotificationStatus.FAILED);
        verify(mail, never()).send(any(), any(), any());
    }

    @Test
    @DisplayName("a job that is no longer PENDING is skipped")
    void notPending() {
        job.setStatus(NotificationStatus.SENT);

        consumer.consumeEmail(message(), ack);

        verify(mail, never()).send(any(), any(), any());
        verify(ack).acknowledge();
    }
}
