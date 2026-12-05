package com.kiit.dating.controller;

import com.kiit.dating.entity.User;
import com.kiit.dating.service.WebPushService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/push")
@RequiredArgsConstructor
public class PushController {

    private final WebPushService webPushService;

    @GetMapping("/public-key")
    public ResponseEntity<Map<String, String>> getPublicKey() {
        String key = webPushService.getPublicKey();
        return ResponseEntity.ok(Map.of("publicKey", key != null ? key : ""));
    }

    @PostMapping("/subscribe")
    @SuppressWarnings("unchecked")
    public ResponseEntity<Map<String, Object>> subscribe(
            @AuthenticationPrincipal User user,
            @RequestBody Map<String, Object> body) {
        String endpoint = body.get("endpoint") != null ? body.get("endpoint").toString() : null;
        Map<String, Object> keys = body.get("keys") instanceof Map ? (Map<String, Object>) body.get("keys") : Map.of();
        String p256dh = keys.get("p256dh") != null ? keys.get("p256dh").toString() : null;
        String auth = keys.get("auth") != null ? keys.get("auth").toString() : null;

        webPushService.subscribe(user, endpoint, p256dh, auth);
        return ResponseEntity.ok(Map.of("success", true, "message", "Push notifications enabled!"));
    }

    @PostMapping("/unsubscribe")
    public ResponseEntity<Map<String, Object>> unsubscribe(
            @AuthenticationPrincipal User user,
            @RequestBody Map<String, String> body) {
        String endpoint = body != null ? body.get("endpoint") : null;
        webPushService.unsubscribe(user, endpoint);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping("/test")
    public ResponseEntity<Map<String, Object>> sendTest(@AuthenticationPrincipal User user) {
        webPushService.sendNotificationToUser(
                user.getId(),
                "KIIT Connects 🔔",
                "Notifications are active! You'll get alerts for new messages & matches.",
                "/matches",
                "test-notification"
        );
        return ResponseEntity.ok(Map.of("success", true));
    }
}
