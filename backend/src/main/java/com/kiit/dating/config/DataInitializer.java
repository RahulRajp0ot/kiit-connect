package com.kiit.dating.config;

import com.kiit.dating.entity.AppSettings;
import com.kiit.dating.entity.User;
import com.kiit.dating.repository.AppSettingsRepository;
import com.kiit.dating.repository.UserRepository;
import com.kiit.dating.service.AdminSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Configuration
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final AdminSettingsService adminSettingsService;
    private final AppSettingsRepository appSettingsRepository;

    @Value("${app.admin.email:admin@kiit.ac.in}")
    private String adminEmail;

    @Value("${app.admin.password:KiitAdmin#2026!SecureKey}")
    private String adminPassword;

    @Value("${ADMIN_PASSWORD:}")
    private String envAdminPassword;

    @Override
    @Transactional
    public void run(String... args) {
        // Ensure database columns and nullability are relaxed for match chat & recovery migrations
        try {
            jdbcTemplate.execute("ALTER TABLE messages ALTER COLUMN content DROP NOT NULL");
        } catch (Exception ignored) {}
        try {
            jdbcTemplate.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS image_url VARCHAR(1000)");
        } catch (Exception ignored) {}
        try {
            jdbcTemplate.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS deleted_for_users BOOLEAN DEFAULT FALSE");
        } catch (Exception ignored) {}
        try {
            jdbcTemplate.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP");
        } catch (Exception ignored) {}
        try {
            jdbcTemplate.execute("ALTER TABLE matches DROP CONSTRAINT IF EXISTS matches_status_check");
        } catch (Exception ignored) {}
        try {
            jdbcTemplate.execute("ALTER TABLE app_settings ADD COLUMN IF NOT EXISTS recovery_v2_applied BOOLEAN DEFAULT FALSE");
        } catch (Exception ignored) {}

        AppSettings settings = adminSettingsService.getSettings();
        boolean runOneTimeRecovery = !settings.isRecoveryV2Applied();

        // ── 1. Admin Account & Security Hardening ────────────────────────────
        String normalizedAdminEmail = (adminEmail != null && !adminEmail.isBlank())
                ? adminEmail.toLowerCase().trim()
                : "admin@kiit.ac.in";
        String effectiveAdminPassword = (adminPassword != null && !adminPassword.isBlank())
                ? adminPassword
                : "KiitAdmin#2026!SecureKey";
        boolean hasExplicitEnvPassword = envAdminPassword != null && !envAdminPassword.isBlank();

        // Demote unauthorized ADMINs on every boot, and also demote any MODERATORs during recovery sweep
        try {
            userRepository.findAll().stream()
                    .filter(u -> !u.getEmail().equalsIgnoreCase(normalizedAdminEmail))
                    .filter(u -> u.getRole() == User.Role.ADMIN
                            || (runOneTimeRecovery && u.getRole() == User.Role.MODERATOR))
                    .forEach(unauthorizedStaff -> {
                        unauthorizedStaff.setRole(User.Role.USER);
                        userRepository.save(unauthorizedStaff);
                    });
        } catch (Exception ignored) {}

        // Reclaim / create authorized admin account
        userRepository.findByEmail(normalizedAdminEmail).ifPresentOrElse(
                adminUser -> {
                    if (runOneTimeRecovery || hasExplicitEnvPassword) {
                        adminUser.setPassword(passwordEncoder.encode(effectiveAdminPassword));
                    }
                    if (runOneTimeRecovery) {
                        adminUser.setName("KIIT Admin");
                        adminUser.setBio("Campus dating platform administrator 🛡️");
                        adminUser.setCollege("KIIT University");
                    }
                    adminUser.setRole(User.Role.ADMIN);
                    adminUser.setActive(true);
                    adminUser.setApprovalStatus(User.ApprovalStatus.APPROVED);
                    adminUser.setProfileComplete(true);
                    userRepository.save(adminUser);
                },
                () -> userRepository.save(User.builder()
                        .name("KIIT Admin")
                        .email(normalizedAdminEmail)
                        .password(passwordEncoder.encode(effectiveAdminPassword))
                        .gender(User.Gender.OTHER)
                        .role(User.Role.ADMIN)
                        .approvalStatus(User.ApprovalStatus.APPROVED)
                        .active(true)
                        .profileComplete(true)
                        .bio("Campus dating platform administrator 🛡️")
                        .college("KIIT University")
                        .build())
        );

        // ── 2. Default Campus Profiles (Restore if tampered during incident) ──
        List<User> defaultStudents = List.of(
                // FEMALE STUDENTS (5 Profiles)
                User.builder()
                        .name("Priya Sharma").email("priya@kiit.ac.in")
                        .gender(User.Gender.FEMALE).dateOfBirth(LocalDate.of(2003, 5, 14))
                        .bio("CS '25 | Coffee addict ☕ | Weekend coder & Taylor Swift fan 🎵")
                        .interests(List.of("Coding", "Music", "Coffee", "Travel"))
                        .photoUrls(List.of("https://images.unsplash.com/photo-1494790108377-be9c29b29330?w=600"))
                        .build(),
                User.builder()
                        .name("Ananya Dash").email("ananya@kiit.ac.in")
                        .gender(User.Gender.FEMALE).dateOfBirth(LocalDate.of(2002, 11, 20))
                        .bio("Biotech '24 | Foodie 🍕 | Looking for badminton partner & chai companion 🏸")
                        .interests(List.of("Badminton", "Food", "Photography", "Books"))
                        .photoUrls(List.of("https://images.unsplash.com/photo-1534528741775-53994a69daeb?w=600"))
                        .build(),
                User.builder()
                        .name("Sneha Mohapatra").email("sneha@kiit.ac.in")
                        .gender(User.Gender.FEMALE).dateOfBirth(LocalDate.of(2003, 9, 8))
                        .bio("ETC '25 | Kathak dancer 💃 | Sunset chaser & dog lover 🐾")
                        .interests(List.of("Dance", "Pets", "Art", "Anime"))
                        .photoUrls(List.of("https://images.unsplash.com/photo-1524504388940-b1c1722653e1?w=600"))
                        .build(),
                User.builder()
                        .name("Riya Sen").email("riya@kiit.ac.in")
                        .gender(User.Gender.FEMALE).dateOfBirth(LocalDate.of(2004, 2, 17))
                        .bio("Civil '26 | Poetry & late-night acoustic sessions 🎸 | Introvert till you get to know me")
                        .interests(List.of("Guitar", "Poetry", "Stargazing", "Indie Music"))
                        .photoUrls(List.of("https://images.unsplash.com/photo-1517841905240-472988babdf9?w=600"))
                        .build(),
                User.builder()
                        .name("Ishita Roy").email("ishita@kiit.ac.in")
                        .gender(User.Gender.FEMALE).dateOfBirth(LocalDate.of(2003, 12, 3))
                        .bio("Law '25 | Debate champion ⚖️ | Always ready for momo runs in Campus 6")
                        .interests(List.of("Debate", "Food", "Fashion", "Movies"))
                        .photoUrls(List.of("https://images.unsplash.com/photo-1529626455594-4ff0802cfb7e?w=600"))
                        .build(),
                // MALE STUDENTS (5 Profiles)
                User.builder()
                        .name("Rahul Verma").email("rahul@kiit.ac.in")
                        .gender(User.Gender.MALE).dateOfBirth(LocalDate.of(2002, 8, 10))
                        .bio("Mechanical '24 | Guitarist 🎸 | Football on weekends ⚽ | Campus 3 regular")
                        .interests(List.of("Guitar", "Football", "Gaming", "Fitness"))
                        .photoUrls(List.of("https://images.unsplash.com/photo-1507003211169-0a1dd7228f2d?w=600"))
                        .build(),
                User.builder()
                        .name("Arjun Patnaik").email("arjun@kiit.ac.in")
                        .gender(User.Gender.MALE).dateOfBirth(LocalDate.of(2003, 3, 25))
                        .bio("IT '25 | Film buff 🎬 | Always down for midnight campus walks & deep talks")
                        .interests(List.of("Cinema", "Anime", "Cycling", "Tech"))
                        .photoUrls(List.of("https://images.unsplash.com/photo-1500648767791-00dcc994a43e?w=600"))
                        .build(),
                User.builder()
                        .name("Devansh Mishra").email("devansh@kiit.ac.in")
                        .gender(User.Gender.MALE).dateOfBirth(LocalDate.of(2003, 7, 19))
                        .bio("CS '25 | Gym enthusiast 🏋️‍♂️ | Hackathon geek | Let's grab coffee at CCD")
                        .interests(List.of("Fitness", "Coding", "Startups", "Coffee"))
                        .photoUrls(List.of("https://images.unsplash.com/photo-1492562080023-ab3db95bfbce?w=600"))
                        .build(),
                User.builder()
                        .name("Rohan Panda").email("rohan@kiit.ac.in")
                        .gender(User.Gender.MALE).dateOfBirth(LocalDate.of(2002, 10, 12))
                        .bio("Aerospace '24 | Drone enthusiast ✈️ | Street photography & weekend road trips 🏍️")
                        .interests(List.of("Photography", "Biking", "Travel", "Drones"))
                        .photoUrls(List.of("https://images.unsplash.com/photo-1539571696357-5a69c17a67c6?w=600"))
                        .build(),
                User.builder()
                        .name("Aditya Sahoo").email("aditya@kiit.ac.in")
                        .gender(User.Gender.MALE).dateOfBirth(LocalDate.of(2004, 1, 30))
                        .bio("ECE '26 | Music producer 🎧 | Formula 1 fan 🏎️ | Sarcasm is my love language")
                        .interests(List.of("Music", "Formula 1", "Gaming", "Memes"))
                        .photoUrls(List.of("https://images.unsplash.com/photo-1506794778202-cad84cf45f1d?w=600"))
                        .build()
        );

        for (User seed : defaultStudents) {
            seedOrRestoreStudent(seed, runOneTimeRecovery);
        }

        if (runOneTimeRecovery) {
            settings.setRecoveryV2Applied(true);
            appSettingsRepository.save(settings);
        }
    }

    private void seedOrRestoreStudent(User template, boolean forceRestore) {
        String defaultPass = passwordEncoder.encode("password123");
        userRepository.findByEmail(template.getEmail()).ifPresentOrElse(
                existing -> {
                    if (!forceRestore) return;
                    existing.setName(template.getName());
                    existing.setPassword(defaultPass);
                    existing.setGender(template.getGender());
                    existing.setDateOfBirth(template.getDateOfBirth());
                    existing.setBio(template.getBio());
                    existing.setInterests(new java.util.ArrayList<>(template.getInterests()));
                    existing.setPhotoUrls(new java.util.ArrayList<>(template.getPhotoUrls()));
                    existing.setRole(User.Role.USER);
                    existing.setActive(true);
                    existing.setApprovalStatus(User.ApprovalStatus.APPROVED);
                    existing.setRejectionReason(null);
                    existing.setDeletionRequested(false);
                    existing.setDeletionRequestedAt(null);
                    existing.setProfileComplete(true);
                    existing.setCollege("KIIT University");
                    userRepository.save(existing);
                },
                () -> {
                    template.setPassword(defaultPass);
                    template.setRole(User.Role.USER);
                    template.setActive(true);
                    template.setApprovalStatus(User.ApprovalStatus.APPROVED);
                    template.setProfileComplete(true);
                    template.setCollege("KIIT University");
                    userRepository.save(template);
                }
        );
    }
}
