package com.wheelshiftpro.service.impl.notifications;

import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.dto.request.notifications.CreateNotificationEventRequest;
import com.wheelshiftpro.dto.request.notifications.CreateNotificationJobRequest;
import com.wheelshiftpro.dto.response.notifications.NotificationEventResponse;
import com.wheelshiftpro.dto.response.notifications.NotificationJobResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.notifications.NotificationEvent;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.entity.notifications.NotificationPreference;
import com.wheelshiftpro.entity.notifications.NotificationTemplate;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationSeverity;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.messaging.NotificationKafkaProducer;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.notifications.NotificationEventRepository;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import com.wheelshiftpro.repository.notifications.NotificationPreferenceRepository;
import com.wheelshiftpro.repository.notifications.NotificationTemplateRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.notifications.NotificationTemplateService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("NotificationServiceImpl Tests")
class NotificationServiceImplTest {

    @Mock private NotificationEventRepository eventRepository;
    @Mock private NotificationJobRepository jobRepository;
    @Mock private NotificationPreferenceRepository preferenceRepository;
    @Mock private NotificationTemplateRepository templateRepository;
    @Mock private NotificationTemplateService templateService;
    @Mock private NotificationKafkaProducer kafkaProducer;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private AuditService auditService;
    @Mock private com.wheelshiftpro.repository.notifications.PushDeviceRepository pushDeviceRepository;

    @InjectMocks private NotificationServiceImpl notificationService;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void setUpAuthenticatedEmployee(Long employeeId) {
        Employee e = new Employee();
        e.setId(employeeId);
        EmployeeUserDetails principal = mock(EmployeeUserDetails.class);
        when(principal.getId()).thenReturn(employeeId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, Collections.emptyList()));
        // lenient — only reached when audit is actually called
        lenient().when(employeeRepository.getReferenceById(employeeId)).thenReturn(e);
    }

    private void setUpAuthenticatedAdmin(Long employeeId) {
        EmployeeUserDetails principal = mock(EmployeeUserDetails.class);
        when(principal.getId()).thenReturn(employeeId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("notifications:admin"))));
        Employee e = new Employee();
        e.setId(employeeId);
        lenient().when(employeeRepository.getReferenceById(employeeId)).thenReturn(e);
    }

    private NotificationEvent buildEvent(Long id) {
        return NotificationEvent.builder()
                .id(id)
                .eventType(NotificationEventType.INQUIRY_ASSIGNED)
                .entityType("Inquiry")
                .entityId(200L)
                .payload(Map.of("recipientId", "5", "recipientType", "EMPLOYEE"))
                .severity(NotificationSeverity.INFO)
                .occurredAt(LocalDateTime.now())
                .createdAt(LocalDateTime.now())
                .build();
    }

    private NotificationJob buildJob(Long id, Long recipientId) {
        NotificationEvent event = buildEvent(10L);
        return NotificationJob.builder()
                .id(id)
                .event(event)
                .recipientType(RecipientType.EMPLOYEE)
                .recipientId(recipientId)
                .channel(NotificationChannel.IN_APP)
                .status(NotificationStatus.PENDING)
                .dedupKey("10-EMPLOYEE-" + recipientId + "-IN_APP")
                .retries(0)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("createNotificationEvent")
    class CreateNotificationEvent {

        @Test
        @DisplayName("should persist event, generate job from payload, publish to Kafka")
        void happyPath_withRecipientInPayload() {
            CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                    .eventType(NotificationEventType.INQUIRY_ASSIGNED)
                    .entityType("Inquiry")
                    .entityId(100L)
                    .payload(Map.of("recipientId", "42", "recipientType", "EMPLOYEE"))
                    .severity(NotificationSeverity.INFO)
                    .occurredAt(LocalDateTime.now())
                    .build();

            NotificationEvent savedEvent = buildEvent(1L);
            when(eventRepository.save(any(NotificationEvent.class))).thenReturn(savedEvent);
            // Mock preference check - return empty to use defaults (no opt-out, no threshold)
            lenient().when(preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                    any(), any(), any(), any())).thenReturn(Optional.empty());
            // Mock dedup check - return false to allow job creation
            when(jobRepository.existsByDedupKey(any())).thenReturn(false);
            when(jobRepository.save(any(NotificationJob.class))).thenReturn(buildJob(10L, 42L));

            NotificationEventResponse result = notificationService.createNotificationEvent(request);

            assertThat(result).isNotNull();
            verify(eventRepository).save(any(NotificationEvent.class));
            verify(kafkaProducer).publishJob(any(NotificationJob.class));
            verify(auditService).log(eq(AuditCategory.SYSTEM), eq(1L),
                    eq("CREATE_NOTIFICATION_EVENT"), eq(AuditLevel.REGULAR), any(), any());
        }

        @Test
        @DisplayName("a DIGEST-preference job is created SCHEDULED and never published here (issue 019)")
        void digestJob_notPublished() {
            CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                    .eventType(NotificationEventType.DATA_SCOPE_CHANGED)
                    .entityType("EmployeeDataScope").entityId(1L)
                    .payload(Map.of("recipientId", "42", "recipientType", "EMPLOYEE"))
                    .severity(NotificationSeverity.INFO).occurredAt(LocalDateTime.now()).build();
            when(eventRepository.save(any(NotificationEvent.class))).thenReturn(buildEvent(1L));
            NotificationPreference digest = NotificationPreference.builder()
                    .enabled(true).frequency(com.wheelshiftpro.enums.notifications.NotificationFrequency.DIGEST)
                    .build();
            lenient().when(preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                    any(), any(), any(), any())).thenReturn(Optional.empty());
            lenient().when(preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                    any(), any(), any(), eq(com.wheelshiftpro.enums.notifications.NotificationChannel.IN_APP)))
                    .thenReturn(Optional.of(digest));
            when(jobRepository.existsByDedupKey(any())).thenReturn(false);
            ArgumentCaptor<NotificationJob> saved = ArgumentCaptor.forClass(NotificationJob.class);

            notificationService.createNotificationEvent(request);

            verify(jobRepository).save(saved.capture());
            assertThat(saved.getValue().getStatus()).isEqualTo(NotificationStatus.SCHEDULED);
            assertThat(saved.getValue().getScheduledFor()).isNotNull();
            verify(kafkaProducer, never()).publishJob(any());
        }

        @Test
        @DisplayName("an EMAIL job is created only when the recipient enabled EMAIL (issue 025)")
        void emailOptIn() {
            CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                    .eventType(NotificationEventType.INQUIRY_ASSIGNED).entityType("Inquiry").entityId(1L)
                    .payload(Map.of("recipientId", "42", "recipientType", "EMPLOYEE"))
                    .severity(NotificationSeverity.INFO).occurredAt(LocalDateTime.now()).build();
            when(eventRepository.save(any(NotificationEvent.class))).thenReturn(buildEvent(1L));
            when(jobRepository.existsByDedupKey(any())).thenReturn(false);
            NotificationPreference emailOn = NotificationPreference.builder().enabled(true).build();
            lenient().when(preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                    any(), any(), any(), any())).thenReturn(Optional.empty());
            lenient().when(preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(any(), any(),
                    eq(NotificationEventType.ALL), eq(com.wheelshiftpro.enums.notifications.NotificationChannel.EMAIL)))
                    .thenReturn(Optional.of(emailOn));
            ArgumentCaptor<NotificationJob> saved = ArgumentCaptor.forClass(NotificationJob.class);

            notificationService.createNotificationEvent(request);

            verify(jobRepository, times(2)).save(saved.capture());
            assertThat(saved.getAllValues()).extracting(NotificationJob::getChannel).containsExactly(
                    com.wheelshiftpro.enums.notifications.NotificationChannel.IN_APP,
                    com.wheelshiftpro.enums.notifications.NotificationChannel.EMAIL);
            verify(kafkaProducer, times(2)).publishJob(any(NotificationJob.class));
        }

        @Test
        @DisplayName("an employee with a registered phone also gets a PUSH job; an explicit opt-out wins")
        void pushWithDevice() {
            var push = com.wheelshiftpro.enums.notifications.NotificationChannel.PUSH;
            CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                    .eventType(NotificationEventType.INQUIRY_ASSIGNED).entityType("Inquiry").entityId(1L)
                    .payload(Map.of("recipientId", "42", "recipientType", "EMPLOYEE"))
                    .severity(NotificationSeverity.INFO).occurredAt(LocalDateTime.now()).build();
            when(eventRepository.save(any(NotificationEvent.class))).thenReturn(buildEvent(1L));
            when(jobRepository.existsByDedupKey(any())).thenReturn(false);
            when(pushDeviceRepository.findReachable(any()))
                    .thenReturn(List.of(new com.wheelshiftpro.entity.notifications.PushDevice()));
            lenient().when(preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                    any(), any(), any(), any())).thenReturn(Optional.empty());
            ArgumentCaptor<NotificationJob> saved = ArgumentCaptor.forClass(NotificationJob.class);

            notificationService.createNotificationEvent(request);

            verify(jobRepository, times(2)).save(saved.capture());
            assertThat(saved.getAllValues()).extracting(NotificationJob::getChannel)
                    .containsExactly(com.wheelshiftpro.enums.notifications.NotificationChannel.IN_APP, push);

            lenient().when(preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                    any(), any(), eq(NotificationEventType.ALL), eq(push)))
                    .thenReturn(Optional.of(NotificationPreference.builder().enabled(false).build()));
            notificationService.createNotificationEvent(request);
            verify(jobRepository, times(3)).save(any(NotificationJob.class)); // one more: IN_APP only
        }

        @Test
        @DisplayName("inside a transaction the job is published only after commit (issue 019)")
        void publishedAfterCommit() {
            CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                    .eventType(NotificationEventType.INQUIRY_ASSIGNED)
                    .entityType("Inquiry").entityId(100L)
                    .payload(Map.of("recipientId", "42", "recipientType", "EMPLOYEE"))
                    .severity(NotificationSeverity.INFO).occurredAt(LocalDateTime.now()).build();
            when(eventRepository.save(any(NotificationEvent.class))).thenReturn(buildEvent(1L));
            lenient().when(preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                    any(), any(), any(), any())).thenReturn(Optional.empty());
            when(jobRepository.existsByDedupKey(any())).thenReturn(false);

            org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
            try {
                notificationService.createNotificationEvent(request);
                verify(kafkaProducer, never()).publishJob(any());

                org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations()
                        .forEach(org.springframework.transaction.support.TransactionSynchronization::afterCommit);
                verify(kafkaProducer).publishJob(any(NotificationJob.class));
            } finally {
                org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
            }
        }

        @Test
        @DisplayName("should persist event without generating a job when no recipient in payload")
        void happyPath_noRecipientInPayload() {
            CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                    .eventType(NotificationEventType.RESERVATION_CREATED)
                    .entityType("Reservation")
                    .entityId(50L)
                    .payload(Map.of("someKey", "someValue"))
                    .severity(NotificationSeverity.INFO)
                    .occurredAt(LocalDateTime.now())
                    .build();

            // saved event must also have empty payload so generateNotificationJobs finds no recipientId
            NotificationEvent savedEvent = NotificationEvent.builder()
                    .id(2L)
                    .eventType(NotificationEventType.RESERVATION_CREATED)
                    .entityType("Reservation").entityId(50L)
                    .payload(Map.of("someKey", "someValue"))
                    .severity(NotificationSeverity.INFO)
                    .occurredAt(LocalDateTime.now()).createdAt(LocalDateTime.now())
                    .build();
            when(eventRepository.save(any(NotificationEvent.class))).thenReturn(savedEvent);

            NotificationEventResponse result = notificationService.createNotificationEvent(request);

            assertThat(result).isNotNull();
            verify(kafkaProducer, never()).publishJob(any());
            verify(auditService).log(eq(AuditCategory.SYSTEM), eq(2L),
                    eq("CREATE_NOTIFICATION_EVENT"), eq(AuditLevel.REGULAR), any(), any());
        }

        @Test
        @DisplayName("should skip job creation when dedup key already exists")
        void dedupKeyExists_noSecondJob() {
            CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                    .eventType(NotificationEventType.INQUIRY_ASSIGNED)
                    .entityType("Inquiry")
                    .entityId(1L)
                    .payload(Map.of("recipientId", "5", "recipientType", "EMPLOYEE"))
                    .severity(NotificationSeverity.INFO)
                    .occurredAt(LocalDateTime.now())
                    .build();

            NotificationEvent savedEvent = buildEvent(3L);
            when(eventRepository.save(any())).thenReturn(savedEvent);
            // Mock preference check - return empty to use defaults
            lenient().when(preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                    any(), any(), any(), any())).thenReturn(Optional.empty());
            // Mock dedup check - return true to indicate the job already exists
            when(jobRepository.existsByDedupKey(any())).thenReturn(true);

            notificationService.createNotificationEvent(request);

            verify(jobRepository, never()).save(any());
            verify(kafkaProducer, never()).publishJob(any());
        }

        @Test
        @DisplayName("audit level must be REGULAR for event creation")
        void auditLevelRegular() {
            CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                    .eventType(NotificationEventType.INQUIRY_ASSIGNED)
                    .entityType("Inquiry").entityId(1L).payload(Map.of())
                    .severity(NotificationSeverity.INFO).occurredAt(LocalDateTime.now()).build();

            when(eventRepository.save(any())).thenReturn(buildEvent(1L));

            notificationService.createNotificationEvent(request);

            verify(auditService).log(any(), any(), any(), eq(AuditLevel.REGULAR), any(), any());
        }

        @Test
        @DisplayName("audit performedBy is populated when authenticated")
        void auditFieldWhenAuthenticated() {
            setUpAuthenticatedEmployee(77L);

            CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                    .eventType(NotificationEventType.INQUIRY_ASSIGNED)
                    .entityType("Inquiry").entityId(1L).payload(Map.of())
                    .severity(NotificationSeverity.INFO).occurredAt(LocalDateTime.now()).build();

            when(eventRepository.save(any())).thenReturn(buildEvent(1L));

            notificationService.createNotificationEvent(request);

            ArgumentCaptor<Employee> empCaptor = ArgumentCaptor.forClass(Employee.class);
            verify(auditService).log(any(), any(), any(), any(), empCaptor.capture(), any());
            assertThat(empCaptor.getValue()).isNotNull();
            assertThat(empCaptor.getValue().getId()).isEqualTo(77L);
        }

        @Test
        @DisplayName("audit performedBy is null when unauthenticated")
        void auditFieldNullWhenUnauthenticated() {
            CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                    .eventType(NotificationEventType.INQUIRY_ASSIGNED)
                    .entityType("Inquiry").entityId(1L).payload(Map.of())
                    .severity(NotificationSeverity.INFO).occurredAt(LocalDateTime.now()).build();

            when(eventRepository.save(any())).thenReturn(buildEvent(1L));

            notificationService.createNotificationEvent(request);

            ArgumentCaptor<Employee> empCaptor = ArgumentCaptor.forClass(Employee.class);
            verify(auditService).log(any(), any(), any(), any(), empCaptor.capture(), any());
            assertThat(empCaptor.getValue()).isNull();
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("createNotificationJob")
    class CreateNotificationJob {

        @Test
        @DisplayName("should create and persist a new notification job")
        void happyPath() {
            CreateNotificationJobRequest request = CreateNotificationJobRequest.builder()
                    .eventId(10L)
                    .recipientType(RecipientType.EMPLOYEE)
                    .recipientId(5L)
                    .channel(NotificationChannel.IN_APP)
                    .build();

            NotificationEvent event = buildEvent(10L);
            when(eventRepository.findById(10L)).thenReturn(Optional.of(event));
            when(jobRepository.findByDedupKey(any())).thenReturn(Optional.empty());

            NotificationJob saved = buildJob(20L, 5L);
            when(jobRepository.save(any(NotificationJob.class))).thenReturn(saved);

            NotificationJobResponse result = notificationService.createNotificationJob(request);

            assertThat(result).isNotNull();
            verify(jobRepository).save(any(NotificationJob.class));
            verify(auditService).log(eq(AuditCategory.SYSTEM), eq(20L),
                    eq("CREATE_NOTIFICATION_JOB"), eq(AuditLevel.REGULAR), any(), any());
            // issue 025: an admin-created job is delivered too (it used to be stored and never sent)
            verify(kafkaProducer).publishJob(saved);
        }

        @Test
        @DisplayName("should return existing job without saving when dedup key exists")
        void dedupKeyExists_returnsExisting() {
            CreateNotificationJobRequest request = CreateNotificationJobRequest.builder()
                    .eventId(10L).recipientType(RecipientType.EMPLOYEE).recipientId(5L)
                    .channel(NotificationChannel.IN_APP).build();

            NotificationEvent event = buildEvent(10L);
            when(eventRepository.findById(10L)).thenReturn(Optional.of(event));

            NotificationJob existing = buildJob(99L, 5L);
            when(jobRepository.findByDedupKey(any())).thenReturn(Optional.of(existing));

            NotificationJobResponse result = notificationService.createNotificationJob(request);

            assertThat(result).isNotNull();
            verify(jobRepository, never()).save(any());
            verifyNoInteractions(auditService);
        }

        @Test
        @DisplayName("should throw ResourceNotFoundException when event not found")
        void eventNotFound_throws() {
            CreateNotificationJobRequest request = CreateNotificationJobRequest.builder()
                    .eventId(999L).recipientType(RecipientType.EMPLOYEE).recipientId(5L)
                    .channel(NotificationChannel.IN_APP).build();

            when(eventRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> notificationService.createNotificationJob(request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("NotificationEvent");

            verify(jobRepository, never()).save(any());
            verifyNoInteractions(auditService);
        }

        @Test
        @DisplayName("audit level must be REGULAR for job creation")
        void auditLevelRegular() {
            CreateNotificationJobRequest request = CreateNotificationJobRequest.builder()
                    .eventId(10L).recipientType(RecipientType.EMPLOYEE).recipientId(5L)
                    .channel(NotificationChannel.IN_APP).build();

            when(eventRepository.findById(10L)).thenReturn(Optional.of(buildEvent(10L)));
            when(jobRepository.findByDedupKey(any())).thenReturn(Optional.empty());
            when(jobRepository.save(any())).thenReturn(buildJob(1L, 5L));

            notificationService.createNotificationJob(request);

            verify(auditService).log(any(), any(), any(), eq(AuditLevel.REGULAR), any(), any());
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("markNotificationAsRead")
    class MarkNotificationAsRead {

        @Test
        @DisplayName("sets readAt only; delivery state (status, sentAt) is left alone")
        void happyPath() {
            NotificationJob job = buildJob(5L, 42L);
            LocalDateTime delivered = LocalDateTime.now().minusMinutes(5);
            job.setStatus(NotificationStatus.SENT);
            job.setSentAt(delivered);
            job.setReadAt(null);

            when(jobRepository.findById(5L)).thenReturn(Optional.of(job));
            when(jobRepository.save(job)).thenReturn(job);

            setUpAuthenticatedEmployee(42L);

            NotificationJobResponse result = notificationService.markNotificationAsRead(5L);

            assertThat(result.getRead()).isTrue();
            assertThat(job.getReadAt()).isNotNull();
            assertThat(job.getStatus()).isEqualTo(NotificationStatus.SENT);
            assertThat(job.getSentAt()).isEqualTo(delivered);
            verify(jobRepository).save(job);
            verify(auditService).log(eq(AuditCategory.SYSTEM), eq(5L), eq("MARK_AS_READ"),
                    eq(AuditLevel.REGULAR), any(), any());
        }

        @Test
        @DisplayName("opening a push notification also marks the same item in the inbox as read")
        void pushMarksInboxItem() {
            NotificationJob push = buildJob(6L, 42L);
            push.setChannel(com.wheelshiftpro.enums.notifications.NotificationChannel.PUSH);
            NotificationJob inbox = buildJob(5L, 42L);
            inbox.setReadAt(null);
            when(jobRepository.findById(6L)).thenReturn(Optional.of(push));
            when(jobRepository.save(any(NotificationJob.class))).thenAnswer(i -> i.getArgument(0));
            when(jobRepository.findByDedupKey(any())).thenReturn(Optional.of(inbox));
            setUpAuthenticatedEmployee(42L);

            notificationService.markNotificationAsRead(6L);

            assertThat(push.getReadAt()).isNotNull();
            assertThat(inbox.getReadAt()).isNotNull();
        }

        @Test
        @DisplayName("a delivered but unopened notification counts as unread (readAt IS NULL, not sentAt)")
        void deliveredIsStillUnread() throws Exception {
            String jpql = com.wheelshiftpro.repository.notifications.NotificationJobRepository.class
                    .getMethod("countUnreadNotifications", RecipientType.class, Long.class, NotificationChannel.class)
                    .getAnnotation(org.springframework.data.jpa.repository.Query.class).value();

            assertThat(jpql).contains("j.readAt IS NULL").doesNotContain("sentAt");
        }

        @Test
        @DisplayName("should not re-save or re-audit when notification already read")
        void alreadyRead_noSave() {
            NotificationJob job = buildJob(5L, 42L);
            job.setReadAt(LocalDateTime.now().minusHours(1));

            when(jobRepository.findById(5L)).thenReturn(Optional.of(job));

            setUpAuthenticatedEmployee(42L);

            notificationService.markNotificationAsRead(5L);

            verify(jobRepository, never()).save(any());
            verifyNoInteractions(auditService);
        }

        @Test
        @DisplayName("should throw ResourceNotFoundException when notification not found")
        void notFound_throws() {
            when(jobRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> notificationService.markNotificationAsRead(999L))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("NotificationJob");
        }

        @Test
        @DisplayName("should throw ForbiddenException (403, BL 17.3) when caller is not the recipient")
        void ownershipViolation_throws() {
            NotificationJob job = buildJob(5L, 99L); // owned by employeeId=99
            when(jobRepository.findById(5L)).thenReturn(Optional.of(job));

            setUpAuthenticatedEmployee(42L); // authenticated as employeeId=42, not the owner

            assertThatThrownBy(() -> notificationService.markNotificationAsRead(5L))
                    .isInstanceOf(ForbiddenException.class)
                    .extracting(ex -> ((ForbiddenException) ex).getErrorCode())
                    .isEqualTo("NOT_NOTIFICATION_RECIPIENT");

            verify(jobRepository, never()).save(any());
            verifyNoInteractions(auditService);
        }

        @Test
        @DisplayName("ADMIN should be able to mark any notification as read (BL 17.3 admin override)")
        void adminCanMarkAnyNotification() {
            NotificationJob job = buildJob(5L, 99L); // owned by employeeId=99
            job.setSentAt(null);

            when(jobRepository.findById(5L)).thenReturn(Optional.of(job));
            when(jobRepository.save(job)).thenReturn(job);

            setUpAuthenticatedAdmin(1L); // admin employee

            notificationService.markNotificationAsRead(5L);

            verify(jobRepository).save(job);
        }

        @Test
        @DisplayName("audit level must be REGULAR for mark-as-read")
        void auditLevelRegular() {
            NotificationJob job = buildJob(5L, 42L);
            job.setSentAt(null);

            when(jobRepository.findById(5L)).thenReturn(Optional.of(job));
            when(jobRepository.save(job)).thenReturn(job);

            setUpAuthenticatedEmployee(42L);

            notificationService.markNotificationAsRead(5L);

            verify(auditService).log(any(), any(), any(), eq(AuditLevel.REGULAR), any(), any());
        }

        @Test
        @DisplayName("unauthenticated call should not throw ownership error (server-side calls)")
        void unauthenticatedSkipsOwnershipCheck() {
            NotificationJob job = buildJob(5L, 99L);
            job.setSentAt(null);

            when(jobRepository.findById(5L)).thenReturn(Optional.of(job));
            when(jobRepository.save(job)).thenReturn(job);

            // No security context set — simulates internal/scheduler calls

            notificationService.markNotificationAsRead(5L);

            verify(jobRepository).save(job);
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("markAllNotificationsAsRead")
    class MarkAllNotificationsAsRead {

        @Test
        @DisplayName("marks every unread job read in one update (whatever its delivery status) and audits REGULAR")
        void happyPath() {
            when(jobRepository.markAllRead(eq(RecipientType.EMPLOYEE), eq(10L), eq(NotificationChannel.IN_APP),
                    any(LocalDateTime.class))).thenReturn(3);

            notificationService.markAllNotificationsAsRead(RecipientType.EMPLOYEE, 10L, NotificationChannel.IN_APP);

            verify(jobRepository).markAllRead(eq(RecipientType.EMPLOYEE), eq(10L), eq(NotificationChannel.IN_APP),
                    any(LocalDateTime.class));
            verify(jobRepository, never()).saveAll(any());
            verify(auditService).log(eq(AuditCategory.SYSTEM), eq(10L), eq("MARK_ALL_AS_READ"),
                    eq(AuditLevel.REGULAR), any(), org.mockito.ArgumentMatchers.contains("All 3"));
        }

        @Test
        @DisplayName("should complete without error when no unread notifications exist")
        void noUnreadNotifications() {
            when(jobRepository.markAllRead(any(), any(), any(), any())).thenReturn(0);

            notificationService.markAllNotificationsAsRead(RecipientType.EMPLOYEE, 99L, NotificationChannel.IN_APP);

            verify(auditService).log(any(), any(), any(), any(), any(), any());
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("getNotificationById")
    class GetNotificationById {

        @Test
        @DisplayName("should return notification with rendered template details")
        void happyPath() {
            NotificationJob job = buildJob(5L, 10L);
            when(jobRepository.findById(5L)).thenReturn(Optional.of(job));
            when(templateRepository.findLatestByNameAndChannelAndLocale(any(), any(), any()))
                    .thenReturn(Optional.empty());

            NotificationJobResponse result = notificationService.getNotificationById(5L);

            assertThat(result).isNotNull();
            assertThat(result.getId()).isEqualTo(5L);
        }

        @Test
        @DisplayName("should throw ResourceNotFoundException when notification not found")
        void notFound_throws() {
            when(jobRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> notificationService.getNotificationById(999L))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("NotificationJob");
        }

        @Test
        @DisplayName("should use template title and rendered message when template exists")
        void rendersTemplateWhenAvailable() {
            NotificationJob job = buildJob(5L, 10L);
            when(jobRepository.findById(5L)).thenReturn(Optional.of(job));

            NotificationTemplate template = NotificationTemplate.builder()
                    .id(1L).subject("Inquiry Assigned").content("Hello {{name}}")
                    .channel(NotificationChannel.IN_APP).build();
            when(templateRepository.findLatestByNameAndChannelAndLocale(any(), any(), any()))
                    .thenReturn(Optional.of(template));
            when(templateService.renderTemplate(eq("Hello {{name}}"), any())).thenReturn("Hello John");

            NotificationJobResponse result = notificationService.getNotificationById(5L);

            assertThat(result.getTitle()).isEqualTo("Inquiry Assigned");
            assertThat(result.getMessage()).isEqualTo("Hello John");
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("getUnreadCount")
    class GetUnreadCount {

        @Test
        @DisplayName("should return count from repository")
        void happyPath() {
            when(jobRepository.countUnreadNotifications(RecipientType.EMPLOYEE, 10L, NotificationChannel.IN_APP))
                    .thenReturn(7L);

            Long count = notificationService.getUnreadCount(RecipientType.EMPLOYEE, 10L, NotificationChannel.IN_APP);

            assertThat(count).isEqualTo(7L);
        }

        @Test
        @DisplayName("should return 0 when repository returns null")
        void nullFromRepository_returnsZero() {
            when(jobRepository.countUnreadNotifications(any(), any(), any())).thenReturn(null);

            Long count = notificationService.getUnreadCount(RecipientType.EMPLOYEE, 10L, NotificationChannel.IN_APP);

            assertThat(count).isZero();
        }
    }

    @Nested
    @DisplayName("getNotificationStats (issue 039)")
    class Stats {

        @Test
        @DisplayName("total counts every job; failed and cancelled are real counts")
        void realCounts() {
            when(jobRepository.countByRecipientTypeAndRecipientId(RecipientType.EMPLOYEE, 42L)).thenReturn(10L);
            lenient().when(jobRepository.countByRecipientTypeAndRecipientIdAndStatus(any(), any(), any())).thenReturn(0L);
            when(jobRepository.countByRecipientTypeAndRecipientIdAndStatus(RecipientType.EMPLOYEE, 42L, NotificationStatus.FAILED))
                    .thenReturn(2L);
            when(jobRepository.countByRecipientTypeAndRecipientIdAndStatus(RecipientType.EMPLOYEE, 42L, NotificationStatus.CANCELLED))
                    .thenReturn(1L);

            var stats = notificationService.getNotificationStats(RecipientType.EMPLOYEE, 42L);

            assertThat(stats.getTotalNotifications()).isEqualTo(10L);
            assertThat(stats.getFailedNotifications()).isEqualTo(2L);
            assertThat(stats.getCancelledNotifications()).isEqualTo(1L);
        }
    }
}
