package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.dto.request.TaskRequest;
import com.wheelshiftpro.dto.response.TaskResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Task;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.TaskStatus;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.TaskMapper;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.TaskRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.security.Perm;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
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
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("TaskServiceImpl Tests")
class TaskServiceImplTest {

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private TaskMapper taskMapper;

    @Mock
    private AuditService auditService;

    @Mock
    private DataScopeFilter dataScopeFilter;

    @Mock
    private NotificationEventHelper notificationEventHelper;

    @InjectMocks
    private TaskServiceImpl taskService;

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
        when(employeeRepository.getReferenceById(employeeId)).thenReturn(e);
    }

    /** Authenticates employee {@code employeeId} with the given permission codes (lenient: not every test reads them). */
    private void authenticate(Long employeeId, String... permissions) {
        Employee e = new Employee();
        e.setId(employeeId);
        EmployeeUserDetails principal = mock(EmployeeUserDetails.class);
        lenient().when(principal.getId()).thenReturn(employeeId);
        Set<GrantedAuthority> authorities = new HashSet<>();
        for (String permission : permissions) {
            authorities.add(new SimpleGrantedAuthority(permission));
        }
        lenient().doReturn(authorities).when(principal).getAuthorities();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, authorities));
        lenient().when(employeeRepository.getReferenceById(employeeId)).thenReturn(e);
    }

    private static Employee employee(Long id, EmployeeStatus status) {
        Employee e = new Employee();
        e.setId(id);
        e.setName("Employee " + id);
        e.setStatus(status);
        return e;
    }

    @Nested
    @DisplayName("createTask")
    class CreateTask {

        @Test
        @DisplayName("should create task successfully with default status and priority")
        void happyPath() {
            Long assigneeId = 10L;
            LocalDateTime futureDate = LocalDateTime.now().plusDays(7);
            TaskRequest request = TaskRequest.builder()
                    .title("Complete inspection")
                    .assigneeId(assigneeId)
                    .dueDate(futureDate)
                    .build();

            Employee assignee = new Employee();
            assignee.setId(assigneeId);
            assignee.setStatus(EmployeeStatus.ACTIVE);

            Task task = new Task();
            Task saved = new Task();
            saved.setId(100L);
            saved.setTitle("Complete inspection");

            TaskResponse response = TaskResponse.builder()
                    .id(100L)
                    .title("Complete inspection")
                    .build();

            when(employeeRepository.findById(assigneeId)).thenReturn(Optional.of(assignee));
            when(taskMapper.toEntity(request)).thenReturn(task);
            when(taskRepository.save(task)).thenReturn(saved);
            when(taskMapper.toResponse(saved)).thenReturn(response);

            setUpAuthenticatedEmployee(50L);

            TaskResponse result = taskService.createTask(request);

            assertThat(result).isNotNull();
            assertThat(result.getId()).isEqualTo(100L);
            assertThat(task.getAssignee()).isEqualTo(assignee);
            verify(auditService).log(eq(AuditCategory.TASK), eq(100L), eq("CREATE"), 
                    eq(AuditLevel.REGULAR), any(), any());
        }

        @Test
        @DisplayName("should create task without assignee")
        void withoutAssignee() {
            TaskRequest request = TaskRequest.builder()
                    .title("General task")
                    .build();

            Task task = new Task();
            Task saved = new Task();
            saved.setId(100L);

            when(taskMapper.toEntity(request)).thenReturn(task);
            when(taskRepository.save(task)).thenReturn(saved);
            when(taskMapper.toResponse(saved)).thenReturn(new TaskResponse());

            TaskResponse result = taskService.createTask(request);

            assertThat(result).isNotNull();
            assertThat(task.getAssignee()).isNull();
            verify(employeeRepository, never()).findById(any());
            verify(taskRepository).save(task);
        }

        @Test
        @DisplayName("should throw exception when due date is in the past")
        void dueDateInPast() {
            LocalDateTime pastDate = LocalDateTime.now().minusDays(1);
            TaskRequest request = TaskRequest.builder()
                    .title("Task")
                    .dueDate(pastDate)
                    .build();

            assertThatThrownBy(() -> taskService.createTask(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Due date must be in the future");

            verify(taskRepository, never()).save(any());
        }

        @Test
        @DisplayName("should throw exception when assignee not found")
        void assigneeNotFound() {
            TaskRequest request = TaskRequest.builder()
                    .title("Task")
                    .assigneeId(999L)
                    .build();

            when(employeeRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> taskService.createTask(request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Employee")
                    .hasMessageContaining("999");

            verify(taskRepository, never()).save(any());
        }

        @Test
        @DisplayName("should throw exception when assignee is not ACTIVE")
        void assigneeNotActive() {
            Long assigneeId = 10L;
            TaskRequest request = TaskRequest.builder()
                    .title("Task")
                    .assigneeId(assigneeId)
                    .build();

            Employee assignee = new Employee();
            assignee.setId(assigneeId);
            assignee.setStatus(EmployeeStatus.INACTIVE);

            when(employeeRepository.findById(assigneeId)).thenReturn(Optional.of(assignee));

            assertThatThrownBy(() -> taskService.createTask(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("ACTIVE");

            verify(taskRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("updateTask")
    class UpdateTask {

        @Test
        @DisplayName("should update task successfully")
        void happyPath() {
            Long taskId = 1L;
            Long assigneeId = 10L;
            LocalDateTime futureDate = LocalDateTime.now().plusDays(5);
            TaskRequest request = TaskRequest.builder()
                    .title("Updated task")
                    .assigneeId(assigneeId)
                    .dueDate(futureDate)
                    .build();

            Task task = new Task();
            task.setId(taskId);

            Employee assignee = new Employee();
            assignee.setId(assigneeId);
            assignee.setStatus(EmployeeStatus.ACTIVE);

            TaskResponse response = TaskResponse.builder()
                    .id(taskId)
                    .title("Updated task")
                    .build();

            when(taskRepository.findById(taskId)).thenReturn(Optional.of(task));
            when(employeeRepository.findById(assigneeId)).thenReturn(Optional.of(assignee));
            when(taskRepository.save(task)).thenReturn(task);
            when(taskMapper.toResponse(task)).thenReturn(response);

            setUpAuthenticatedEmployee(50L);

            TaskResponse result = taskService.updateTask(taskId, request);

            assertThat(result).isNotNull();
            assertThat(result.getTitle()).isEqualTo("Updated task");
            verify(taskMapper).updateEntityFromRequest(request, task);
            assertThat(task.getAssignee()).isEqualTo(assignee);
            verify(auditService).log(eq(AuditCategory.TASK), eq(taskId), eq("UPDATE"), 
                    eq(AuditLevel.REGULAR), any(), any());
        }

        @Test
        @DisplayName("omitting assigneeId keeps the assignee")
        void omittedAssignee_kept() {
            Long taskId = 1L;
            TaskRequest request = TaskRequest.builder()
                    .title("Renamed")
                    .build();

            Task task = new Task();
            task.setId(taskId);
            Employee oldAssignee = employee(10L, EmployeeStatus.ACTIVE);
            task.setAssignee(oldAssignee);

            when(taskRepository.findById(taskId)).thenReturn(Optional.of(task));
            when(taskRepository.save(task)).thenReturn(task);
            when(taskMapper.toResponse(task)).thenReturn(new TaskResponse());

            taskService.updateTask(taskId, request);

            assertThat(task.getAssignee()).isSameAs(oldAssignee);
            verifyNoInteractions(notificationEventHelper);
        }

        @Test
        @DisplayName("a status in the body follows BL 13.2: a non-assignee non-manager gets 403")
        void statusInBody_enforced() {
            Task task = new Task();
            task.setId(1L);
            task.setStatus(TaskStatus.TODO);
            task.setAssignee(employee(10L, EmployeeStatus.ACTIVE));
            TaskRequest request = TaskRequest.builder().title("T").status(TaskStatus.DONE).build();
            when(taskRepository.findById(1L)).thenReturn(Optional.of(task));
            authenticate(20L, Perm.TASKS_WRITE);

            assertThatThrownBy(() -> taskService.updateTask(1L, request))
                    .isInstanceOf(ForbiddenException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "TASK_TRANSITION_NOT_ALLOWED");
            assertThat(task.getStatus()).isEqualTo(TaskStatus.TODO);
            verify(taskRepository, never()).save(any());
        }

        @Test
        @DisplayName("a manager may change the status through the edit, which notifies the creator on DONE")
        void statusInBody_managerAllowed() {
            Task task = new Task();
            task.setId(1L);
            task.setTitle("T");
            task.setStatus(TaskStatus.REVIEW);
            task.setAssignee(employee(10L, EmployeeStatus.ACTIVE));
            task.setCreatedBy(employee(30L, EmployeeStatus.ACTIVE));
            TaskRequest request = TaskRequest.builder().title("T").status(TaskStatus.DONE).build();
            when(taskRepository.findById(1L)).thenReturn(Optional.of(task));
            when(taskRepository.save(task)).thenReturn(task);
            authenticate(20L, Perm.TASKS_WRITE, Perm.TASKS_ASSIGN);

            taskService.updateTask(1L, request);

            assertThat(task.getStatus()).isEqualTo(TaskStatus.DONE);
            verify(notificationEventHelper).notifyAfterCommit(eq(30L), eq(NotificationEventType.TASK_COMPLETED),
                    eq("Task"), eq(1L), anyMap());
        }

        @Test
        @DisplayName("should throw exception when task not found")
        void taskNotFound() {
            TaskRequest request = TaskRequest.builder().build();

            when(taskRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> taskService.updateTask(999L, request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Task");

            verify(taskRepository, never()).save(any());
        }

        @Test
        @DisplayName("should throw exception when due date is in the past")
        void dueDateInPast() {
            Long taskId = 1L;
            LocalDateTime pastDate = LocalDateTime.now().minusDays(1);
            TaskRequest request = TaskRequest.builder()
                    .dueDate(pastDate)
                    .build();

            Task task = new Task();
            when(taskRepository.findById(taskId)).thenReturn(Optional.of(task));

            assertThatThrownBy(() -> taskService.updateTask(taskId, request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Due date must be in the future");

            verify(taskRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("deleteTask")
    class DeleteTask {

        @Test
        @DisplayName("should delete task successfully")
        void happyPath() {
            Long taskId = 1L;
            Task task = new Task();
            task.setId(taskId);
            task.setStatus(TaskStatus.TODO);

            when(taskRepository.findById(taskId)).thenReturn(Optional.of(task));

            setUpAuthenticatedEmployee(50L);

            taskService.deleteTask(taskId);

            verify(auditService).log(eq(AuditCategory.TASK), eq(taskId), eq("DELETE"), 
                    eq(AuditLevel.HIGH), any(), any());
            verify(taskRepository).delete(task);
        }

        @Test
        @DisplayName("should throw exception when task not found")
        void taskNotFound() {
            when(taskRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> taskService.deleteTask(999L))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Task");

            verify(taskRepository, never()).delete(any(Task.class));
        }

        @Test
        @DisplayName("should block deletion of DONE task")
        void doneTaskDeletion_throws() {
            Long taskId = 1L;
            Task task = new Task();
            task.setId(taskId);
            task.setStatus(TaskStatus.DONE);

            when(taskRepository.findById(taskId)).thenReturn(Optional.of(task));

            assertThatThrownBy(() -> taskService.deleteTask(taskId))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Cannot delete a DONE task")
                    .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                            .isEqualTo("TASK_DONE_CANNOT_DELETE"));

            verify(taskRepository, never()).delete(any(Task.class));
        }
    }

    @Nested
    @DisplayName("updateTaskStatus")
    class UpdateTaskStatus {

        @Test
        @DisplayName("should update status successfully")
        void happyPath() {
            Long taskId = 1L;
            Task task = new Task();
            task.setId(taskId);
            task.setStatus(TaskStatus.TODO);
            task.setAssignee(employee(50L, EmployeeStatus.ACTIVE));

            TaskResponse response = TaskResponse.builder()
                    .id(taskId)
                    .status(TaskStatus.IN_PROGRESS)
                    .build();

            when(taskRepository.findById(taskId)).thenReturn(Optional.of(task));
            when(taskRepository.save(task)).thenReturn(task);
            when(taskMapper.toResponse(task)).thenReturn(response);

            authenticate(50L, Perm.TASKS_WRITE);

            TaskResponse result = taskService.updateTaskStatus(taskId, TaskStatus.IN_PROGRESS);

            assertThat(result.getStatus()).isEqualTo(TaskStatus.IN_PROGRESS);
            ArgumentCaptor<String> detailsCaptor = ArgumentCaptor.forClass(String.class);
            verify(auditService).log(eq(AuditCategory.TASK), eq(taskId), eq("STATUS_CHANGE"), 
                    eq(AuditLevel.REGULAR), any(), detailsCaptor.capture());
            assertThat(detailsCaptor.getValue()).contains("TODO").contains("IN_PROGRESS");
        }

        @Test
        @DisplayName("should throw exception when task not found")
        void taskNotFound() {
            when(taskRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> taskService.updateTaskStatus(999L, TaskStatus.DONE))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Task");

            verify(taskRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("updateTaskStatus — BL 13.2 matrix")
    class StatusMatrix {

        private static final long ASSIGNEE = 10L;
        private static final long CREATOR = 30L;
        private static final long OTHER = 20L;

        private Task task(TaskStatus status) {
            Task task = new Task();
            task.setId(1L);
            task.setTitle("T");
            task.setStatus(status);
            task.setAssignee(employee(ASSIGNEE, EmployeeStatus.ACTIVE));
            task.setCreatedBy(employee(CREATOR, EmployeeStatus.ACTIVE));
            return task;
        }

        private void expectAllowed(TaskStatus from, TaskStatus to) {
            Task task = task(from);
            when(taskRepository.findById(1L)).thenReturn(Optional.of(task));
            when(taskRepository.save(task)).thenReturn(task);
            taskService.updateTaskStatus(1L, to);
            assertThat(task.getStatus()).as(from + " -> " + to).isEqualTo(to);
        }

        private void expectDenied(TaskStatus from, TaskStatus to) {
            Task task = task(from);
            when(taskRepository.findById(1L)).thenReturn(Optional.of(task));
            assertThatThrownBy(() -> taskService.updateTaskStatus(1L, to))
                    .as(from + " -> " + to)
                    .isInstanceOf(ForbiddenException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "TASK_TRANSITION_NOT_ALLOWED");
            assertThat(task.getStatus()).isEqualTo(from);
        }

        @Test
        @DisplayName("the assignee may only move TODO → IN_PROGRESS → REVIEW")
        void assignee() {
            authenticate(ASSIGNEE, Perm.TASKS_WRITE);
            for (TaskStatus from : TaskStatus.values()) {
                for (TaskStatus to : TaskStatus.values()) {
                    if (from == to) {
                        continue;
                    }
                    boolean allowed = (from == TaskStatus.TODO && to == TaskStatus.IN_PROGRESS)
                            || (from == TaskStatus.IN_PROGRESS && to == TaskStatus.REVIEW);
                    if (allowed) {
                        expectAllowed(from, to);
                    } else {
                        expectDenied(from, to);
                    }
                }
            }
        }

        @Test
        @DisplayName("a manager (tasks:assign) may make any change")
        void manager() {
            authenticate(OTHER, Perm.TASKS_WRITE, Perm.TASKS_ASSIGN);
            for (TaskStatus from : TaskStatus.values()) {
                for (TaskStatus to : TaskStatus.values()) {
                    if (from != to) {
                        expectAllowed(from, to);
                    }
                }
            }
        }

        @Test
        @DisplayName("anyone else gets 403 for every change")
        void other() {
            authenticate(OTHER, Perm.TASKS_WRITE);
            for (TaskStatus from : TaskStatus.values()) {
                for (TaskStatus to : TaskStatus.values()) {
                    if (from != to) {
                        expectDenied(from, to);
                    }
                }
            }
        }

        @Test
        @DisplayName("REVIEW notifies the creator (not the acting assignee); DONE notifies the creator")
        void notifications() {
            authenticate(ASSIGNEE, Perm.TASKS_WRITE);
            expectAllowed(TaskStatus.IN_PROGRESS, TaskStatus.REVIEW);
            verify(notificationEventHelper).notifyAfterCommit(eq(CREATOR), eq(NotificationEventType.TASK_IN_REVIEW),
                    eq("Task"), eq(1L), anyMap());
            verify(notificationEventHelper, never()).notifyAfterCommit(eq(ASSIGNEE), any(), any(), any(), any());

            authenticate(OTHER, Perm.TASKS_WRITE, Perm.TASKS_ASSIGN);
            expectAllowed(TaskStatus.REVIEW, TaskStatus.DONE);
            verify(notificationEventHelper).notifyAfterCommit(eq(CREATOR), eq(NotificationEventType.TASK_COMPLETED),
                    eq("Task"), eq(1L), anyMap());
        }
    }

    @Nested
    @DisplayName("assignTask / unassignTask")
    class Assign {

        @Test
        @DisplayName("assigning to an inactive employee is refused with 409")
        void inactiveEmployee_refused() {
            Task task = new Task();
            task.setId(1L);
            when(taskRepository.findById(1L)).thenReturn(Optional.of(task));
            when(employeeRepository.findById(10L)).thenReturn(Optional.of(employee(10L, EmployeeStatus.INACTIVE)));

            assertThatThrownBy(() -> taskService.assignTask(1L, 10L))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "ASSIGNEE_NOT_ACTIVE");
            verify(taskRepository, never()).save(any());
        }

        @Test
        @DisplayName("assigning is audited and notifies the new assignee")
        void assign_auditedAndNotified() {
            Task task = new Task();
            task.setId(1L);
            task.setTitle("T");
            task.setStatus(TaskStatus.TODO);
            when(taskRepository.findById(1L)).thenReturn(Optional.of(task));
            when(employeeRepository.findById(10L)).thenReturn(Optional.of(employee(10L, EmployeeStatus.ACTIVE)));
            when(taskRepository.save(task)).thenReturn(task);
            authenticate(20L, Perm.TASKS_ASSIGN);

            taskService.assignTask(1L, 10L);

            assertThat(task.getAssignee().getId()).isEqualTo(10L);
            verify(auditService).log(eq(AuditCategory.TASK), eq(1L), eq("ASSIGN"), eq(AuditLevel.REGULAR), any(), any());
            verify(notificationEventHelper).notifyAfterCommit(eq(10L), eq(NotificationEventType.TASK_ASSIGNED),
                    eq("Task"), eq(1L), anyMap());
        }

        @Test
        @DisplayName("unassign clears the assignee and is audited")
        void unassign() {
            Task task = new Task();
            task.setId(1L);
            task.setAssignee(employee(10L, EmployeeStatus.ACTIVE));
            when(taskRepository.findById(1L)).thenReturn(Optional.of(task));
            when(taskRepository.save(task)).thenReturn(task);
            authenticate(20L, Perm.TASKS_ASSIGN);

            taskService.unassignTask(1L);

            assertThat(task.getAssignee()).isNull();
            verify(auditService).log(eq(AuditCategory.TASK), eq(1L), eq("UNASSIGN"), eq(AuditLevel.REGULAR), any(), any());
        }
    }
}
