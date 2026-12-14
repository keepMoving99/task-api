package com.example.task_api.push;

import com.example.task_api.JwtUserId;
import jakarta.validation.Valid;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

    private static final Logger logger = LoggerFactory.getLogger(PushController.class);
    private final JdbcTemplate jdbcTemplate;
    private final WebPushService webPushService;
    private final String vapidPublicKey;

    public PushController(JdbcTemplate jdbcTemplate, WebPushService webPushService,
                          @Value("${app.push.vapid-public-key:}") String vapidPublicKey) {
        this.jdbcTemplate = jdbcTemplate;
        this.webPushService = webPushService;
        this.vapidPublicKey = vapidPublicKey;
    }

    @GetMapping("/vapid-public-key")
    public Map<String, Object> vapidPublicKey() {
        return Map.of("enabled", webPushService.isEnabled(), "publicKey", vapidPublicKey,
                "requestTimeoutMs", webPushService.requestTimeoutMs());
    }

    @PostMapping("/test")
    public ResponseEntity<Void> sendTestNotification(@Valid @RequestBody PushTestRequest request,
                                                       @AuthenticationPrincipal Jwt jwt) {
        if (!webPushService.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "后台推送未配置");
        }

        String endpoint = request.endpoint();
        validateEndpoint(endpoint);
        long userId = userId(jwt);
        List<PushSubscriptionTarget> subscriptions = jdbcTemplate.query(
                "SELECT id, endpoint, p256dh, auth_secret FROM push_subscriptions "
                        + "WHERE user_id = ? AND endpoint_hash = ?",
                (rs, row) -> new PushSubscriptionTarget(rs.getLong("id"), rs.getString("endpoint"),
                        rs.getString("p256dh"), rs.getString("auth_secret")),
                userId, sha256(endpoint));
        if (subscriptions.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "当前浏览器没有有效的后台提醒订阅，请重新开启后台提醒");
        }

        PushSubscriptionTarget subscription = subscriptions.get(0);
        UUID testId = request.testId() == null ? UUID.randomUUID() : request.testId();
        String payload = "{\"title\":\"后台提醒测试\",\"body\":\"当前浏览器已收到测试推送\","
                + "\"url\":\"/\",\"tag\":\"task-reminder-test\",\"testId\":\"" + testId + "\"}";
        int status;
        try {
            status = webPushService.send(subscription.endpoint(), subscription.p256dh(),
                    subscription.authSecret(), payload);
        } catch (TimeoutException exception) {
            logger.warn("Test Web Push timed out for subscription {}", subscription.id());
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,
                    "推送服务连接超时，请检查后端网络和推送代理");
        } catch (ConnectException | UnknownHostException exception) {
            logger.warn("Web Push connection failed for subscription {} ({})", subscription.id(),
                    exception.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "无法连接推送服务，请检查后端网络和代理端口");
        } catch (RejectedExecutionException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "推送繁忙，请稍后重试");
        } catch (Exception exception) {
            logger.warn("Test Web Push failed for subscription {} ({})", subscription.id(),
                    exception.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "测试推送失败，请检查后端网络和配置");
        }
        if (status >= 200 && status < 300) return ResponseEntity.noContent().build();
        if (status == 404 || status == 410) {
            jdbcTemplate.update("DELETE FROM push_subscriptions WHERE id = ?", subscription.id());
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "浏览器推送订阅已失效，请先关闭再重新开启后台提醒");
        }
        logger.warn("Test Web Push returned HTTP {} for subscription {}", status, subscription.id());
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "测试推送未被推送服务接受，请检查后端配置和日志");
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

    private record PushSubscriptionTarget(long id, String endpoint, String p256dh, String authSecret) { }
}
