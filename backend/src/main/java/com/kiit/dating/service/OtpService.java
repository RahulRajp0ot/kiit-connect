package com.kiit.dating.service;

import com.kiit.dating.entity.EmailVerificationOtp;
import com.kiit.dating.repository.EmailVerificationOtpRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class OtpService {

    private final EmailVerificationOtpRepository otpRepository;
    private final EmailService emailService;

    public record OtpResult(String code, boolean delivered) {}

    @Transactional
    public OtpResult createAndSendOtp(String email) {
        String code = emailService.generate6DigitOtp();
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(10);

        EmailVerificationOtp entity = EmailVerificationOtp.builder()
                .email(email.toLowerCase().trim())
                .otp(code)
                .expiresAt(expiresAt)
                .used(false)
                .createdAt(LocalDateTime.now())
                .build();

        otpRepository.save(entity);
        boolean delivered = emailService.sendVerificationOtpEmail(email, code);

        return new OtpResult(code, delivered);
    }

    @Transactional
    public OtpResult createAndSendPasswordResetOtp(String email) {
        String code = emailService.generate6DigitOtp();
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(10);

        EmailVerificationOtp entity = EmailVerificationOtp.builder()
                .email(email.toLowerCase().trim())
                .otp(code)
                .expiresAt(expiresAt)
                .used(false)
                .createdAt(LocalDateTime.now())
                .build();

        otpRepository.save(entity);
        boolean delivered = emailService.sendPasswordResetOtpEmail(email, code);

        return new OtpResult(code, delivered);
    }

    @Transactional
    public boolean validateAndConsumeOtp(String email, String inputOtp) {
        if (inputOtp == null || inputOtp.isBlank()) {
            return false;
        }

        return otpRepository.findTopByEmailAndUsedFalseAndExpiresAtAfterOrderByCreatedAtDesc(
                email.toLowerCase().trim(), LocalDateTime.now()
        ).map(token -> {
            if (token.getOtp().trim().equals(inputOtp.trim())) {
                token.setUsed(true);
                otpRepository.save(token);
                return true;
            }
            return false;
        }).orElse(false);
    }

    public boolean isSmtpConfigured() {
        return emailService.isSmtpConfigured();
    }

    /** Generates a 6-digit OTP directly in DB so Admin can share it manually if email delivery fails. */
    @Transactional
    public Map<String, Object> generateAdminOtp(String email) {
        String cleanEmail = email.toLowerCase().trim();
        String code = emailService.generate6DigitOtp();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = now.plusMinutes(10);

        EmailVerificationOtp entity = otpRepository.save(EmailVerificationOtp.builder()
                .email(cleanEmail)
                .otp(code)
                .expiresAt(expiresAt)
                .used(false)
                .createdAt(now)
                .build());

        Map<String, Object> res = new HashMap<>();
        res.put("id", entity.getId());
        res.put("email", entity.getEmail());
        res.put("otp", entity.getOtp());
        res.put("expiresAt", entity.getExpiresAt());
        res.put("used", entity.isUsed());
        return res;
    }

    /** Returns recent student OTPs (excluding admin emails) so Admin can assist users who did not receive email. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getRecentOtps(Set<String> excludedEmails) {
        LocalDateTime now = LocalDateTime.now();
        return otpRepository.findTop20ByOrderByCreatedAtDesc().stream()
                .filter(o -> excludedEmails == null || !excludedEmails.contains(o.getEmail().toLowerCase()))
                .map(o -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", o.getId());
                    m.put("email", o.getEmail());
                    m.put("otp", o.getOtp());
                    m.put("used", o.isUsed());
                    m.put("expired", o.getExpiresAt() != null && o.getExpiresAt().isBefore(now));
                    m.put("expiresAt", o.getExpiresAt());
                    m.put("createdAt", o.getCreatedAt());
                    return m;
                })
                .toList();
    }
}
