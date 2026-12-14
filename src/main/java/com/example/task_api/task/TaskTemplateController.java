package com.example.task_api.task;

import com.example.task_api.JwtUserId;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.sql.Types;
import java.util.Locale;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/templates")
@SuppressWarnings("SqlNoDataSourceInspection")
public class TaskTemplateController {

    private final JdbcTemplate jdbcTemplate;
    private final SimpleJdbcInsert insertTemplate;
    private final ObjectMapper objectMapper;

    public TaskTemplateController(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.insertTemplate = new SimpleJdbcInsert(jdbcTemplate)
                .withTableName("task_templates")
                .usingColumns("user_id", "name", "title", "description", "priority", "estimated_minutes",
                        "recurrence_rule", "project", "tags_json", "subtasks_json")
                .usingGeneratedKeyColumns("id")
                .withoutTableColumnMetaDataAccess();
    }

    @GetMapping
    public List<TaskTemplate> list(@AuthenticationPrincipal Jwt jwt) {
        return jdbcTemplate.query(
                "SELECT id, name, title, description, priority, estimated_minutes, recurrence_rule, "
                        + "project, tags_json, subtasks_json "
                        + "FROM task_templates WHERE user_id = ? ORDER BY name ASC, id DESC",
                this::mapTemplate,
                userId(jwt));
    }

    @PostMapping
    public ResponseEntity<TaskTemplate> create(
            @Valid @RequestBody CreateTaskTemplateRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        long userId = userId(jwt);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("user_id", userId)
                .addValue("name", request.name().trim())
                .addValue("title", request.title().trim())
                .addValue("description", request.description() == null ? "" : request.description().trim())
                .addValue("priority", request.priority() == null ? "MEDIUM" : request.priority().toUpperCase(Locale.ROOT))
                .addValue("estimated_minutes", request.estimatedMinutes() == null ? 30 : request.estimatedMinutes())
                .addValue("recurrence_rule", request.recurrenceRule(), Types.VARCHAR)
                .addValue("project", normalizeProject(request.project()), Types.VARCHAR)
                .addValue("tags_json", toJson(normalizeTags(request.tags())), Types.VARCHAR)
                .addValue("subtasks_json", toJson(normalizeSubtasks(request.subtasks())), Types.VARCHAR);
        long id = insertTemplate.executeAndReturnKey(parameters).longValue();
        TaskTemplate template = jdbcTemplate.queryForObject(
                "SELECT id, name, title, description, priority, estimated_minutes, recurrence_rule, "
                        + "project, tags_json, subtasks_json "
                        + "FROM task_templates WHERE id = ? AND user_id = ?",
                this::mapTemplate,
                id, userId);
        return ResponseEntity.created(URI.create("/api/templates/" + id)).body(template);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        int rows = jdbcTemplate.update("DELETE FROM task_templates WHERE id = ? AND user_id = ?", id, userId(jwt));
        return rows == 0 ? ResponseEntity.notFound().build() : ResponseEntity.noContent().build();
    }

    private long userId(Jwt jwt) {
        return JwtUserId.from(jwt);
    }

    private TaskTemplate mapTemplate(java.sql.ResultSet resultSet, int rowNumber) throws java.sql.SQLException {
        return new TaskTemplate(
                resultSet.getLong("id"), resultSet.getString("name"), resultSet.getString("title"),
                resultSet.getString("description"), resultSet.getString("priority"),
                resultSet.getInt("estimated_minutes"), resultSet.getString("recurrence_rule"),
                resultSet.getString("project"),
                fromJson(resultSet.getString("tags_json"), new TypeReference<>() {}, List.of()),
                fromJson(resultSet.getString("subtasks_json"), new TypeReference<>() {}, List.of()));
    }

    private List<String> normalizeTags(List<String> tags) {
        if (tags == null) return List.of();
        return tags.stream().filter(java.util.Objects::nonNull).map(String::trim)
                .filter(tag -> !tag.isBlank()).distinct().limit(12).toList();
    }

    private List<TaskSubtask> normalizeSubtasks(List<TaskSubtask> subtasks) {
        if (subtasks == null) return List.of();
        return subtasks.stream().filter(java.util.Objects::nonNull)
                .filter(item -> item.title() != null && !item.title().isBlank()).limit(40)
                .map(item -> new TaskSubtask(item.id() == null || item.id().isBlank()
                        ? java.util.UUID.randomUUID().toString() : item.id(), item.title().trim(), item.completed()))
                .toList();
    }

    private String normalizeProject(String project) {
        if (project == null || project.isBlank()) return null;
        String value = project.trim();
        return value.length() > 100 ? value.substring(0, 100) : value;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            throw new IllegalStateException("模板附加信息无法保存", exception);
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
}
