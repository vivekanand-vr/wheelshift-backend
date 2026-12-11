-- V32__Add_Task_Creator_And_Templates.sql
-- BL 13.2: the task creator is notified when a task is DONE, so tasks record who created them.
-- Existing tasks have no known creator (NULL); new tasks get the authenticated employee.
-- Also adds IN_APP templates for TASK_IN_REVIEW and TASK_COMPLETED.

ALTER TABLE tasks
    ADD COLUMN created_by_id BIGINT NULL AFTER assignee_id,
    ADD CONSTRAINT fk_task_created_by FOREIGN KEY (created_by_id) REFERENCES employees(id) ON DELETE SET NULL;

INSERT INTO notification_templates (name, channel, locale, version, subject, content, variables)
VALUES
    ('task_in_review', 'IN_APP', 'en', 1, 'Task Ready for Review',
     'Task "{{taskTitle}}" was moved to REVIEW by {{assignedBy}}.',
     '["taskTitle", "assignedBy"]'),
    ('task_completed', 'IN_APP', 'en', 1, 'Task Completed',
     'Task "{{taskTitle}}" was marked DONE by {{assignedBy}}.',
     '["taskTitle", "assignedBy"]');
