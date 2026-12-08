package com.example.task_api;

import com.example.task_api.task.CreateTaskRequest;
import com.example.task_api.task.UpdateTaskCompletionRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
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

@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final JdbcTemplate jdbcTemplate;

    public TaskController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping
    public List<Task> listTasks(@AuthenticationPrincipal Jwt jwt) {
        return jdbcTemplate.query(
                "SELECT id, title, completed FROM tasks WHERE user_id = ? ORDER BY id DESC",
                (resultSet, rowNumber) -> new Task(
                        resultSet.getLong("id"),
                        resultSet.getString("title"),
                        resultSet.getBoolean("completed")
                ),
                Long.parseLong(jwt.getClaimAsString("uid"))
        );
    }

    @PostMapping
    public ResponseEntity<Task> createTask(
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        String title = request.title().trim();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO tasks (title, completed, user_id) VALUES (?, FALSE, ?)",
                    Statement.RETURN_GENERATED_KEYS
            );
            statement.setString(1, title);
            statement.setLong(2, Long.parseLong(jwt.getClaimAsString("uid")));
            return statement;
        }, keyHolder);

        long taskId = Objects.requireNonNull(keyHolder.getKey(), "数据库没有返回新任务编号").longValue();
        Task task = new Task(taskId, title, false);
        return ResponseEntity.created(URI.create("/api/tasks/" + taskId)).body(task);
    }

    @PatchMapping("/{id}/completion")
    public ResponseEntity<Void> updateCompletion(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTaskCompletionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        int changedRows = jdbcTemplate.update(
                "UPDATE tasks SET completed = ? WHERE id = ? AND user_id = ?",
                request.completed(),
                id,
                Long.parseLong(jwt.getClaimAsString("uid"))
        );
        return changedRows == 0 ? ResponseEntity.notFound().build() : ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTask(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        int deletedRows = jdbcTemplate.update(
                "DELETE FROM tasks WHERE id = ? AND user_id = ?",
                id,
                Long.parseLong(jwt.getClaimAsString("uid"))
        );
        return deletedRows == 0 ? ResponseEntity.notFound().build() : ResponseEntity.noContent().build();
    }
}