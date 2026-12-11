package com.example.task_api;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

public final class JwtUserId {

    private JwtUserId() { }

    public static long from(Jwt jwt) {
        Object claim = jwt == null ? null : jwt.getClaims().get("uid");
        String userId = claim == null ? null : claim.toString();
        if (userId == null || userId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "身份信息无效，请重新登录");
        }
        try {
            long parsedUserId = Long.parseLong(userId);
            if (parsedUserId <= 0) {
                throw new NumberFormatException("用户编号必须为正数");
            }
            return parsedUserId;
        } catch (NumberFormatException exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "身份信息无效，请重新登录", exception);
        }
    }
}
