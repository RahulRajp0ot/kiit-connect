package com.kiit.dating.security;

import com.kiit.dating.entity.User;
import com.kiit.dating.repository.PushSubscriptionRepository;
import com.kiit.dating.repository.UserRepository;
import com.kiit.dating.service.OtpService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AdminOtpAndWebPushTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PushSubscriptionRepository pushSubscriptionRepository;

    @Autowired
    private OtpService otpService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private User admin;
    private User moderator;
    private User student;

    @BeforeEach
    void setup() {
        admin = userRepository.findAll().stream()
                .filter(u -> u.getRole() == User.Role.ADMIN)
                .findFirst()
                .orElseThrow();

        moderator = userRepository.findByEmail("rahul@kiit.ac.in").orElseThrow();
        moderator.setRole(User.Role.MODERATOR);
        moderator = userRepository.save(moderator);

        student = userRepository.findByEmail("priya@kiit.ac.in").orElseThrow();
    }

    @Test
    void superAdminCanGenerateAndViewStudentOtpWhileModeratorIsBlocked() throws Exception {
        // Moderator cannot access OTP endpoints
        mockMvc.perform(get("/api/admin/otps").with(user(moderator)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/otps/generate")
                        .with(user(moderator))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"newbie@kiit.ac.in\"}"))
                .andExpect(status().isForbidden());

        // Super Admin cannot generate OTP for Admin email via student OTP helper
        mockMvc.perform(post("/api/admin/otps/generate")
                        .with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.getEmail() + "\"}"))
                .andExpect(status().isForbidden());

        // Super Admin generates OTP for student
        MvcResult res = mockMvc.perform(post("/api/admin/otps/generate")
                        .with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"newbie@kiit.ac.in\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("newbie@kiit.ac.in"))
                .andExpect(jsonPath("$.otp", matchesRegex("\\d{6}")))
                .andReturn();

        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        String otp = json.get("otp").asText();

        // Recent list shows student OTP
        mockMvc.perform(get("/api/admin/otps").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.email == 'newbie@kiit.ac.in')].otp", hasItem(otp)));

        // Student can consume that generated OTP
        assertTrue(otpService.validateAndConsumeOtp("newbie@kiit.ac.in", otp));
    }

    @Test
    void pushPublicKeyAndSubscribeLifecycleWorks() throws Exception {
        mockMvc.perform(get("/api/push/public-key").with(user(student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicKey", not(emptyOrNullString())));

        String subBody = """
                {
                  "endpoint": "https://fcm.googleapis.com/fcm/send/test-endpoint-123",
                  "keys": {
                    "p256dh": "BTestPublicKeyBase64Value",
                    "auth": "TestAuthSecret"
                  }
                }
                """;

        mockMvc.perform(post("/api/push/subscribe")
                        .with(user(student))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(subBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertEquals(1, pushSubscriptionRepository.findByUserId(student.getId()).size());

        mockMvc.perform(post("/api/push/unsubscribe")
                        .with(user(student))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"endpoint\":\"https://fcm.googleapis.com/fcm/send/test-endpoint-123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertEquals(0, pushSubscriptionRepository.findByUserId(student.getId()).size());
    }
}
