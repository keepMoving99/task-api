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
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

@Service
public class WebPushService {

    private static final Logger logger = LoggerFactory.getLogger(WebPushService.class);
    private final String subject;
    private final String proxyUrl;
    private final VapidKeyStore vapidKeyStore;
    private final int requestTimeoutMs;
    private volatile PushService pushService;
    private volatile CloseableHttpClient client;
    private volatile String publicKey = "";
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
            @Value("${app.push.proxy-url:}") String proxyUrl,
            VapidKeyStore vapidKeyStore) {
        if (requestTimeoutMs <= 0) throw new IllegalArgumentException("PUSH_REQUEST_TIMEOUT_MS must be positive");
        this.requestTimeoutMs = requestTimeoutMs;
        if (publicKey.isBlank() != privateKey.isBlank()) {
            throw new IllegalStateException("VAPID public and private keys must both be configured");
        }
        this.subject = subject;
        this.proxyUrl = proxyUrl;
        this.vapidKeyStore = vapidKeyStore;
        if (!publicKey.isBlank()) activate(publicKey, privateKey);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initializeGeneratedKeys() {
        if (isEnabled()) return;
        try {
            VapidKeyStore.VapidKeys keys = vapidKeyStore.loadOrCreate();
            activate(keys.publicKey(), keys.privateKey());
        } catch (Exception exception) {
            logger.error("Web Push could not be initialized from the persistent key store", exception);
        }
    }

    private synchronized void activate(String publicKey, String privateKey) {
        if (pushService != null) return;
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        try {
            PushService configuredPushService = new PushService(publicKey, privateKey, subject);
            HttpHost proxy = parseProxy(proxyUrl);
            RequestConfig config = RequestConfig.custom()
                    .setConnectTimeout(requestTimeoutMs)
                    .setConnectionRequestTimeout(requestTimeoutMs)
                    .setSocketTimeout(requestTimeoutMs)
                    .build();
            CloseableHttpClient configuredClient = HttpClients.custom().useSystemProperties()
                    .setProxy(proxy)
                    .setDefaultRequestConfig(config)
                    .disableAutomaticRetries()
                    .disableRedirectHandling()
                    .disableCookieManagement()
                    .build();
            this.publicKey = publicKey;
            this.client = configuredClient;
            this.pushService = configuredPushService;
            logger.info("Web Push enabled, transport={}, timeout={}ms",
                    proxy == null ? "JVM default" : "HTTP proxy", requestTimeoutMs);
        } catch (Exception exception) {
            throw new IllegalStateException("VAPID keys are invalid or push transport is unavailable", exception);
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
        CloseableHttpClient activeClient = client;
        if (activeClient != null) activeClient.close();
    }

    public boolean isEnabled() {
        return pushService != null;
    }

    public String publicKey() {
        return publicKey;
    }

    public int requestTimeoutMs() {
        return requestTimeoutMs;
    }

    public int send(String endpoint, String p256dh, String auth, String payload) throws Exception {
        PushService activePushService = pushService;
        CloseableHttpClient activeClient = client;
        if (activePushService == null || activeClient == null) return 503;
        Notification notification = new Notification(
                endpoint, p256dh, auth, payload.getBytes(StandardCharsets.UTF_8), 600);
        HttpPost request = activePushService.preparePost(notification, Encoding.AES128GCM);
        // DNS resolution and the proxy handshake must both be inside the timed operation.
        Future<Integer> result = senders.submit(() ->
                activeClient.execute(request, response -> response.getStatusLine().getStatusCode()));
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
