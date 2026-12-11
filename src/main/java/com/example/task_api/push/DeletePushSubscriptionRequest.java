package com.example.task_api.push;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeletePushSubscriptionRequest(
        @NotBlank(message = "推送地址不能为空") @Size(max = 2000) String endpoint) { }
