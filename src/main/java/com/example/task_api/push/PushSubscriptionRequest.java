package com.example.task_api.push;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PushSubscriptionRequest(
        @NotBlank(message = "推送地址不能为空")
        @Size(max = 2000, message = "推送地址过长")
        String endpoint,
        @NotNull(message = "推送密钥不能为空")
        @Valid
        Keys keys
) {
    public record Keys(
            @NotBlank(message = "推送公钥不能为空") @Size(max = 255) String p256dh,
            @NotBlank(message = "推送认证密钥不能为空") @Size(max = 255) String auth) { }
}
