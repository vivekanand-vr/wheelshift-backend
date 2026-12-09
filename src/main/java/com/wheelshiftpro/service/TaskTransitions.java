package com.wheelshiftpro.service;

import com.wheelshiftpro.enums.TaskStatus;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * BL 13.2: who may move a task between statuses. The task service enforces these rules and
 * {@code AllowedActionsServiceImpl} advertises them, so both read the same table.
 *
 * <ul>
 *   <li>A task manager (holds {@code tasks:assign}: SA, AD, SM by default) may move a task to any other status.</li>
 *   <li>The assignee may only move their own task forward: {@code TODO → IN_PROGRESS → REVIEW}.</li>
 *   <li>Everyone else may not change the status.</li>
 * </ul>
 */
public final class TaskTransitions {

    /** Transitions an assignee who is not a manager may make on their own task. */
    private static final Map<TaskStatus, Set<TaskStatus>> ASSIGNEE_TRANSITIONS = Map.of(
            TaskStatus.TODO, EnumSet.of(TaskStatus.IN_PROGRESS),
            TaskStatus.IN_PROGRESS, EnumSet.of(TaskStatus.REVIEW),
            TaskStatus.REVIEW, EnumSet.noneOf(TaskStatus.class),
            TaskStatus.DONE, EnumSet.noneOf(TaskStatus.class));

    private TaskTransitions() {
    }

    /** The statuses the caller may move a task in {@code current} to (never includes {@code current}). */
    public static Set<TaskStatus> allowedTargets(TaskStatus current, boolean manager, boolean assignee) {
        if (current == null) {
            return Set.of();
        }
        if (manager) {
            return EnumSet.complementOf(EnumSet.of(current));
        }
        if (assignee) {
            return ASSIGNEE_TRANSITIONS.getOrDefault(current, Set.of());
        }
        return Set.of();
    }

    public static boolean isAllowed(TaskStatus current, TaskStatus target, boolean manager, boolean assignee) {
        return allowedTargets(current, manager, assignee).contains(target);
    }
}
