package com.example.task_api;

import java.time.LocalDateTime;
import java.time.LocalDate;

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
        LocalDateTime completedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
