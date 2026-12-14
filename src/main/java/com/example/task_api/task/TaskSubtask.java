package com.example.task_api.task;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TaskSubtask(
        @Size(max = 80, message = "子任务编号过长")
        String id,
        @NotBlank(message = "子任务内容不能为空")
        @Size(max = 200, message = "子任务不能超过200个字符")
        String title,
        boolean completed
) {
}
