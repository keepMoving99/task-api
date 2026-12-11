package com.example.task_api.task;

import com.example.task_api.JwtUserId;
import jakarta.validation.Valid;
import java.net.URI;
import java.sql.Types;
import java.util.List;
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

@RestController
@RequestMapping("/api/templates")
@SuppressWarnings("SqlNoDataSourceInspection")
public class TaskTemplateController {

    private final JdbcTemplate jdbcTemplate;
    private final SimpleJdbcInsert insertTemplate;

    public TaskTemplateController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.insertTemplate = new SimpleJdbcInsert(jdbcTemplate)
                .withTableName("task_templates")
                .usingColumns("user_id", "name", "title", "description", "priority", "estimated_minutes",
                        "recurrence_rule")
                .usingGeneratedKeyColumns("id")
                .withoutTableColumnMetaDataAccess();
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
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("user_id", userId)
                .addValue("name", request.name().trim())
                .addValue("title", request.title().trim())
                .addValue("description", request.description() == null ? "" : request.description().trim())
                .addValue("priority", request.priority() == null ? "MEDIUM" : request.priority().toUpperCase(Locale.ROOT))
                .addValue("estimated_minutes", request.estimatedMinutes() == null ? 30 : request.estimatedMinutes())
                .addValue("recurrence_rule", request.recurrenceRule(), Types.VARCHAR);
        long id = insertTemplate.executeAndReturnKey(parameters).longValue();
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
