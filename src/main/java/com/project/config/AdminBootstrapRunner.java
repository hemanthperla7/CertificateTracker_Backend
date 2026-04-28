package com.project.config;

import com.project.model.User;
import com.project.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AdminBootstrapRunner implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.bootstrap.admin.name:Admin}")
    private String adminName;

    @Value("${app.bootstrap.admin.email:admin@certifypro.local}")
    private String adminEmail;

    @Value("${app.bootstrap.admin.password:Admin@123}")
    private String adminPassword;

    @Override
    public void run(String... args) {
        // Normalize legacy prefixed roles back to project style.
        userRepository.findAll().forEach(user -> {
            String role = user.getRole();
            if (role != null && role.startsWith("ROLE_")) {
                user.setRole(role.substring(5));
                userRepository.save(user);
            }
        });

        boolean adminExists = userRepository.findAll().stream().anyMatch(user -> {
            String role = user.getRole();
            return role != null && ("ADMIN".equalsIgnoreCase(role) || "ROLE_ADMIN".equalsIgnoreCase(role));
        });

        if (!adminExists) {
            User admin = new User();
            admin.setName(adminName);
            admin.setEmail(adminEmail);
            admin.setRole("ADMIN");
            admin.setPassword(passwordEncoder.encode(adminPassword));
            userRepository.save(admin);
        }
    }
}
