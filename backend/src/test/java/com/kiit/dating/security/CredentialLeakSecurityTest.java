package com.kiit.dating.security;

import com.kiit.dating.entity.AppSettings;
import com.kiit.dating.entity.User;
import com.kiit.dating.repository.AppSettingsRepository;
import com.kiit.dating.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CredentialLeakSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AppSettingsRepository appSettingsRepository;

    private User admin;
    private User moderator;
    private User student;

    @BeforeEach
    void setupUsers() {
        admin = userRepository.findAll().stream()
                .filter(u -> u.getRole() == User.Role.ADMIN)
                .findFirst()
                .orElseThrow();
        admin.setPassword("SuperSecretAdminPass#99");
        admin = userRepository.save(admin);

        moderator = userRepository.findByEmail("rahul@kiit.ac.in").orElseThrow();
        moderator.setRole(User.Role.MODERATOR);
        moderator = userRepository.save(moderator);

        student = userRepository.findByEmail("arjun@kiit.ac.in").orElseThrow();
        student.setApprovalStatus(User.ApprovalStatus.APPROVED);
        student = userRepository.save(student);

        AppSettings settings = appSettingsRepository.findById(1L).orElseThrow();
        settings.setMatchingEnabled(true);
        appSettingsRepository.save(settings);
    }

    @Test
    void regularStudentCannotFetchAdminProfileOrSeeAnyPasswords() throws Exception {
        // 1. IDOR check: student trying to read admin's profile by ID must be blocked
        mockMvc.perform(get("/api/profile/" + admin.getId()).with(user(student)))
                .andExpect(status().isForbidden());

        // 2. Own profile must never leak password
        mockMvc.perform(get("/api/profile/me").with(user(student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(student.getEmail()))
                .andExpect(jsonPath("$.password").value(nullValue()));

        // 3. Discovery cards must never expose email or password
        mockMvc.perform(get("/api/discover").with(user(student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].password", everyItem(nullValue())))
                .andExpect(jsonPath("$[*].email", everyItem(nullValue())));
    }

    @Test
    void moderatorCannotViewOrModifyAdminOrSeeAnyPasswords() throws Exception {
        mockMvc.perform(get("/api/admin/users").with(user(moderator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.role == 'ADMIN')]").isEmpty())
                .andExpect(jsonPath("$[*].password", everyItem(nullValue())));

        mockMvc.perform(get("/api/admin/users/" + admin.getId()).with(user(moderator)))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/admin/users/" + admin.getId() + "/deactivate").with(user(moderator)))
                .andExpect(status().isForbidden());
    }

    @Test
    void superAdminNeverGetsOwnAdminPasswordReturnedInUsersList() throws Exception {
        mockMvc.perform(get("/api/admin/users").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.role == 'ADMIN')].password", everyItem(nullValue())));
    }
}
