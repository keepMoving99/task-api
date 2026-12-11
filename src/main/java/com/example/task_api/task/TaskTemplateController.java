package com.example.task_api.task;

import com.example.task_api.JwtUserId;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/templates")
public class TaskTemplateController {

    private final JdbcTemplate jdbcTemplate;

    public TaskTemplateController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping
    public List<TaskTemplate> list(@AuthenticationPrincipal Jwt jwt) {
        return jdbcTemplate.query(
                "SELECT id, name, title, description, priority, estimated_minutes, recurrence_rule "
                        + "FROM task_templates WHERE user_id = ? ORDER BY name ASC, id DESC",
                (rs, row) -> new TaskTemplate(rs.getLong("id"), rs.getString("name"), rs.getString("title"),
                        rs.getString("description"), rs.getString("priority"), rs.getInt("estimated_minutes"),
                        rs.getString("recurrence_rule")),
                userId(jwt));
    }

    @PostMapping
    public ResponseEntity<TaskTemplate> create(
            @Valid @RequestBody CreateTaskTemplateRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        long userId = userId(jwt);
        var keyHolder = new org.springframework.jdbc.support.GeneratedKeyHolder();
        // SQL is constant; request values are bound through PreparedStatement parameters below.
        //noinspection SqlSourceToSinkFlow
        jdbcTemplate.update(connection -> {
            var statement = connection.prepareStatement(
                    "INSERT INTO task_templates (user_id, name, title, description, priority, estimated_minutes, recurrence_rule) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)", new String[] {"id"});
            statement.setLong(1, userId);
            statement.setString(2, request.name().trim());
            statement.setString(3, request.title().trim());
            statement.setString(4, request.description() == null ? "" : request.description().trim());
            statement.setString(5, request.priority() == null ? "MEDIUM" : request.priority().toUpperCase(Locale.ROOT));
            statement.setInt(6, request.estimatedMinutes() == null ? 30 : request.estimatedMinutes());
            statement.setString(7, request.recurrenceRule());
            return statement;
        }, keyHolder);
        long id = Objects.requireNonNull(keyHolder.getKey(), "数据库没有返回新模板编号").longValue();
        TaskTemplate template = jdbcTemplate.queryForObject(
                "SELECT id, name, title, description, priority, estimated_minutes, recurrence_rule "
                        + "FROM task_templates WHERE id = ? AND user_id = ?",
                (rs, row) -> new TaskTemplate(rs.getLong("id"), rs.getString("name"), rs.getString("title"),
                        rs.getString("description"), rs.getString("priority"), rs.getInt("estimated_minutes"),
                        rs.getString("recurrence_rule")),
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
}
