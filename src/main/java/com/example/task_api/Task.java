package com.example.task_api;

import com.example.task_api.task.TaskSubtask;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record Task(
        Long id,
        String title,
        String description,
        boolean completed,
        String priority,
        LocalDateTime startAt,
        LocalDateTime startedAt,
        LocalDateTime dueAt,
        LocalDateTime reminderAt,
        LocalDate plannedDate,
        int estimatedMinutes,
        Integer focusRank,
        String recurrenceRule,
        LocalDate recurrenceAnchorDate,
        Long seriesId,
        boolean skipped,
        String project,
        List<String> tags,
        List<TaskSubtask> subtasks,
        LocalDateTime completedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
