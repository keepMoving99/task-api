package com.example.task_api.push;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record PushTestRequest(
        @NotBlank(message = "推送地址不能为空")
        @Size(max = 2000, message = "推送地址过长")
        String endpoint,
        UUID testId) { }
