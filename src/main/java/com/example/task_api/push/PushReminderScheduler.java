package com.example.task_api.push;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
@SuppressWarnings("SqlNoDataSourceInspection")
public class PushReminderScheduler {

    private static final Logger logger = LoggerFactory.getLogger(PushReminderScheduler.class);
    private final JdbcTemplate jdbcTemplate;
    private final WebPushService webPushService;
    private final JsonMapper jsonMapper;
    private final ZoneId appZone;

    public PushReminderScheduler(JdbcTemplate jdbcTemplate, WebPushService webPushService, JsonMapper jsonMapper,
                                 @Value("${app.time-zone:Asia/Shanghai}") String timeZone) {
        this.jdbcTemplate = jdbcTemplate;
        this.webPushService = webPushService;
        this.jsonMapper = jsonMapper;
        this.appZone = ZoneId.of(timeZone);
    }

    @Scheduled(fixedDelayString = "${app.push.reminder-check-ms:30000}")
    public void startDueTasks() {
        LocalDateTime now = LocalDateTime.now(appZone);
        int startedCount = jdbcTemplate.update(
                "UPDATE tasks SET started_at = ?, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE completed = FALSE AND skipped = FALSE AND started_at IS NULL "
                        + "AND start_at IS NOT NULL AND start_at <= ?",
                now, now);
        if (startedCount > 0) {
            logger.info("Marked {} scheduled tasks as started", startedCount);
        }
    }

    @Scheduled(fixedDelayString = "${app.push.reminder-check-ms:30000}")
    public void deliverDueReminders() {
        if (!webPushService.isEnabled()) return;
        LocalDateTime now = LocalDateTime.now(appZone);
        List<DueTask> dueTasks = jdbcTemplate.query(
                "SELECT t.id, t.user_id, t.title, t.due_at, t.start_at FROM tasks t "
                        + "WHERE t.completed = FALSE AND t.skipped = FALSE AND t.reminder_at IS NOT NULL "
                        + "AND t.reminder_at <= ? AND t.reminder_sent_at IS NULL "
                        + "AND EXISTS (SELECT 1 FROM push_subscriptions p WHERE p.user_id = t.user_id) "
                        + "ORDER BY t.reminder_at ASC LIMIT 100",
                (rs, row) -> new DueTask(rs.getLong("id"), rs.getLong("user_id"), rs.getString("title"),
                        rs.getObject("due_at", LocalDateTime.class), rs.getObject("start_at", LocalDateTime.class)),
                now);

        for (DueTask task : dueTasks) deliver(task);
    }

    private void deliver(DueTask task) {
        List<PushSubscription> subscriptions = jdbcTemplate.query(
                "SELECT id, endpoint, p256dh, auth_secret FROM push_subscriptions WHERE user_id = ?",
                (rs, row) -> new PushSubscription(rs.getLong("id"), rs.getString("endpoint"),
                        rs.getString("p256dh"), rs.getString("auth_secret")), task.userId());
        boolean delivered = false;
        String payload = notificationPayload(task);
        for (PushSubscription subscription : subscriptions) {
            try {
                int status = webPushService.send(subscription.endpoint(), subscription.p256dh(),
                        subscription.authSecret(), payload);
                if (status >= 200 && status < 300) delivered = true;
                if (status == 404 || status == 410) {
                    jdbcTemplate.update("DELETE FROM push_subscriptions WHERE id = ?", subscription.id());
                } else if (status >= 400) {
                    logger.warn("Web Push returned HTTP {} for subscription {}", status, subscription.id());
                }
            } catch (Exception exception) {
                logger.warn("Could not send Web Push for task {} to subscription {}", task.id(), subscription.id(), exception);
            }
        }
        if (delivered) {
            jdbcTemplate.update(
                    "UPDATE tasks SET reminder_sent_at = CURRENT_TIMESTAMP "
                            + "WHERE id = ? AND user_id = ? AND reminder_sent_at IS NULL",
                    task.id(), task.userId());
        }
    }

    private String notificationPayload(DueTask task) {
        try {
            LocalDateTime scheduledAt = task.dueAt() == null ? task.startAt() : task.dueAt();
            String timing = task.dueAt() == null ? "开始 " : "截止 ";
            String body = scheduledAt == null ? task.title() : task.title() + " · " + timing + scheduledAt;
            return jsonMapper.writeValueAsString(Map.of(
                    "title", "任务提醒", "body", body, "url", "/", "tag", "task-reminder-" + task.id()));
        } catch (JacksonException exception) {
            throw new IllegalStateException("无法生成提醒内容", exception);
        }
    }

    private record DueTask(long id, long userId, String title, LocalDateTime dueAt, LocalDateTime startAt) { }
    private record PushSubscription(long id, String endpoint, String p256dh, String authSecret) { }
}
