package com.example.task_api;

import com.example.task_api.task.CreateTaskRequest;
import com.example.task_api.task.TaskSubtask;
import com.example.task_api.task.UpdateTaskCompletionRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/tasks")
@SuppressWarnings("SqlNoDataSourceInspection")
public class TaskController {

    private static final String TASK_COLUMNS = "id, title, description, completed, priority, "
            + "start_at, started_at, due_at, reminder_at, planned_date, estimated_minutes, focus_rank, "
            + "recurrence_rule, recurrence_anchor_date, series_id, skipped, project, tags_json, subtasks_json, "
            + "completed_at, created_at, updated_at";
    private static final Set<String> PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH");
    private static final Set<String> RECURRENCE_RULES = Set.of(
            "DAILY", "WEEKDAYS", "WEEKLY", "BIWEEKLY", "MONTHLY", "YEARLY");
    private final JdbcTemplate jdbcTemplate;
    private final NamedParameterJdbcTemplate namedParameterJdbcTemplate;
    private final ObjectMapper objectMapper;
    private final ZoneId appZone;
    private final boolean webPushConfigured;

    public TaskController(JdbcTemplate jdbcTemplate,
                          ObjectMapper objectMapper,
                          @Value("${app.time-zone:Asia/Shanghai}") String timeZone,
                          @Value("${app.push.vapid-public-key:}") String vapidPublicKey) {
        this.jdbcTemplate = jdbcTemplate;
        this.namedParameterJdbcTemplate = new NamedParameterJdbcTemplate(jdbcTemplate);
        this.objectMapper = objectMapper;
        this.appZone = ZoneId.of(timeZone);
        this.webPushConfigured = !vapidPublicKey.isBlank();
    }

    @GetMapping
    public List<Task> listTasks(@AuthenticationPrincipal Jwt jwt) {
        return jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM tasks WHERE user_id = ? "
                        + "ORDER BY completed ASC, planned_date IS NULL ASC, planned_date ASC, "
                        + "due_at IS NULL ASC, due_at ASC, id DESC",
                taskMapper(),
                userId(jwt));
    }

    @GetMapping("/reminders/due")
    public List<Task> dueReminders(@AuthenticationPrincipal Jwt jwt) {
        LocalDateTime now = LocalDateTime.now(appZone);
        // Let the scheduler try first. A stored subscription alone does not mean delivery succeeded.
        LocalDateTime fallbackBefore = webPushConfigured ? now.minusSeconds(45) : now;
        return jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM tasks t WHERE t.user_id = ? AND t.completed = FALSE "
                        + "AND t.skipped = FALSE AND t.reminder_at IS NOT NULL "
                        + "AND t.reminder_at <= ? AND t.reminder_sent_at IS NULL "
                        + "AND (t.reminder_at <= ? OR NOT EXISTS "
                        + "(SELECT 1 FROM push_subscriptions p WHERE p.user_id = t.user_id)) "
                        + "ORDER BY t.reminder_at ASC",
                taskMapper(),
                userId(jwt),
                now, fallbackBefore);
    }

    @PostMapping
    @Transactional
    public ResponseEntity<Task> createTask(
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        validateRequest(request);
        long userId = userId(jwt);
        LocalDate anchorDate = request.recurrenceRule() == null ? null : scheduledDate(request);
        releaseFocusRank(userId, request.plannedDate(), request.focusRank(), null);

        KeyHolder keyHolder = new GeneratedKeyHolder();
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("title", request.title().trim())
                .addValue("description", request.description() == null ? "" : request.description().trim())
                .addValue("priority", normalizePriority(request.priority()))
                .addValue("startAt", request.startAt())
                .addValue("dueAt", request.dueAt())
                .addValue("reminderAt", request.reminderAt())
                .addValue("plannedDate", request.plannedDate())
                .addValue("estimatedMinutes", estimatedMinutes(request))
                .addValue("focusRank", request.focusRank())
                .addValue("recurrenceRule", request.recurrenceRule())
                .addValue("project", normalizeProject(request.project()))
                .addValue("tagsJson", toJson(normalizeTags(request.tags())))
                .addValue("subtasksJson", toJson(normalizeSubtasks(request.subtasks())))
                .addValue("recurrenceAnchorDate", anchorDate)
                .addValue("userId", userId);
        namedParameterJdbcTemplate.update(
                "INSERT INTO tasks (title, description, priority, completed, start_at, due_at, reminder_at, "
                        + "planned_date, estimated_minutes, focus_rank, recurrence_rule, recurrence_anchor_date, "
                        + "project, tags_json, subtasks_json, user_id) "
                        + "VALUES (:title, :description, :priority, FALSE, :startAt, :dueAt, :reminderAt, "
                        + ":plannedDate, :estimatedMinutes, :focusRank, :recurrenceRule, :recurrenceAnchorDate, "
                        + ":project, :tagsJson, :subtasksJson, :userId)",
                parameters,
                keyHolder,
                new String[] {"id"});

        long taskId = Objects.requireNonNull(keyHolder.getKey(), "数据库没有返回新任务编号").longValue();
        if (request.recurrenceRule() != null) {
            jdbcTemplate.update("UPDATE tasks SET series_id = ? WHERE id = ? AND user_id = ?", taskId, taskId, userId);
        }
        Task task = findTask(taskId, userId);
        return ResponseEntity.created(URI.create("/api/tasks/" + taskId)).body(task);
    }

    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<Task> updateTask(
            @PathVariable Long id,
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        validateRequest(request);
        long userId = userId(jwt);
        Task existing = findTask(id, userId);
        if (existing == null) return ResponseEntity.notFound().build();

        releaseFocusRank(userId, request.plannedDate(), request.focusRank(), id);
        String recurrenceRule = request.recurrenceRule();
        Long seriesId = null;
        LocalDate anchorDate = null;
        if (recurrenceRule != null) {
            seriesId = existing.seriesId() == null ? id : existing.seriesId();
            anchorDate = existing.recurrenceRule() != null && existing.recurrenceAnchorDate() != null
                    ? existing.recurrenceAnchorDate()
                    : scheduledDate(request);
        }

        jdbcTemplate.update(
                "UPDATE tasks SET title = ?, description = ?, priority = ?, start_at = ?, due_at = ?, reminder_at = ?, "
                        + "planned_date = ?, estimated_minutes = ?, focus_rank = ?, recurrence_rule = ?, "
                        + "recurrence_anchor_date = ?, series_id = ?, project = ?, tags_json = ?, subtasks_json = ?, "
                        + "updated_at = CURRENT_TIMESTAMP "
                        + "WHERE id = ? AND user_id = ?",
                request.title().trim(),
                request.description() == null ? "" : request.description().trim(),
                normalizePriority(request.priority()),
                request.startAt(),
                request.dueAt(),
                request.reminderAt(),
                request.plannedDate(),
                estimatedMinutes(request),
                request.focusRank(),
                recurrenceRule,
                anchorDate,
                seriesId,
                normalizeProject(request.project()),
                toJson(normalizeTags(request.tags())),
                toJson(normalizeSubtasks(request.subtasks())),
                id,
                userId);
        if (!Objects.equals(existing.reminderAt(), request.reminderAt())
                || !Objects.equals(existing.dueAt(), request.dueAt())) {
            jdbcTemplate.update("UPDATE tasks SET reminder_sent_at = NULL WHERE id = ? AND user_id = ?", id, userId);
        }
        if (!Objects.equals(existing.startAt(), request.startAt())) {
            jdbcTemplate.update("UPDATE tasks SET started_at = NULL WHERE id = ? AND user_id = ?", id, userId);
        }
        return ResponseEntity.ok(findTask(id, userId));
    }

    @PatchMapping("/{id}/completion")
    @Transactional
    public ResponseEntity<Task> updateCompletion(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTaskCompletionRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        long userId = userId(jwt);
        Task task = findTaskForUpdate(id, userId);
        if (task == null) return ResponseEntity.notFound().build();

        if (request.completed()) {
            if (!task.completed() || task.skipped()) {
                jdbcTemplate.update(
                        "UPDATE tasks SET completed = TRUE, skipped = FALSE, completed_at = CURRENT_TIMESTAMP, "
                                + "updated_at = CURRENT_TIMESTAMP WHERE id = ? AND user_id = ?",
                        id, userId);
            }
            createNextOccurrence(task, userId);
        } else {
            jdbcTemplate.update(
                    "UPDATE tasks SET completed = FALSE, skipped = FALSE, completed_at = NULL, "
                            + "updated_at = CURRENT_TIMESTAMP WHERE id = ? AND user_id = ?",
                    id, userId);
        }
        return ResponseEntity.ok(findTask(id, userId));
    }

    @PostMapping("/{id}/skip")
    @Transactional
    public ResponseEntity<Task> skipOccurrence(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        long userId = userId(jwt);
        Task task = findTaskForUpdate(id, userId);
        if (task == null) return ResponseEntity.notFound().build();
        if (!task.completed() && task.recurrenceRule() != null) {
            jdbcTemplate.update(
                    "UPDATE tasks SET completed = TRUE, skipped = TRUE, completed_at = NULL, "
                            + "updated_at = CURRENT_TIMESTAMP WHERE id = ? AND user_id = ?",
                    id, userId);
            createNextOccurrence(task, userId);
        }
        return ResponseEntity.ok(findTask(id, userId));
    }

    @PostMapping("/{id}/reminder-delivered")
    public ResponseEntity<Void> markReminderDelivered(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt) {
        LocalDateTime now = LocalDateTime.now(appZone);
        int updatedRows = jdbcTemplate.update(
                "UPDATE tasks SET reminder_sent_at = CURRENT_TIMESTAMP "
                        + "WHERE id = ? AND user_id = ? AND completed = FALSE AND skipped = FALSE "
                        + "AND reminder_at IS NOT NULL AND reminder_at <= ? "
                        + "AND reminder_sent_at IS NULL",
                id,
                userId(jwt),
                now);
        return updatedRows == 0 ? ResponseEntity.notFound().build() : ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTask(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        int deletedRows = jdbcTemplate.update(
                "DELETE FROM tasks WHERE id = ? AND user_id = ?",
                id,
                userId(jwt));
        return deletedRows == 0 ? ResponseEntity.notFound().build() : ResponseEntity.noContent().build();
    }

    private void createNextOccurrence(Task task, long userId) {
        if (task.recurrenceRule() == null || task.seriesId() == null) return;
        LocalDate currentDate = scheduledDate(task);
        LocalDate anchorDate = task.recurrenceAnchorDate() == null ? currentDate : task.recurrenceAnchorDate();
        if (currentDate == null) return;
        LocalDate nextDate = nextOccurrenceDate(currentDate, task.recurrenceRule(), anchorDate);

        List<Task> occurrences = jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM tasks WHERE user_id = ? AND series_id = ?",
                taskMapper(),
                userId,
                task.seriesId());
        boolean alreadyExists = occurrences.stream().anyMatch(item -> {
            if (Objects.equals(item.id(), task.id())) return false;
            LocalDate itemDate = scheduledDate(item);
            return itemDate != null && itemDate.isAfter(currentDate);
        });
        if (alreadyExists) return;

        LocalDateTime startAt = shiftToDate(task.startAt(), currentDate, nextDate);
        LocalDateTime dueAt = shiftToDate(task.dueAt(), currentDate, nextDate);
        LocalDateTime reminderAt;
        if (task.reminderAt() == null) {
            reminderAt = null;
        } else if (task.dueAt() != null) {
            reminderAt = dueAt.minusSeconds(
                    java.time.Duration.between(task.reminderAt(), task.dueAt()).getSeconds());
        } else {
            reminderAt = shiftToDate(task.reminderAt(), currentDate, nextDate);
        }
        List<TaskSubtask> nextSubtasks = task.subtasks().stream()
                .map(item -> new TaskSubtask(item.id(), item.title(), false))
                .toList();
        jdbcTemplate.update(
                "INSERT INTO tasks (title, description, priority, completed, start_at, due_at, reminder_at, "
                        + "planned_date, estimated_minutes, recurrence_rule, recurrence_anchor_date, series_id, "
                        + "project, tags_json, subtasks_json, user_id) "
                        + "VALUES (?, ?, ?, FALSE, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                task.title(), task.description(), task.priority(), startAt, dueAt, reminderAt,
                task.plannedDate() == null ? null : nextDate, task.estimatedMinutes(), task.recurrenceRule(),
                anchorDate, task.seriesId(), task.project(), toJson(task.tags()), toJson(nextSubtasks), userId);
    }

    private LocalDate nextOccurrenceDate(LocalDate current, String rule, LocalDate anchor) {
        LocalDate next = advance(current, rule, anchor);
        LocalDate today = LocalDate.now(appZone);
        for (int attempt = 0; !next.isAfter(today) && attempt < 1000; attempt++) {
            next = advance(next, rule, anchor);
        }
        return next;
    }

    private LocalDate advance(LocalDate current, String rule, LocalDate anchor) {
        return switch (rule) {
            case "DAILY" -> current.plusDays(1);
            case "WEEKDAYS" -> {
                LocalDate candidate = current.plusDays(1);
                while (candidate.getDayOfWeek() == DayOfWeek.SATURDAY || candidate.getDayOfWeek() == DayOfWeek.SUNDAY) {
                    candidate = candidate.plusDays(1);
                }
                yield candidate;
            }
            case "WEEKLY" -> current.plusWeeks(1);
            case "BIWEEKLY" -> current.plusWeeks(2);
            case "MONTHLY" -> {
                YearMonth month = YearMonth.from(current).plusMonths(1);
                yield month.atDay(Math.min(anchor.getDayOfMonth(), month.lengthOfMonth()));
            }
            case "YEARLY" -> {
                int year = current.getYear() + 1;
                YearMonth month = YearMonth.of(year, anchor.getMonth());
                yield month.atDay(Math.min(anchor.getDayOfMonth(), month.lengthOfMonth()));
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "重复规则不正确");
        };
    }

    private LocalDateTime shiftToDate(LocalDateTime value, LocalDate fromDate, LocalDate toDate) {
        return value == null ? null : value.plusDays(java.time.temporal.ChronoUnit.DAYS.between(fromDate, toDate));
    }

    private void validateRequest(CreateTaskRequest request) {
        if (request.startAt() != null && request.dueAt() != null && request.startAt().isAfter(request.dueAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "开始时间不能晚于截止时间");
        }
        LocalDateTime reminderBoundary = request.dueAt() != null ? request.dueAt() : request.startAt();
        if (request.reminderAt() != null && reminderBoundary == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设置提醒前请先设置开始时间或截止时间");
        }
        if (request.reminderAt() != null && request.reminderAt().isAfter(reminderBoundary)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "提醒时间不能晚于任务时间");
        }
        if (request.focusRank() != null && request.plannedDate() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设置今日重点前请先设置计划日期");
        }
        if (request.recurrenceRule() != null && !RECURRENCE_RULES.contains(request.recurrenceRule())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "重复规则不正确");
        }
        if (request.recurrenceRule() != null && scheduledDate(request) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "重复任务需要设置计划日期或时间");
        }
    }

    private LocalDate scheduledDate(CreateTaskRequest request) {
        if (request.plannedDate() != null) return request.plannedDate();
        if (request.dueAt() != null) return request.dueAt().toLocalDate();
        return request.startAt() == null ? null : request.startAt().toLocalDate();
    }

    private LocalDate scheduledDate(Task task) {
        if (task.plannedDate() != null) return task.plannedDate();
        if (task.dueAt() != null) return task.dueAt().toLocalDate();
        return task.startAt() == null ? null : task.startAt().toLocalDate();
    }

    private void releaseFocusRank(long userId, LocalDate plannedDate, Integer focusRank, Long exceptTaskId) {
        if (focusRank == null || plannedDate == null) return;
        if (exceptTaskId == null) {
            jdbcTemplate.update(
                    "UPDATE tasks SET focus_rank = NULL WHERE user_id = ? AND planned_date = ? AND focus_rank = ?",
                    userId, plannedDate, focusRank);
        } else {
            jdbcTemplate.update(
                    "UPDATE tasks SET focus_rank = NULL WHERE user_id = ? AND planned_date = ? "
                            + "AND focus_rank = ? AND id <> ?",
                    userId, plannedDate, focusRank, exceptTaskId);
        }
    }

    private int estimatedMinutes(CreateTaskRequest request) {
        return request.estimatedMinutes() == null ? 30 : request.estimatedMinutes();
    }

    private RowMapper<Task> taskMapper() {
        return (resultSet, rowNumber) -> new Task(
                resultSet.getLong("id"),
                resultSet.getString("title"),
                resultSet.getString("description"),
                resultSet.getBoolean("completed"),
                resultSet.getString("priority"),
                resultSet.getObject("start_at", LocalDateTime.class),
                resultSet.getObject("started_at", LocalDateTime.class),
                resultSet.getObject("due_at", LocalDateTime.class),
                resultSet.getObject("reminder_at", LocalDateTime.class),
                resultSet.getObject("planned_date", LocalDate.class),
                resultSet.getInt("estimated_minutes"),
                resultSet.getObject("focus_rank", Integer.class),
                resultSet.getString("recurrence_rule"),
                resultSet.getObject("recurrence_anchor_date", LocalDate.class),
                (Long) resultSet.getObject("series_id"),
                resultSet.getBoolean("skipped"),
                resultSet.getString("project"),
                fromJson(resultSet.getString("tags_json"), new TypeReference<>() {}, List.of()),
                fromJson(resultSet.getString("subtasks_json"), new TypeReference<>() {}, List.of()),
                resultSet.getObject("completed_at", LocalDateTime.class),
                resultSet.getObject("created_at", LocalDateTime.class),
                resultSet.getObject("updated_at", LocalDateTime.class));
    }

    private List<String> normalizeTags(List<String> tags) {
        if (tags == null) return List.of();
        return tags.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(tag -> !tag.isBlank())
                .distinct()
                .limit(12)
                .toList();
    }

    private List<TaskSubtask> normalizeSubtasks(List<TaskSubtask> subtasks) {
        if (subtasks == null) return List.of();
        return subtasks.stream()
                .filter(Objects::nonNull)
                .filter(item -> item.title() != null && !item.title().isBlank())
                .limit(40)
                .map(item -> new TaskSubtask(
                        item.id() == null || item.id().isBlank() ? UUID.randomUUID().toString() : item.id(),
                        item.title().trim(),
                        item.completed()))
                .toList();
    }

    private String normalizeProject(String project) {
        if (project == null || project.isBlank()) return null;
        String normalized = project.trim();
        return normalized.length() > 100 ? normalized.substring(0, 100) : normalized;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            throw new IllegalStateException("任务附加信息无法保存", exception);
        }
    }

    private <T> T fromJson(String value, TypeReference<T> type, T fallback) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return objectMapper.readValue(value, type);
        } catch (JacksonException exception) {
            return fallback;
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

    private long userId(Jwt jwt) {
        return JwtUserId.from(jwt);
    }

    private Task findTask(long taskId, long userId) {
        List<Task> tasks = jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM tasks WHERE id = ? AND user_id = ?",
                taskMapper(),
                taskId,
                userId);
        return tasks.isEmpty() ? null : tasks.get(0);
    }

    private Task findTaskForUpdate(long taskId, long userId) {
        List<Task> tasks = jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM tasks WHERE id = ? AND user_id = ? FOR UPDATE",
                taskMapper(),
                taskId,
                userId);
        return tasks.isEmpty() ? null : tasks.get(0);
    }
}
