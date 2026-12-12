package com.enterprise.automation.security;

import com.enterprise.automation.domain.AppUser;
import com.enterprise.automation.domain.Role;
import com.enterprise.automation.repo.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Set;

@Component
public class UserBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(UserBootstrap.class);

    private final AppUserRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final SecurityProperties properties;

    public UserBootstrap(AppUserRepository repository,
                         PasswordEncoder passwordEncoder,
                         SecurityProperties properties) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        ensureUser(properties.getLocal().getBootstrapAdminUsername(),
                properties.getLocal().getBootstrapAdminPassword(),
                EnumSet.of(Role.ADMIN, Role.OPERATOR, Role.VIEWER));
        ensureUser(properties.getLocal().getBootstrapOperatorUsername(),
                properties.getLocal().getBootstrapOperatorPassword(),
                EnumSet.of(Role.OPERATOR, Role.VIEWER));
        ensureUser(properties.getLocal().getBootstrapViewerUsername(),
                properties.getLocal().getBootstrapViewerPassword(),
                EnumSet.of(Role.VIEWER));
    }

    private void ensureUser(String username, String rawPassword, Set<Role> roles) {
        if (username == null || username.isBlank()) {
            return;
        }
        if (repository.existsByUsername(username)) {
            return;
        }
        AppUser user = new AppUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setRoles(roles);
        repository.save(user);
        log.info("Bootstrapped local user '{}' with roles {}", username, roles);
    }
}
