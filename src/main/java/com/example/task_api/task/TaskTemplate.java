package com.example.task_api.task;

public record TaskTemplate(
        Long id,
        String name,
        String title,
        String description,
        String priority,
        int estimatedMinutes,
        String recurrenceRule
) {
}
