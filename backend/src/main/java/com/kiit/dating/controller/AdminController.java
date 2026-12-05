package com.kiit.dating.controller;

import com.kiit.dating.dto.SpeedChatAdminSessionDTO;
import com.kiit.dating.dto.SpeedChatMessageDTO;
import com.kiit.dating.service.SpeedChatService;
import com.kiit.dating.dto.ProfileUpdateRequest;
import com.kiit.dating.dto.UserDTO;
import com.kiit.dating.entity.AppSettings;
import com.kiit.dating.entity.User;
import com.kiit.dating.repository.UserRepository;
import com.kiit.dating.service.AdminSettingsService;
import com.kiit.dating.service.ProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import com.kiit.dating.dto.AdminMatchDTO;
import com.kiit.dating.dto.AdminMatchChatSummaryDTO;
import com.kiit.dating.dto.AdminMatchMessageDTO;
import com.kiit.dating.service.MatchService;
import com.kiit.dating.service.ChatService;
import com.kiit.dating.service.EmailService;
import com.kiit.dating.service.OtpService;

import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR')")
@RequiredArgsConstructor
public class AdminController {

    private final UserRepository userRepository;
    private final ProfileService profileService;
    private final AdminSettingsService adminSettingsService;
    private final SpeedChatService speedChatService;
    private final MatchService matchService;
    private final ChatService chatService;
    private final EmailService emailService;
    private final OtpService otpService;

    private void ensureCanModifyTarget(User target, User operator) {
        if (target.getRole() == User.Role.ADMIN && (operator == null || operator.getRole() != User.Role.ADMIN)) {
            throw new AccessDeniedException("Moderators cannot view or modify administrator accounts!");
        }
    }

    // ── User Management ──────────────────────────────────
    @GetMapping("/users")
    public ResponseEntity<List<UserDTO>> getAllUsers(@AuthenticationPrincipal User currentOperator) {
        boolean isSuperAdmin = currentOperator != null && currentOperator.getRole() == User.Role.ADMIN;
        return ResponseEntity.ok(
                userRepository.findAll().stream()
                        .filter(u -> isSuperAdmin || u.getRole() != User.Role.ADMIN)
                        .map(u -> profileService.toAdminDTO(u, isSuperAdmin))
                        .toList()
        );
    }

    @PutMapping("/users/{id}/deactivate")
    public ResponseEntity<Void> deactivate(@PathVariable Long id, @AuthenticationPrincipal User currentOperator) {
        userRepository.findById(id).ifPresent(u -> {
            ensureCanModifyTarget(u, currentOperator);
            u.setActive(false);
            userRepository.save(u);
        });
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/users/{id}/activate")
    public ResponseEntity<Void> activate(@PathVariable Long id, @AuthenticationPrincipal User currentOperator) {
        userRepository.findById(id).ifPresent(u -> {
            ensureCanModifyTarget(u, currentOperator);
            u.setActive(true);
            userRepository.save(u);
        });
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/users/{id}/approve")
    public ResponseEntity<UserDTO> approveUser(@PathVariable Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        user.setApprovalStatus(User.ApprovalStatus.APPROVED);
        return ResponseEntity.ok(profileService.toDTO(userRepository.save(user)));
    }

    @PutMapping("/users/{id}/reject")
    public ResponseEntity<UserDTO> rejectUser(
            @PathVariable Long id,
            @AuthenticationPrincipal User currentOperator,
            @RequestBody(required = false) Map<String, String> body) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        ensureCanModifyTarget(user, currentOperator);
        user.setApprovalStatus(User.ApprovalStatus.REJECTED);
        String reason = body != null ? body.get("reason") : null;
        if (reason == null || reason.isBlank()) {
            reason = "Profile details or photo do not meet campus verification guidelines. Please update your profile.";
        }
        user.setRejectionReason(reason.trim());
        return ResponseEntity.ok(profileService.toDTO(userRepository.save(user)));
    }

    @PutMapping("/users/{id}/reject-deletion")
    public ResponseEntity<UserDTO> rejectDeletion(@PathVariable Long id) {
        return ResponseEntity.ok(profileService.cancelAccountDeletion(id));
    }

    @DeleteMapping("/users/{id}")
    public ResponseEntity<Void> deleteUser(@PathVariable Long id, @AuthenticationPrincipal User currentOperator) {
        User target = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        // A Moderator cannot delete an Admin account
        ensureCanModifyTarget(target, currentOperator);
        profileService.deleteMyAccount(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/users/{id}/role")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserDTO> updateUserRole(@PathVariable Long id, @RequestBody Map<String, String> body) {
        User target = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        String roleStr = body.get("role");
        if (roleStr != null) {
            target.setRole(User.Role.valueOf(roleStr.trim().toUpperCase()));
        }
        return ResponseEntity.ok(profileService.toDTO(userRepository.save(target)));
    }

    @GetMapping("/users/{id}")
    public ResponseEntity<UserDTO> getUserById(@PathVariable Long id, @AuthenticationPrincipal User currentOperator) {
        User target = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        ensureCanModifyTarget(target, currentOperator);
        boolean isSuperAdmin = currentOperator != null && currentOperator.getRole() == User.Role.ADMIN;
        return ResponseEntity.ok(profileService.toAdminDTO(target, isSuperAdmin));
    }

    @PutMapping("/users/{id}/profile")
    public ResponseEntity<UserDTO> updateUserProfile(
            @PathVariable Long id,
            @AuthenticationPrincipal User currentOperator,
            @RequestBody ProfileUpdateRequest request) {
        User target = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        ensureCanModifyTarget(target, currentOperator);
        return ResponseEntity.ok(profileService.updateProfile(id, request));
    }

    @PostMapping("/users/{id}/photos")
    public ResponseEntity<Map<String, String>> uploadUserPhoto(
            @PathVariable Long id,
            @AuthenticationPrincipal User currentOperator,
            @RequestParam("file") MultipartFile file) throws IOException {
        User target = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        ensureCanModifyTarget(target, currentOperator);
        String url = profileService.uploadPhoto(id, file);
        return ResponseEntity.ok(Map.of("photoUrl", url));
    }

    @DeleteMapping("/users/{id}/photos")
    public ResponseEntity<Void> deleteUserPhoto(
            @PathVariable Long id,
            @AuthenticationPrincipal User currentOperator,
            @RequestParam("url") String url) {
        User target = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        ensureCanModifyTarget(target, currentOperator);
        profileService.deletePhoto(id, url);
        return ResponseEntity.noContent().build();
    }

    // ── Specific User Limit Override ──────────────────────
    @PutMapping("/users/{id}/limit")
    public ResponseEntity<UserDTO> setUserLimit(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Integer limit = null;
        if (body.get("limit") != null) {
            try {
                limit = Integer.parseInt(body.get("limit").toString());
            } catch (Exception ignored) {}
        }
        User updated = adminSettingsService.setUserCustomSwipeLimit(id, limit);
        return ResponseEntity.ok(profileService.toDTO(updated));
    }

    @PutMapping("/users/{id}/speed-chat-limit")
    public ResponseEntity<UserDTO> setUserSpeedChatLimit(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Integer limit = null;
        if (body.get("limit") != null) {
            try {
                limit = Integer.parseInt(body.get("limit").toString());
            } catch (Exception ignored) {}
        }
        User updated = adminSettingsService.setUserCustomSpeedChatLimit(id, limit);
        return ResponseEntity.ok(profileService.toDTO(updated));
    }

    // ── System Settings ──────────────────────────────────
    @GetMapping("/settings")
    public ResponseEntity<AppSettings> getSettings() {
        return ResponseEntity.ok(adminSettingsService.getSettings());
    }

    @PutMapping("/settings/matching")
    public ResponseEntity<AppSettings> updateMatching(@RequestBody Map<String, Object> body) {
        boolean enabled = Boolean.TRUE.equals(body.get("enabled"));
        String message = body.get("message") != null ? body.get("message").toString() : null;
        return ResponseEntity.ok(adminSettingsService.updateMatching(enabled, message));
    }

    @PutMapping("/settings/speed-chat-toggle")
    public ResponseEntity<AppSettings> updateSpeedChatToggle(@RequestBody Map<String, Object> body) {
        boolean enabled = Boolean.TRUE.equals(body.get("enabled"));
        String message = body.get("message") != null ? body.get("message").toString() : null;
        return ResponseEntity.ok(adminSettingsService.updateSpeedChatToggle(enabled, message));
    }

    @PutMapping("/settings/limit")
    public ResponseEntity<AppSettings> updateDefaultLimit(@RequestBody Map<String, Object> body) {
        int limit = Integer.parseInt(body.get("limit").toString());
        return ResponseEntity.ok(adminSettingsService.updateDefaultSwipeLimit(limit));
    }

    @PutMapping("/settings/speed-chat-limit")
    public ResponseEntity<AppSettings> updateDefaultSpeedChatLimit(@RequestBody Map<String, Object> body) {
        int limit = Integer.parseInt(body.get("limit").toString());
        return ResponseEntity.ok(adminSettingsService.updateDefaultSpeedChatLimit(limit));
    }

    @PostMapping("/settings/domains")
    public ResponseEntity<AppSettings> addDomain(@RequestBody Map<String, String> body) {
        String domain = body.get("domain");
        return ResponseEntity.ok(adminSettingsService.addAllowedDomain(domain));
    }

    @DeleteMapping("/settings/domains/{domain}")
    public ResponseEntity<AppSettings> removeDomain(@PathVariable String domain) {
        return ResponseEntity.ok(adminSettingsService.removeAllowedDomain(domain));
    }

    // ── Speed Chat 24h Audit & Control Endpoints ──────────
    @GetMapping("/speed-chat/sessions")
    public ResponseEntity<List<SpeedChatAdminSessionDTO>> getSpeedChatSessions() {
        return ResponseEntity.ok(speedChatService.getSessionsLast24Hours());
    }

    @GetMapping("/speed-chat/sessions/{sessionUuid}/messages")
    public ResponseEntity<List<SpeedChatMessageDTO>> getSpeedChatSessionMessages(@PathVariable String sessionUuid) {
        return ResponseEntity.ok(speedChatService.getSessionMessages(sessionUuid));
    }

    @PostMapping("/speed-chat/sessions/{sessionUuid}/break")
    public ResponseEntity<Void> breakSpeedChatSession(@PathVariable String sessionUuid) {
        speedChatService.terminateSessionByAdmin(sessionUuid);
        return ResponseEntity.ok().build();
    }

    // ── Match Approvals (Pending Matches between Students) ─
    @GetMapping("/matches/pending")
    public ResponseEntity<List<AdminMatchDTO>> getPendingMatches() {
        return ResponseEntity.ok(matchService.getPendingMatches());
    }

    @PutMapping("/matches/{id}/approve")
    public ResponseEntity<AdminMatchDTO> approveMatch(@PathVariable Long id) {
        return ResponseEntity.ok(matchService.approveMatch(id));
    }

    @PutMapping("/matches/{id}/reject")
    public ResponseEntity<Void> rejectMatch(@PathVariable Long id) {
        matchService.rejectMatch(id);
        return ResponseEntity.noContent().build();
    }

    // ── Matched Chats Audit & Control Endpoints ──────────
    @GetMapping("/match-chats")
    public ResponseEntity<List<AdminMatchChatSummaryDTO>> getMatchChatSummaries() {
        return ResponseEntity.ok(chatService.getAdminMatchChatSummaries());
    }

    @GetMapping("/match-chats/{matchId}/messages")
    public ResponseEntity<List<AdminMatchMessageDTO>> getMatchMessages(@PathVariable Long matchId) {
        return ResponseEntity.ok(chatService.getAdminMatchMessages(matchId));
    }

    @DeleteMapping("/match-chats/{matchId}")
    public ResponseEntity<Void> clearMatchChat(@PathVariable Long matchId) {
        chatService.clearMatchChatByAdmin(matchId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/match-chats/purge")
    public ResponseEntity<Map<String, Object>> purgeOldMessages(@RequestBody(required = false) Map<String, Object> body) {
        int days = 10;
        if (body != null && body.get("days") != null) {
            try {
                days = Integer.parseInt(body.get("days").toString());
            } catch (Exception ignored) {}
        }
        int purged = chatService.purgeMessagesOlderThan(days);
        return ResponseEntity.ok(Map.of(
                "status", "success",
                "purgedCount", purged,
                "message", "Purged " + purged + " messages older than " + days + " days"
        ));
    }

    // ── Student OTP Assistance (Super Admin Only) ────────
    @GetMapping("/otps")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> getRecentOtps() {
        Set<String> adminEmails = userRepository.findAll().stream()
                .filter(u -> u.getRole() == User.Role.ADMIN)
                .map(u -> u.getEmail().toLowerCase())
                .collect(Collectors.toSet());
        return ResponseEntity.ok(otpService.getRecentOtps(adminEmails));
    }

    @PostMapping("/otps/generate")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> generateOtpForStudent(@RequestBody Map<String, String> body) {
        String email = body != null ? body.get("email") : null;
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Student email is required");
        }
        String cleanEmail = email.toLowerCase().trim();
        userRepository.findByEmail(cleanEmail).ifPresent(u -> {
            if (u.getRole() == User.Role.ADMIN) {
                throw new AccessDeniedException("Cannot generate OTP for administrator accounts here");
            }
        });
        return ResponseEntity.ok(otpService.generateAdminOtp(cleanEmail));
    }

    // ── Email Diagnostics ─────────────────────────────────
    @GetMapping("/test-email")
    public ResponseEntity<Map<String, Object>> testEmail(@RequestParam String to) {
        return ResponseEntity.ok(emailService.sendTestEmail(to));
    }
}
