package com.example.task_api;

import java.time.LocalDateTime;

public record Task(
        Long id,
        String title,
        String description,
        boolean completed,
        String priority,
        LocalDateTime startAt,
        LocalDateTime dueAt,
        LocalDateTime reminderAt,
        LocalDateTime completedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
