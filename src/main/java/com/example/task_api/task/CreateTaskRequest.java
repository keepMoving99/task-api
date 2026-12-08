package com.example.task_api.task;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTaskRequest(
        @NotBlank(message = "任务标题不能为空")
        @Size(max = 255, message = "任务标题不能超过255个字符")
        String title
) {
}