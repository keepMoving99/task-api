package com.example.task_api.task;

import jakarta.validation.constraints.NotNull;

public record UpdateTaskCompletionRequest(
        @NotNull(message = "completed 必须是 true 或 false")
        Boolean completed
) {
}