package com.wheelshiftpro.controller;

import com.wheelshiftpro.dto.response.TaskBoardResponse;
import com.wheelshiftpro.service.AllowedActionsService;
import com.wheelshiftpro.dto.request.action.AssignEmployeeRequest;
import com.wheelshiftpro.dto.request.action.StatusUpdateRequest;
import com.wheelshiftpro.dto.response.TaskStatisticsResponse;
import com.wheelshiftpro.dto.request.TaskRequest;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.TaskResponse;
import com.wheelshiftpro.enums.TaskPriority;
import com.wheelshiftpro.enums.TaskStatus;
import com.wheelshiftpro.service.TaskService;
import com.wheelshiftpro.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/tasks")
@RequiredArgsConstructor
@Tag(name = "Task Management", description = "APIs for managing tasks and assignments")
public class TaskController {

    private final TaskService taskService;
    private final AllowedActionsService allowedActionsService;

    @PostMapping
    @Operation(summary = "Create a new task", description = "Creates a new task")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_WRITE + "')")
    public ResponseEntity<ApiResponse<TaskResponse>> createTask(
            @Valid @RequestBody TaskRequest request) {
        TaskResponse response = taskService.createTask(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Task created successfully", response));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a task", description = "Updates an existing task by ID")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_WRITE + "')")
    public ResponseEntity<ApiResponse<TaskResponse>> updateTask(
            @Parameter(description = "Task ID") @PathVariable Long id,
            @Valid @RequestBody TaskRequest request) {
        TaskResponse response = taskService.updateTask(id, request);
        return ResponseEntity.ok(ApiResponse.success("Task updated successfully", response));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get task by ID", description = "Retrieves a specific task by its ID")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_READ + "')")
    public ResponseEntity<ApiResponse<TaskResponse>> getTaskById(
            @Parameter(description = "Task ID") @PathVariable Long id) {
        TaskResponse response = taskService.getTaskById(id);
        response.setAllowedActions(allowedActionsService.forTask(response));
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping
    @Operation(summary = "Get all tasks", description = "Retrieves all tasks with pagination and optional text search")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<TaskResponse>>> getAllTasks(
            @Parameter(description = "Search text (searches in title and description)") @RequestParam(required = false) String search,
            @Parameter(description = "Page number (0-indexed)") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<TaskResponse> response = taskService.getAllTasks(search, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a task", description = "Deletes a task by ID")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_DELETE + "')")
    public ResponseEntity<ApiResponse<Void>> deleteTask(
            @Parameter(description = "Task ID") @PathVariable Long id) {
        taskService.deleteTask(id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Task deleted successfully", null));
    }

    @GetMapping("/search")
    @Operation(summary = "Search tasks", description = "Search tasks with multiple filter criteria")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<TaskResponse>>> searchTasks(
            @Parameter(description = "Search text (searches in title and description)") @RequestParam(required = false) String search,
            @Parameter(description = "Assigned employee ID filter") @RequestParam(required = false) Long assignedToId,
            @Parameter(description = "Task status filter") @RequestParam(required = false) TaskStatus status,
            @Parameter(description = "Task priority filter") @RequestParam(required = false) TaskPriority priority,
            @Parameter(description = "Start date filter") @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @Parameter(description = "End date filter") @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<TaskResponse> response = taskService.searchTasks(search, assignedToId, status, priority, startDate, endDate, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/employee/{employeeId}")
    @Operation(summary = "Get tasks by employee", description = "Retrieves all tasks assigned to a specific employee with optional text search")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<TaskResponse>>> getTasksByEmployee(
            @Parameter(description = "Employee ID") @PathVariable Long employeeId,
            @Parameter(description = "Search text (searches in title and description)") @RequestParam(required = false) String search,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<TaskResponse> response = taskService.getTasksByEmployee(employeeId, search, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/status/{status}")
    @Operation(summary = "Get tasks by status", description = "Retrieves all tasks with a specific status")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<TaskResponse>>> getTasksByStatus(
            @Parameter(description = "Task status") @PathVariable TaskStatus status,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<TaskResponse> response = taskService.getTasksByStatus(status, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/priority/{priority}")
    @Operation(summary = "Get tasks by priority", description = "Retrieves all tasks with a specific priority")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<TaskResponse>>> getTasksByPriority(
            @Parameter(description = "Task priority") @PathVariable TaskPriority priority,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<TaskResponse> response = taskService.getTasksByPriority(priority, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/board")
    @Operation(summary = "Get Kanban board",
               description = "Tasks grouped by status (TODO, IN_PROGRESS, REVIEW, DONE). Open columns sorted by due date; "
                       + "DONE holds the most recently updated. 'totals' gives full counts per status.")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_READ + "')")
    public ResponseEntity<ApiResponse<TaskBoardResponse>> getTaskBoard(
            @Parameter(description = "Assignee filter") @RequestParam(required = false) Long assigneeId,
            @Parameter(description = "Priority filter") @RequestParam(required = false) TaskPriority priority,
            @Parameter(description = "Max tasks per open column (1-200)") @RequestParam(defaultValue = "100") int columnLimit,
            @Parameter(description = "Max tasks in DONE (0-100)") @RequestParam(defaultValue = "20") int doneLimit) {
        TaskBoardResponse response = taskService.getTaskBoard(assigneeId, priority, columnLimit, doneLimit);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/overdue")
    @Operation(summary = "Get overdue tasks", description = "Retrieves all overdue tasks")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<TaskResponse>>> getOverdueTasks(
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<TaskResponse> response = taskService.getOverdueTasks(page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PutMapping("/{id}/status")
    @Operation(summary = "Update task status", description = "Updates the status of a task. Task managers (tasks:assign) "
            + "may set any status; the assignee may only move TODO → IN_PROGRESS → REVIEW (BL 13.2). Otherwise 403 TASK_TRANSITION_NOT_ALLOWED.")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_WRITE + "')")
    public ResponseEntity<ApiResponse<Void>> updateTaskStatus(
            @Parameter(description = "Task ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) StatusUpdateRequest<TaskStatus> body,
            @Parameter(description = "Deprecated: send {\"status\": …} in the JSON body", deprecated = true) @RequestParam(required = false) TaskStatus status) {
        TaskStatus newStatus = ActionParams.require(body, StatusUpdateRequest::getStatus, status, "status");
        taskService.updateTaskStatus(id, newStatus);
        return ResponseEntity.ok(ApiResponse.<Void>success("Task status updated successfully", null));
    }

    @PutMapping("/{id}/assign")
    @Operation(summary = "Assign task", description = "Assigns a task to an employee")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_ASSIGN + "')")
    public ResponseEntity<ApiResponse<Void>> assignTask(
            @Parameter(description = "Task ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) AssignEmployeeRequest body,
            @Parameter(description = "Deprecated: send {\"employeeId\": …} in the JSON body", deprecated = true) @RequestParam(required = false) Long employeeId) {
        taskService.assignTask(id,
                ActionParams.require(body, AssignEmployeeRequest::getEmployeeId, employeeId, "employeeId"));
        return ResponseEntity.ok(ApiResponse.<Void>success("Task assigned successfully", null));
    }

    @DeleteMapping("/{id}/assignee")
    @Operation(summary = "Unassign task", description = "Removes the task's assignee")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_ASSIGN + "')")
    public ResponseEntity<ApiResponse<Void>> unassignTask(
            @Parameter(description = "Task ID") @PathVariable Long id) {
        taskService.unassignTask(id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Task unassigned successfully", null));
    }

    @GetMapping("/statistics")
    @Operation(summary = "Get task statistics", description = "Retrieves task statistics by status and priority")
    @PreAuthorize("hasAuthority('" + Perm.TASKS_STATISTICS + "')")
    public ResponseEntity<ApiResponse<TaskStatisticsResponse>> getTaskStatistics() {
        TaskStatisticsResponse statistics = taskService.getTaskStatistics();
        return ResponseEntity.ok(ApiResponse.success(statistics));
    }
}
