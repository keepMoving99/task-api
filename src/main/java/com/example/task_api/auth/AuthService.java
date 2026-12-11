package com.example.task_api.auth;

import java.sql.PreparedStatement;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@SuppressWarnings("SqlNoDataSourceInspection")
public class AuthService {

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(JdbcTemplate jdbcTemplate, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public AuthResponse register(AuthRequest request) {
        String username = normalizeUsername(request.username());
        String passwordHash = passwordEncoder.encode(request.password());
        KeyHolder keyHolder = new GeneratedKeyHolder();

        try {
            jdbcTemplate.update(connection -> {
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO app_users (username, password_hash) VALUES (?, ?)",
                        new String[] {"id"}
                );
                statement.setString(1, username);
                statement.setString(2, passwordHash);
                return statement;
            }, keyHolder);
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名已被注册");
        }

        long userId = Objects.requireNonNull(keyHolder.getKey(), "数据库没有返回新用户编号").longValue();
        return new AuthResponse(jwtService.createToken(userId, username), username);
    }

    public AuthResponse login(AuthRequest request) {
        String username = normalizeUsername(request.username());
        List<AppUser> users = jdbcTemplate.query(
                "SELECT id, username, password_hash FROM app_users WHERE username = ?",
                (resultSet, rowNumber) -> new AppUser(
                        resultSet.getLong("id"),
                        resultSet.getString("username"),
                        resultSet.getString("password_hash")
                ),
                username
        );

        if (users.isEmpty() || !passwordEncoder.matches(request.password(), users.get(0).passwordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码错误");
        }

        AppUser user = users.get(0);
        return new AuthResponse(jwtService.createToken(user.id(), user.username()), user.username());
    }

    private String normalizeUsername(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }
}
