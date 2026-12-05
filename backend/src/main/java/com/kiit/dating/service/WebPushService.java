package com.kiit.dating.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiit.dating.entity.AppSettings;
import com.kiit.dating.entity.PushSubscription;
import com.kiit.dating.entity.User;
import com.kiit.dating.repository.AppSettingsRepository;
import com.kiit.dating.repository.PushSubscriptionRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.apache.http.HttpResponse;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.interfaces.ECPrivateKey;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECNamedCurveParameterSpec;
import org.bouncycastle.util.BigIntegers;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Security;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
@RequiredArgsConstructor
@Slf4j
public class WebPushService {

    private final PushSubscriptionRepository subscriptionRepository;
    private final AdminSettingsService adminSettingsService;
    private final AppSettingsRepository appSettingsRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ExecutorService pushExecutor = Executors.newFixedThreadPool(2);

    @Value("${VAPID_PUBLIC_KEY:}")
    private String envPublicKey;

    @Value("${VAPID_PRIVATE_KEY:}")
    private String envPrivateKey;

    private volatile PushService pushService;
    private volatile String activePublicKey;

    @PostConstruct
    public void init() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        try {
            ensureInitialized();
        } catch (Exception e) {
            log.warn("Deferred VAPID initialization: {}", e.getMessage());
        }
    }

    private synchronized void ensureInitialized() throws Exception {
        if (pushService != null && activePublicKey != null) {
            return;
        }

        String pub = null;
        String priv = null;

        if (envPublicKey != null && !envPublicKey.isBlank() && envPrivateKey != null && !envPrivateKey.isBlank()) {
            pub = envPublicKey.trim();
            priv = envPrivateKey.trim();
        } else {
            AppSettings settings = adminSettingsService.getSettings();
            if (settings.getVapidPublicKey() != null && !settings.getVapidPublicKey().isBlank()
                    && settings.getVapidPrivateKey() != null && !settings.getVapidPrivateKey().isBlank()) {
                pub = settings.getVapidPublicKey();
                priv = settings.getVapidPrivateKey();
            } else {
                ECNamedCurveParameterSpec spec = ECNamedCurveTable.getParameterSpec("prime256v1");
                KeyPairGenerator keyGen = KeyPairGenerator.getInstance("ECDH", BouncyCastleProvider.PROVIDER_NAME);
                keyGen.initialize(spec, new SecureRandom());
                KeyPair pair = keyGen.generateKeyPair();

                ECPublicKey ecPub = (ECPublicKey) pair.getPublic();
                ECPrivateKey ecPriv = (ECPrivateKey) pair.getPrivate();

                byte[] rawPub = ecPub.getQ().getEncoded(false);
                byte[] rawPriv = BigIntegers.asUnsignedByteArray(32, ecPriv.getD());

                pub = Base64.getUrlEncoder().withoutPadding().encodeToString(rawPub);
                priv = Base64.getUrlEncoder().withoutPadding().encodeToString(rawPriv);

                settings.setVapidPublicKey(pub);
                settings.setVapidPrivateKey(priv);
                appSettingsRepository.save(settings);
                log.info("🔔 Generated and persisted new VAPID keypair for browser push notifications");
            }
        }

        this.activePublicKey = pub;
        this.pushService = new PushService(pub, priv, "mailto:support@kiitconnects.app");
    }

    public String getPublicKey() {
        try {
            ensureInitialized();
        } catch (Exception e) {
            log.error("Failed to load VAPID public key: {}", e.getMessage());
        }
        return activePublicKey;
    }

    @Transactional
    public void subscribe(User user, String endpoint, String p256dh, String auth) {
        if (user == null || endpoint == null || endpoint.isBlank() || p256dh == null || auth == null) {
            throw new IllegalArgumentException("Invalid push subscription data");
        }
        PushSubscription sub = subscriptionRepository.findByUserIdAndEndpoint(user.getId(), endpoint)
                .orElseGet(() -> PushSubscription.builder()
                        .user(user)
                        .endpoint(endpoint)
                        .build());
        sub.setP256dh(p256dh);
        sub.setAuth(auth);
        subscriptionRepository.save(sub);
    }

    @Transactional
    public void unsubscribe(User user, String endpoint) {
        if (user == null || endpoint == null || endpoint.isBlank()) return;
        subscriptionRepository.deleteByUserIdAndEndpoint(user.getId(), endpoint);
    }

    public void sendNotificationToUser(Long userId, String title, String body, String url, String tag) {
        if (userId == null) return;
        pushExecutor.submit(() -> {
            try {
                ensureInitialized();
                if (pushService == null) return;

                List<PushSubscription> subs = subscriptionRepository.findByUserId(userId);
                if (subs.isEmpty()) return;

                String payloadJson = objectMapper.writeValueAsString(Map.of(
                        "title", title != null ? title : "KIIT Connects",
                        "body", body != null ? body : "You have a new notification",
                        "url", url != null ? url : "/matches",
                        "tag", tag != null ? tag : "kiit-connects"
                ));

                for (PushSubscription sub : subs) {
                    try {
                        Notification notification = new Notification(
                                sub.getEndpoint(),
                                sub.getP256dh(),
                                sub.getAuth(),
                                payloadJson.getBytes(StandardCharsets.UTF_8)
                        );
                        HttpResponse response = pushService.send(notification);
                        int status = response.getStatusLine().getStatusCode();
                        if (status == 404 || status == 410) {
                            subscriptionRepository.deleteById(sub.getId());
                        }
                    } catch (Exception ex) {
                        log.debug("WebPush delivery skipped for sub {}: {}", sub.getId(), ex.getMessage());
                    }
                }
            } catch (Exception e) {
                log.debug("WebPush error for user {}: {}", userId, e.getMessage());
            }
        });
    }
}
