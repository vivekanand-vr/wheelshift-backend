package com.wheelshiftpro.service.impl;

import java.util.Optional;
import com.wheelshiftpro.utils.ScopeSpecifications;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.ScopeContext;
import org.springframework.data.domain.PageRequest;
import com.wheelshiftpro.dto.response.TaskBoardResponse;
import java.util.LinkedHashMap;
import com.wheelshiftpro.dto.response.TaskStatisticsResponse;
import com.wheelshiftpro.dto.request.TaskRequest;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.TaskResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Task;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.TaskPriority;
import com.wheelshiftpro.enums.TaskStatus;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.security.CurrentEmployee;
import com.wheelshiftpro.security.Perm;
import com.wheelshiftpro.service.TaskTransitions;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.TaskMapper;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.TaskRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.TaskService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import com.wheelshiftpro.utils.PageRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class TaskServiceImpl implements TaskService {

    private static final int MAX_BOARD_COLUMN = 200;
    private static final int MAX_BOARD_DONE = 100;

    private final TaskRepository taskRepository;
    private final TaskMapper taskMapper;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;
    private final NotificationEventHelper notificationEventHelper;

    @Override
    public TaskResponse createTask(TaskRequest request) {
        log.debug("Creating task: {}", request.getTitle());

        // Validate due date if provided
        if (request.getDueDate() != null && request.getDueDate().isBefore(java.time.LocalDateTime.now())) {
            throw new BusinessException("Due date must be in the future", "INVALID_DUE_DATE");
        }

        // Validate assignee if provided (before mapping)
        Employee assignee = null;
        if (request.getAssigneeId() != null) {
            assignee = employeeRepository.findById(request.getAssigneeId())
                    .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", request.getAssigneeId()));
            
            // Validate employee is ACTIVE
            if (assignee.getStatus() != EmployeeStatus.ACTIVE) {
                throw new BusinessException("Assignee must be ACTIVE", "ASSIGNEE_NOT_ACTIVE");
            }
        }

        Task task = taskMapper.toEntity(request);
        
        // Set default status if not provided
        if (task.getStatus() == null) {
            task.setStatus(TaskStatus.TODO);
        }
        
        // Set default priority if not provided
        if (task.getPriority() == null) {
            task.setPriority(TaskPriority.MEDIUM);
        }

        // Set assignee after validation
        if (assignee != null) {
            task.setAssignee(assignee);
        }
        task.setCreatedBy(resolveCurrentEmployee());

        Task saved = taskRepository.save(task);

        auditService.log(AuditCategory.TASK, saved.getId(), "CREATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "Task: " + saved.getTitle() + (saved.getAssignee() != null ? ", Assigned to: " + saved.getAssignee().getName() : ""));
        if (saved.getAssignee() != null) {
            notifyAssigned(saved);
        }

        log.info("Created task with ID: {}", saved.getId());
        return taskMapper.toResponse(saved);
    }

    @Override
    public TaskResponse updateTask(Long id, TaskRequest request) {
        log.debug("Updating task ID: {}", id);

        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Task", "id", id));

        assertTaskInScope(task);

        // Validate due date if being updated
        if (request.getDueDate() != null && request.getDueDate().isBefore(java.time.LocalDateTime.now())) {
            throw new BusinessException("Due date must be in the future", "INVALID_DUE_DATE");
        }

        // A status in the body goes through the same BL 13.2 rules as PUT /tasks/{id}/status
        TaskStatus previousStatus = task.getStatus();
        boolean statusChange = request.getStatus() != null && request.getStatus() != previousStatus;
        if (statusChange) {
            assertTransitionAllowed(task, request.getStatus());
        }

        // Update basic fields via mapper (status and assignee are not mapped)
        taskMapper.updateEntityFromRequest(request, task);

        // An omitted assigneeId keeps the assignee; unassign with DELETE /tasks/{id}/assignee
        Employee previousAssignee = task.getAssignee();
        if (request.getAssigneeId() != null
                && (previousAssignee == null || !request.getAssigneeId().equals(previousAssignee.getId()))) {
            task.setAssignee(requireActiveEmployee(request.getAssigneeId()));
        }
        if (statusChange) {
            task.setStatus(request.getStatus());
        }

        Task updated = taskRepository.save(task);

        auditService.log(AuditCategory.TASK, id, "UPDATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "Task updated"
                        + (statusChange ? " (status " + previousStatus + " → " + updated.getStatus() + ")" : ""));
        if (updated.getAssignee() != null && updated.getAssignee() != previousAssignee) {
            notifyAssigned(updated);
        }
        if (statusChange) {
            notifyStatusChange(updated);
        }

        log.info("Updated task ID: {}", id);
        return taskMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public TaskResponse getTaskById(Long id) {
        log.debug("Fetching task ID: {}", id);

        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Task", "id", id));

        assertTaskInScope(task);

        return taskMapper.toResponse(task);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> getAllTasks(String search, int page, int size) {
        log.debug("Fetching all tasks - search: {}, page: {}, size: {}", search, page, size);

        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").descending());
        Page<Task> tasksPage;

        boolean hasSearch = search != null && !search.trim().isEmpty();
        if (hasSearch || ownerRestricted()) {
            Specification<Task> spec = (root, query, cb) -> cb.conjunction();
            if (hasSearch) {
                String searchPattern = "%" + search.toLowerCase() + "%";
                spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("title")), searchPattern),
                    cb.like(cb.lower(root.get("description")), searchPattern)
                ));
            }
            tasksPage = taskRepository.findAll(withScope(spec), pageable);
        } else {
            tasksPage = taskRepository.findAll(pageable);
        }

        return buildPageResponse(tasksPage);
    }

    @Override
    public void deleteTask(Long id) {
        log.debug("Deleting task ID: {}", id);

        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Task", "id", id));

        assertTaskInScope(task);

        // Block deletion of DONE tasks (future: check for linked inspection/sale records)
        if (task.getStatus() == TaskStatus.DONE) {
            throw new BusinessException(
                "Cannot delete a DONE task. Once the Task entity has relationships to Inspection/Sale, " +
                "this guard will check for linked records to preserve audit trail.",
                "TASK_DONE_CANNOT_DELETE"
            );
        }

        auditService.log(AuditCategory.TASK, id, "DELETE", AuditLevel.HIGH,
                resolveCurrentEmployee(), "Task deleted: " + task.getTitle());

        taskRepository.delete(task);
        log.info("Deleted task ID: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> searchTasks(String search, Long assignedToId, TaskStatus status, TaskPriority priority,
                                                   LocalDate startDate, LocalDate endDate, int page, int size) {
        log.debug("Searching tasks with filters - search: {}, assignedTo: {}, status: {}, priority: {}, startDate: {}, endDate: {}",
                search, assignedToId, status, priority, startDate, endDate);

        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").descending());

        // Build specification for filtering
        Specification<Task> spec = (root, query, cb) -> cb.conjunction();

        if (search != null && !search.trim().isEmpty()) {
            String searchPattern = "%" + search.toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("title")), searchPattern),
                cb.like(cb.lower(root.get("description")), searchPattern)
            ));
        }

        if (assignedToId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("assignee").get("id"), assignedToId));
        }

        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }

        if (priority != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("priority"), priority));
        }

        if (startDate != null) {
            LocalDateTime startDateTime = startDate.atStartOfDay();
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"), startDateTime));
        }

        if (endDate != null) {
            LocalDateTime endDateTime = endDate.plusDays(1).atStartOfDay();
            spec = spec.and((root, query, cb) -> cb.lessThan(root.get("createdAt"), endDateTime));
        }

        Page<Task> tasksPage = taskRepository.findAll(withScope(spec), pageable);

        return buildPageResponse(tasksPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> getTasksByEmployee(Long employeeId, String search, int page, int size) {
        log.debug("Fetching tasks for employee ID: {} with search: {}", employeeId, search);

        if (!employeeRepository.existsById(employeeId)) {
            throw new ResourceNotFoundException("Employee", "id", employeeId);
        }

        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").descending());
        
        // Build specification with employee filter and optional text search
        Specification<Task> spec = (root, query, cb) -> cb.equal(root.get("assignee").get("id"), employeeId);
        
        if (search != null && !search.trim().isEmpty()) {
            String searchPattern = "%" + search.toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("title")), searchPattern),
                cb.like(cb.lower(root.get("description")), searchPattern)
            ));
        }
        
        Page<Task> tasksPage = taskRepository.findAll(withScope(spec), pageable);

        return buildPageResponse(tasksPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> getTasksByStatus(TaskStatus status, int page, int size) {
        log.debug("Fetching tasks by status: {}", status);

        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").descending());
        Page<Task> tasksPage;
        if (ownerRestricted()) {
            Specification<Task> byStatus = (root, query, cb) -> cb.equal(root.get("status"), status);
            tasksPage = taskRepository.findAll(withScope(byStatus), pageable);
        } else {
            tasksPage = taskRepository.findByStatus(status, pageable);
        }

        return buildPageResponse(tasksPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> getTasksByPriority(TaskPriority priority, int page, int size) {
        log.debug("Fetching tasks by priority: {}", priority);

        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").descending());
        Page<Task> tasksPage;
        if (ownerRestricted()) {
            Specification<Task> byPriority = (root, query, cb) -> cb.equal(root.get("priority"), priority);
            tasksPage = taskRepository.findAll(withScope(byPriority), pageable);
        } else {
            tasksPage = taskRepository.findByPriority(priority, pageable);
        }

        return buildPageResponse(tasksPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> getOverdueTasks(int page, int size) {
        log.debug("Fetching overdue tasks");

        Pageable pageable = PageRequests.of(page, size, Sort.by("dueDate"));
        Specification<Task> spec = (root, query, cb) -> cb.and(
                cb.lessThan(root.get("dueDate"), LocalDateTime.now()),
                cb.notEqual(root.get("status"), TaskStatus.DONE)
        );
        Page<Task> tasksPage = taskRepository.findAll(withScope(spec), pageable);

        return buildPageResponse(tasksPage);
    }

    @Override
    public TaskResponse updateTaskStatus(Long id, TaskStatus status) {
        log.debug("Updating task ID: {} to status: {}", id, status);

        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Task", "id", id));

        assertTaskInScope(task);

        TaskStatus previousStatus = task.getStatus();
        if (status == previousStatus) {
            return taskMapper.toResponse(task); // nothing to change
        }
        assertTransitionAllowed(task, status);

        task.setStatus(status);
        Task updated = taskRepository.save(task);

        auditService.log(AuditCategory.TASK, id, "STATUS_CHANGE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "From " + previousStatus + " to " + status);
        notifyStatusChange(updated);

        log.info("Updated task ID: {} to status: {}", id, status);
        return taskMapper.toResponse(updated);
    }

    @Override
    public TaskResponse assignTask(Long taskId, Long employeeId) {
        log.debug("Assigning task ID: {} to employee ID: {}", taskId, employeeId);

        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task", "id", taskId));

        assertTaskInScope(task);

        Employee assignee = requireActiveEmployee(employeeId);
        Employee previous = task.getAssignee();
        task.setAssignee(assignee);
        Task updated = taskRepository.save(task);

        auditService.log(AuditCategory.TASK, taskId, "ASSIGN", AuditLevel.REGULAR, resolveCurrentEmployee(),
                "Assigned to " + assignee.getName() + " (ID " + assignee.getId() + ")"
                        + (previous != null ? ", previously ID " + previous.getId() : ""));
        if (previous == null || !previous.getId().equals(assignee.getId())) {
            notifyAssigned(updated);
        }

        log.info("Assigned task ID: {} to employee ID: {}", taskId, employeeId);
        return taskMapper.toResponse(updated);
    }

    @Override
    public TaskResponse unassignTask(Long taskId) {
        log.debug("Unassigning task ID: {}", taskId);

        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task", "id", taskId));

        assertTaskInScope(task);

        Employee previous = task.getAssignee();
        if (previous == null) {
            return taskMapper.toResponse(task);
        }
        task.setAssignee(null);
        Task updated = taskRepository.save(task);

        auditService.log(AuditCategory.TASK, taskId, "UNASSIGN", AuditLevel.REGULAR, resolveCurrentEmployee(),
                "Unassigned from employee ID " + previous.getId());

        log.info("Unassigned task ID: {}", taskId);
        return taskMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public TaskStatisticsResponse getTaskStatistics() {
        log.debug("Fetching task statistics");

        // Get counts by status
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        for (TaskStatus status : TaskStatus.values()) {
            Specification<Task> spec = (root, query, cb) -> cb.equal(root.get("status"), status);
            long count = taskRepository.count(withScope(spec));
            statusCounts.put(status.name(), count);
        }

        // Get counts by priority
        Map<String, Long> priorityCounts = new LinkedHashMap<>();
        for (TaskPriority priority : TaskPriority.values()) {
            Specification<Task> spec = (root, query, cb) -> cb.equal(root.get("priority"), priority);
            long count = taskRepository.count(withScope(spec));
            priorityCounts.put(priority.name(), count);
        }

        long totalTasks = ownerRestricted()
                ? taskRepository.count(withScope((root, query, cb) -> cb.conjunction()))
                : taskRepository.count();

        // Get overdue count
        Specification<Task> overdueSpec = (root, query, cb) -> cb.and(
                cb.lessThan(root.get("dueDate"), LocalDateTime.now()),
                cb.notEqual(root.get("status"), TaskStatus.DONE)
        );
        long overdueCount = taskRepository.count(withScope(overdueSpec));
        TaskStatisticsResponse statistics = TaskStatisticsResponse.builder()
                .totalTasks(totalTasks)
                .overdueTasks(overdueCount)
                .statusCounts(statusCounts)
                .priorityCounts(priorityCounts)
                .build();

        log.info("Retrieved task statistics");
        return statistics;
    }

    /**
     * BL 13.2: 403 {@code TASK_TRANSITION_NOT_ALLOWED} unless the caller is a task manager (holds
     * {@code tasks:assign}) or the assignee making one of their allowed forward moves.
     */
    private void assertTransitionAllowed(Task task, TaskStatus target) {
        Long currentId = CurrentEmployee.get().map(EmployeeUserDetails::getId).orElse(null);
        boolean manager = CurrentEmployee.hasAuthority(Perm.TASKS_ASSIGN);
        boolean assignee = currentId != null && task.getAssignee() != null
                && currentId.equals(task.getAssignee().getId());
        if (!TaskTransitions.isAllowed(task.getStatus(), target, manager, assignee)) {
            throw new ForbiddenException("You may not move this task from " + task.getStatus() + " to " + target,
                    "TASK_TRANSITION_NOT_ALLOWED");
        }
    }

    /** 404 when the employee does not exist, 409 {@code ASSIGNEE_NOT_ACTIVE} unless it is ACTIVE. */
    private Employee requireActiveEmployee(Long employeeId) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", employeeId));
        if (employee.getStatus() != EmployeeStatus.ACTIVE) {
            throw new BusinessException("Assignee must be an active employee", "ASSIGNEE_NOT_ACTIVE");
        }
        return employee;
    }

    private void notifyAssigned(Task task) {
        notifyIfOther(task.getAssignee(), NotificationEventType.TASK_ASSIGNED, task);
    }

    /**
     * BL 13.2 side effects: REVIEW notifies the assignee and the creator (the reviewer); DONE notifies the
     * creator. Nobody is notified about their own change.
     */
    private void notifyStatusChange(Task task) {
        if (task.getStatus() == TaskStatus.REVIEW) {
            notifyIfOther(task.getAssignee(), NotificationEventType.TASK_IN_REVIEW, task);
            if (!sameEmployee(task.getCreatedBy(), task.getAssignee())) {
                notifyIfOther(task.getCreatedBy(), NotificationEventType.TASK_IN_REVIEW, task);
            }
        } else if (task.getStatus() == TaskStatus.DONE) {
            notifyIfOther(task.getCreatedBy(), NotificationEventType.TASK_COMPLETED, task);
        }
    }

    private void notifyIfOther(Employee recipient, NotificationEventType type, Task task) {
        if (recipient == null) {
            return;
        }
        Long currentId = CurrentEmployee.get().map(EmployeeUserDetails::getId).orElse(null);
        if (recipient.getId().equals(currentId)) {
            return;
        }
        Map<String, Object> data = new HashMap<>();
        data.put("taskId", task.getId());
        data.put("taskTitle", task.getTitle());
        data.put("status", task.getStatus().name());
        data.put("dueDate", task.getDueDate() != null ? task.getDueDate().toString() : "-");
        data.put("assignedBy", CurrentEmployee.get().map(EmployeeUserDetails::getEmail).orElse("system"));
        notificationEventHelper.notifyAfterCommit(recipient.getId(), type, "Task", task.getId(), data);
    }

    private static boolean sameEmployee(Employee a, Employee b) {
        return a != null && b != null && a.getId().equals(b.getId());
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public TaskBoardResponse getTaskBoard(Long assigneeId, TaskPriority priority, int columnLimit, int doneLimit) {
        int openLimit = Math.min(Math.max(columnLimit, 1), MAX_BOARD_COLUMN);
        int finishedLimit = Math.min(Math.max(doneLimit, 0), MAX_BOARD_DONE);

        Map<String, List<TaskResponse>> columns = new LinkedHashMap<>();
        Map<String, Long> totals = new LinkedHashMap<>();
        for (TaskStatus status : TaskStatus.values()) {
            Specification<Task> spec = (root, query, cb) -> cb.equal(root.get("status"), status);
            if (assigneeId != null) {
                spec = spec.and((root, query, cb) -> cb.equal(root.get("assignee").get("id"), assigneeId));
            }
            if (priority != null) {
                spec = spec.and((root, query, cb) -> cb.equal(root.get("priority"), priority));
            }

            spec = withScope(spec);

            boolean done = status == TaskStatus.DONE;
            int limit = done ? finishedLimit : openLimit;
            if (limit == 0) {
                columns.put(status.name(), List.of());
                totals.put(status.name(), taskRepository.count(spec));
                continue;
            }
            Sort sort = done
                    ? Sort.by(Sort.Order.desc("updatedAt"))
                    : Sort.by(Sort.Order.asc("dueDate").nullsLast(), Sort.Order.asc("id"));
            Page<Task> page = taskRepository.findAll(spec, PageRequest.of(0, limit, sort));
            columns.put(status.name(), taskMapper.toResponseList(page.getContent()));
            totals.put(status.name(), page.getTotalElements());
        }

        return TaskBoardResponse.builder()
                .columns(columns)
                .totals(totals)
                .columnLimit(openLimit)
                .doneLimit(finishedLimit)
                .build();
    }

    /** 403 {@code DATA_SCOPE_DENIED} unless the task's assignee passes the ASSIGNMENT / DEPARTMENT scopes. */
    private void assertTaskInScope(Task task) {
        // Tasks are not an ACL resource type, so there is no per-record exception
        dataScopeFilter.check(scope -> scope.allowsOwner(task.getAssignee()), null, null);
    }

    /** Tasks have no vehicle, so only the owner scopes (ASSIGNMENT / DEPARTMENT) apply. */
    private Specification<Task> withScope(Specification<Task> spec) {
        return dataScopeFilter.restriction()
                .filter(ScopeContext::restrictsOwner)
                .map(scope -> spec.and(ScopeSpecifications.<Task>owner(scope, "assignee")))
                .orElse(spec);
    }

    private boolean ownerRestricted() {
        return dataScopeFilter.restriction().filter(ScopeContext::restrictsOwner).isPresent();
    }

    private PageResponse<TaskResponse> buildPageResponse(Page<Task> page) {
        List<TaskResponse> content = taskMapper.toResponseList(page.getContent());

        return PageResponse.<TaskResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .first(page.isFirst())
                .build();
    }
}
