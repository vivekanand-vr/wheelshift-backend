-- V45__Add_Inquiry_Follow_Up_Date.sql
-- When the salesperson plans to contact the client next. Feeds followUpToday / followUpThisWeek on the sales
-- dashboard, which had no data behind them.

ALTER TABLE inquiries
    ADD COLUMN follow_up_date DATE NULL COMMENT 'Next planned contact; NULL = none planned' AFTER response_date;

CREATE INDEX idx_inquiry_employee_follow_up ON inquiries (assigned_employee_id, follow_up_date);
