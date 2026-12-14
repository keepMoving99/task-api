package com.example.task_api.task;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import jakarta.validation.Valid;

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
        LocalDateTime reminderAt,
        LocalDate plannedDate,
        @Min(value = 5, message = "预计时长至少为5分钟")
        @Max(value = 1440, message = "预计时长不能超过24小时")
        Integer estimatedMinutes,
        @Min(value = 1, message = "重点顺序只能是1到3")
        @Max(value = 3, message = "重点顺序只能是1到3")
        Integer focusRank,
        @Pattern(regexp = "DAILY|WEEKDAYS|WEEKLY|BIWEEKLY|MONTHLY|YEARLY", message = "重复规则不正确")
        String recurrenceRule,
        @Size(max = 100, message = "项目名称不能超过100个字符")
        String project,
        @Size(max = 12, message = "标签最多添加12个")
        List<@Size(max = 30, message = "标签不能超过30个字符") String> tags,
        @Size(max = 40, message = "子任务最多添加40项")
        List<@Valid TaskSubtask> subtasks
) {
}
