package com.example.task_api.push;

import java.security.Security;
import java.nio.charset.StandardCharsets;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.apache.http.HttpResponse;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class WebPushService {

    private final PushService pushService;

    public WebPushService(
            @Value("${app.push.vapid-public-key:}") String publicKey,
            @Value("${app.push.vapid-private-key:}") String privateKey,
            @Value("${app.push.vapid-subject:mailto:admin@keepmoving88.asia}") String subject) {
        if (publicKey.isBlank() != privateKey.isBlank()) {
            throw new IllegalStateException("VAPID public and private keys must both be configured");
        }
        if (publicKey.isBlank()) {
            this.pushService = null;
        } else {
            if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
                Security.addProvider(new BouncyCastleProvider());
            }
            try {
                this.pushService = new PushService(publicKey, privateKey, subject);
            } catch (Exception exception) {
                throw new IllegalStateException("VAPID keys are invalid", exception);
            }
        }
    }

    public boolean isEnabled() {
        return pushService != null;
    }

    public int send(String endpoint, String p256dh, String auth, String payload) throws Exception {
        if (pushService == null) return 503;
        Notification notification = new Notification(
                endpoint, p256dh, auth, payload.getBytes(StandardCharsets.UTF_8), 600);
        HttpResponse response = pushService.send(notification);
        return response.getStatusLine().getStatusCode();
    }
}
