package com.example.task_api.task;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public record CreateTaskRequest(
        @NotBlank(message = "任务标题不能为空")
        @Size(max = 255, message = "任务标题不能超过255个字符")
        String title,
        @Size(max = 1000, message = "任务备注不能超过1000个字符")
        String description,
        @Pattern(regexp = "LOW|MEDIUM|HIGH", message = "优先级不正确")
        String priority,
        LocalDateTime startAt,
        LocalDateTime dueAt,
        LocalDateTime reminderAt
) {
}
