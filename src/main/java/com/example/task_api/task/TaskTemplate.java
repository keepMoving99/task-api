package com.example.task_api.task;

import java.util.List;

public record TaskTemplate(
        Long id,
        String name,
        String title,
        String description,
        String priority,
        int estimatedMinutes,
        String recurrenceRule,
        String project,
        List<String> tags,
        List<TaskSubtask> subtasks
) {
}
