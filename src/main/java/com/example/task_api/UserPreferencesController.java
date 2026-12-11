package com.example.task_api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/preferences")
@SuppressWarnings("SqlNoDataSourceInspection")
public class UserPreferencesController {

    private final JdbcTemplate jdbcTemplate;

    public UserPreferencesController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping
    public UserPreferences get(@AuthenticationPrincipal Jwt jwt) {
        long userId = userId(jwt);
        var values = jdbcTemplate.query(
                "SELECT daily_capacity_minutes FROM user_preferences WHERE user_id = ?",
                (rs, row) -> rs.getInt("daily_capacity_minutes"), userId);
        return new UserPreferences(values.isEmpty() ? 240 : values.get(0));
    }

    @PutMapping
    @Transactional
    public UserPreferences update(@Valid @RequestBody UpdateUserPreferencesRequest request,
                                  @AuthenticationPrincipal Jwt jwt) {
        long userId = userId(jwt);
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_preferences WHERE user_id = ?", Integer.class, userId);
        if (count == null || count == 0) {
            jdbcTemplate.update("INSERT INTO user_preferences (user_id, daily_capacity_minutes) VALUES (?, ?)",
                    userId, request.dailyCapacityMinutes());
        } else {
            jdbcTemplate.update("UPDATE user_preferences SET daily_capacity_minutes = ?, updated_at = CURRENT_TIMESTAMP "
                            + "WHERE user_id = ?", request.dailyCapacityMinutes(), userId);
        }
        return new UserPreferences(request.dailyCapacityMinutes());
    }

    private long userId(Jwt jwt) {
        return JwtUserId.from(jwt);
    }

    public record UserPreferences(int dailyCapacityMinutes) { }

    public record UpdateUserPreferencesRequest(
            @NotNull(message = "每日容量不能为空")
            @Min(value = 30, message = "每日容量至少30分钟")
            @Max(value = 1440, message = "每日容量不能超过24小时")
            Integer dailyCapacityMinutes) { }
}
