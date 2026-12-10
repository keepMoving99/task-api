package com.example.task_api;

import com.example.task_api.task.CreateTaskRequest;
import com.example.task_api.task.UpdateTaskCompletionRequest;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.net.URI;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.Locale;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private static final String TASK_COLUMNS = "id, title, description, completed, priority, "
            + "start_at, due_at, reminder_at, completed_at, created_at, updated_at";
    private static final Set<String> PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH");
    private static final org.springframework.jdbc.core.RowMapper<Task> TASK_MAPPER = (resultSet, rowNumber) ->
            new Task(
                    resultSet.getLong("id"),
                    resultSet.getString("title"),
                    resultSet.getString("description"),
                    resultSet.getBoolean("completed"),
                    resultSet.getString("priority"),
                    resultSet.getObject("start_at", LocalDateTime.class),
                    resultSet.getObject("due_at", LocalDateTime.class),
                    resultSet.getObject("reminder_at", LocalDateTime.class),
                    resultSet.getObject("completed_at", LocalDateTime.class),
                    resultSet.getObject("created_at", LocalDateTime.class),
                    resultSet.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;

    public TaskController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping
    public List<Task> listTasks(@AuthenticationPrincipal Jwt jwt) {
        return jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM tasks WHERE user_id = ? "
                        + "ORDER BY completed ASC, due_at IS NULL ASC, due_at ASC, id DESC",
                TASK_MAPPER,
                Long.parseLong(jwt.getClaimAsString("uid")));
    }

    @GetMapping("/reminders/due")
    public List<Task> dueReminders(@AuthenticationPrincipal Jwt jwt) {
        return jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM tasks WHERE user_id = ? AND completed = FALSE "
                        + "AND reminder_at IS NOT NULL AND reminder_at <= CURRENT_TIMESTAMP "
                        + "AND reminder_sent_at IS NULL ORDER BY reminder_at ASC",
                TASK_MAPPER,
                Long.parseLong(jwt.getClaimAsString("uid")));
    }

    @PostMapping
    public ResponseEntity<Task> createTask(
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        validateSchedule(request);
        long userId = Long.parseLong(jwt.getClaimAsString("uid"));
        String title = request.title().trim();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO tasks (title, description, priority, completed, start_at, due_at, reminder_at, user_id) "
                            + "VALUES (?, ?, ?, FALSE, ?, ?, ?, ?)",
                    new String[] {"id"});
            statement.setString(1, title);
            statement.setString(2, request.description() == null ? "" : request.description().trim());
            statement.setString(3, normalizePriority(request.priority()));
            statement.setObject(4, request.startAt());
            statement.setObject(5, request.dueAt());
            statement.setObject(6, request.reminderAt());
            statement.setLong(7, userId);
            return statement;
        }, keyHolder);

        long taskId = Objects.requireNonNull(keyHolder.getKey(), "数据库没有返回新任务编号").longValue();
        Task task = findTask(taskId, userId);
        return ResponseEntity.created(URI.create("/api/tasks/" + taskId)).body(task);
    }

    @PutMapping("/{id}")
    public ResponseEntity<Task> updateTask(
            @PathVariable Long id,
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        validateSchedule(request);
        long userId = Long.parseLong(jwt.getClaimAsString("uid"));
        Task existing = findTask(id, userId);
        if (existing == null) {
            return ResponseEntity.notFound().build();
        }

        jdbcTemplate.update(
                "UPDATE tasks SET title = ?, description = ?, priority = ?, start_at = ?, due_at = ?, "
                        + "reminder_at = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND user_id = ?",
                request.title().trim(),
                request.description() == null ? "" : request.description().trim(),
                normalizePriority(request.priority()),
                request.startAt(),
                request.dueAt(),
                request.reminderAt(),
                id,
                userId);
        if (!Objects.equals(existing.reminderAt(), request.reminderAt())) {
            jdbcTemplate.update("UPDATE tasks SET reminder_sent_at = NULL WHERE id = ? AND user_id = ?", id, userId);
        }
        return ResponseEntity.ok(findTask(id, userId));
    }

    @PatchMapping("/{id}/completion")
    public ResponseEntity<Task> updateCompletion(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTaskCompletionRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getClaimAsString("uid"));
        int changedRows = jdbcTemplate.update(
                "UPDATE tasks SET completed = ?, completed_at = CASE WHEN ? = TRUE "
                        + "THEN CURRENT_TIMESTAMP ELSE NULL END, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE id = ? AND user_id = ?",
                request.completed(),
                request.completed(),
                id,
                userId);
        return changedRows == 0
                ? ResponseEntity.notFound().build()
                : ResponseEntity.ok(findTask(id, userId));
    }

    @PostMapping("/{id}/reminder-delivered")
    public ResponseEntity<Void> markReminderDelivered(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt) {
        int updatedRows = jdbcTemplate.update(
                "UPDATE tasks SET reminder_sent_at = CURRENT_TIMESTAMP "
                        + "WHERE id = ? AND user_id = ? AND completed = FALSE "
                        + "AND reminder_at IS NOT NULL AND reminder_at <= CURRENT_TIMESTAMP "
                        + "AND reminder_sent_at IS NULL",
                id,
                Long.parseLong(jwt.getClaimAsString("uid")));
        return updatedRows == 0 ? ResponseEntity.notFound().build() : ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTask(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        int deletedRows = jdbcTemplate.update(
                "DELETE FROM tasks WHERE id = ? AND user_id = ?",
                id,
                Long.parseLong(jwt.getClaimAsString("uid")));
        return deletedRows == 0 ? ResponseEntity.notFound().build() : ResponseEntity.noContent().build();
    }

    private Task findTask(long taskId, long userId) {
        List<Task> tasks = jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM tasks WHERE id = ? AND user_id = ?",
                TASK_MAPPER,
                taskId,
                userId);
        return tasks.isEmpty() ? null : tasks.get(0);
    }

    private void validateSchedule(CreateTaskRequest request) {
        if (request.startAt() != null && request.dueAt() != null && request.startAt().isAfter(request.dueAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "开始时间不能晚于截止时间");
        }
        if (request.reminderAt() != null && request.dueAt() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设置提醒前请先设置截止时间");
        }
        if (request.reminderAt() != null && request.reminderAt().isAfter(request.dueAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "提醒时间不能晚于截止时间");
        }
    }

    private String normalizePriority(String priority) {
        String normalized = priority == null || priority.isBlank()
                ? "MEDIUM"
                : priority.trim().toUpperCase(Locale.ROOT);
        if (!PRIORITIES.contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "优先级不正确");
        }
        return normalized;
    }
}
