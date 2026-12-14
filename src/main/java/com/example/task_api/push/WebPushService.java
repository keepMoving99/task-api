package com.example.task_api.push;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.Security;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import nl.martijndwars.webpush.Encoding;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.apache.http.HttpHost;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.conn.ConnectTimeoutException;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class WebPushService {

    private static final Logger logger = LoggerFactory.getLogger(WebPushService.class);
    private final PushService pushService;
    private final int requestTimeoutMs;
    private final CloseableHttpClient client;
    private final ThreadPoolExecutor senders = new ThreadPoolExecutor(
            0, 6, 30, TimeUnit.SECONDS, new SynchronousQueue<>(), runnable -> {
                Thread thread = new Thread(runnable, "web-push-sender");
                thread.setDaemon(true);
                return thread;
            });

    public WebPushService(
            @Value("${app.push.vapid-public-key:}") String publicKey,
            @Value("${app.push.vapid-private-key:}") String privateKey,
            @Value("${app.push.vapid-subject:mailto:admin@keepmoving88.asia}") String subject,
            @Value("${app.push.request-timeout-ms:10000}") int requestTimeoutMs,
            @Value("${app.push.proxy-url:}") String proxyUrl) {
        if (requestTimeoutMs <= 0) throw new IllegalArgumentException("PUSH_REQUEST_TIMEOUT_MS must be positive");
        this.requestTimeoutMs = requestTimeoutMs;
        if (publicKey.isBlank() != privateKey.isBlank()) {
            throw new IllegalStateException("VAPID public and private keys must both be configured");
        }
        if (publicKey.isBlank()) {
            this.pushService = null;
            this.client = null;
        } else {
            if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
                Security.addProvider(new BouncyCastleProvider());
            }
            try {
                this.pushService = new PushService(publicKey, privateKey, subject);
            } catch (Exception exception) {
                throw new IllegalStateException("VAPID keys are invalid", exception);
            }
            HttpHost proxy = parseProxy(proxyUrl);
            RequestConfig config = RequestConfig.custom()
                    .setConnectTimeout(requestTimeoutMs)
                    .setConnectionRequestTimeout(requestTimeoutMs)
                    .setSocketTimeout(requestTimeoutMs)
                    .build();
            this.client = HttpClients.custom().useSystemProperties()
                    .setProxy(proxy)
                    .setDefaultRequestConfig(config)
                    .disableAutomaticRetries()
                    .disableRedirectHandling()
                    .disableCookieManagement()
                    .build();
            logger.info("Web Push enabled, transport={}, timeout={}ms",
                    proxy == null ? "JVM default" : "HTTP proxy", requestTimeoutMs);
        }
    }

    private static HttpHost parseProxy(String value) {
        if (value.isBlank()) return null;
        URI uri = URI.create(value.trim());
        if (!"http".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getPort() < 1 || uri.getPort() > 65535 || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || "/".equals(uri.getPath()))) {
            throw new IllegalArgumentException("PUSH_PROXY_URL must use http://host:port");
        }
        return new HttpHost(uri.getHost(), uri.getPort(), "http");
    }

    @PreDestroy
    void close() throws IOException {
        senders.shutdownNow();
        if (client != null) client.close();
    }

    public boolean isEnabled() {
        return pushService != null;
    }

    public int requestTimeoutMs() {
        return requestTimeoutMs;
    }

    public int send(String endpoint, String p256dh, String auth, String payload) throws Exception {
        if (pushService == null) return 503;
        Notification notification = new Notification(
                endpoint, p256dh, auth, payload.getBytes(StandardCharsets.UTF_8), 600);
        HttpPost request = pushService.preparePost(notification, Encoding.AES128GCM);
        // DNS resolution and the proxy handshake must both be inside the timed operation.
        Future<Integer> result = senders.submit(() ->
                client.execute(request, response -> response.getStatusLine().getStatusCode()));
        try {
            return result.get(requestTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof SocketTimeoutException || cause instanceof ConnectTimeoutException) {
                throw new TimeoutException("Web Push connection timed out");
            }
            if (cause instanceof Exception failure) throw failure;
            throw exception;
        } catch (TimeoutException | InterruptedException exception) {
            request.abort();
            result.cancel(true);
            if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
            throw exception;
        }
    }
}
