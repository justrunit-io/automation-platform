package com.enterprise.automation.config;

import com.enterprise.automation.domain.AppUser;
import com.enterprise.automation.repo.AppUserRepository;
import com.enterprise.automation.service.WorkspaceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Ensures PLATFORM workspace, personal workspaces for local users, and backfills ownership.
 * Runs after {@link com.enterprise.automation.security.UserBootstrap} (default order).
 */
@Component
@Order(100)
public class WorkspaceBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceBootstrap.class);

    private final WorkspaceService workspaceService;
    private final AppUserRepository userRepository;

    public WorkspaceBootstrap(WorkspaceService workspaceService, AppUserRepository userRepository) {
        this.workspaceService = workspaceService;
        this.userRepository = userRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        workspaceService.ensurePlatform();
        for (AppUser user : userRepository.findAll()) {
            workspaceService.ensurePersonalWorkspace(user.getUsername());
        }
        int n = workspaceService.backfillNullWorkspacesToPlatform();
        if (n > 0) {
            log.info("Backfilled {} definition/execution rows to PLATFORM workspace", n);
        }
    }
}
