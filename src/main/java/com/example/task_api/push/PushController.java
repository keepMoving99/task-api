package com.example.task_api.push;

import com.example.task_api.JwtUserId;
import jakarta.validation.Valid;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/push")
@SuppressWarnings("SqlNoDataSourceInspection")
public class PushController {

    private final JdbcTemplate jdbcTemplate;
    private final String vapidPublicKey;

    public PushController(JdbcTemplate jdbcTemplate,
                          @Value("${app.push.vapid-public-key:}") String vapidPublicKey) {
        this.jdbcTemplate = jdbcTemplate;
        this.vapidPublicKey = vapidPublicKey;
    }

    @GetMapping("/vapid-public-key")
    public Map<String, Object> vapidPublicKey() {
        return Map.of("enabled", !vapidPublicKey.isBlank(), "publicKey", vapidPublicKey);
    }

    @PostMapping("/subscriptions")
    @Transactional
    public void saveSubscription(@Valid @RequestBody PushSubscriptionRequest request,
                                 @AuthenticationPrincipal Jwt jwt) {
        validateEndpoint(request.endpoint());
        long userId = userId(jwt);
        String endpointHash = sha256(request.endpoint());
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM push_subscriptions WHERE endpoint_hash = ?", Integer.class, endpointHash);
        if (count != null && count > 0) {
            jdbcTemplate.update(
                    "UPDATE push_subscriptions SET user_id = ?, endpoint = ?, p256dh = ?, auth_secret = ? "
                            + "WHERE endpoint_hash = ?",
                    userId, request.endpoint(), request.keys().p256dh(), request.keys().auth(), endpointHash);
        } else {
            jdbcTemplate.update(
                    "INSERT INTO push_subscriptions (user_id, endpoint, endpoint_hash, p256dh, auth_secret) "
                            + "VALUES (?, ?, ?, ?, ?)",
                    userId, request.endpoint(), endpointHash, request.keys().p256dh(), request.keys().auth());
        }
    }

    @DeleteMapping("/subscriptions")
    public void deleteSubscription(@Valid @RequestBody DeletePushSubscriptionRequest request,
                                  @AuthenticationPrincipal Jwt jwt) {
        jdbcTemplate.update(
                "DELETE FROM push_subscriptions WHERE user_id = ? AND endpoint_hash = ?",
                userId(jwt), sha256(request.endpoint()));
    }

    private void validateEndpoint(String endpoint) {
        try {
            URI uri = URI.create(endpoint);
            String host = uri.getHost();
            boolean ipLiteral = host != null && (host.contains(":") || host.matches("\\d{1,3}(\\.\\d{1,3}){3}"));
            boolean private172 = host != null && host.matches("172\\.(1[6-9]|2[0-9]|3[01])\\..*");
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                    || ipLiteral || private172 || host.equalsIgnoreCase("localhost") || host.endsWith(".local")
                    || host.endsWith(".localhost") || host.endsWith(".internal")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "推送地址无效");
            }
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "推送地址无效");
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 不可用", exception);
        }
    }

    private long userId(Jwt jwt) {
        return JwtUserId.from(jwt);
    }
}
