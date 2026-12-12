package com.enterprise.automation.service;

import com.enterprise.automation.domain.AppUser;
import com.enterprise.automation.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class UserAdminServiceTest {

    @Autowired
    UserAdminService userAdminService;

    @Test
    void createUpdateAndDeleteUser() {
        String name = "user-" + System.nanoTime();
        AppUser created = userAdminService.create(name, "secret1", EnumSet.of(Role.OPERATOR), true);
        assertThat(created.getId()).isNotNull();
        assertThat(created.getRoles()).contains(Role.OPERATOR, Role.VIEWER);

        AppUser updated = userAdminService.update(created.getId(), EnumSet.of(Role.VIEWER), false, null);
        assertThat(updated.isEnabled()).isFalse();
        assertThat(updated.getRoles()).containsExactly(Role.VIEWER);

        userAdminService.delete(created.getId());
        assertThatThrownBy(() -> userAdminService.get(created.getId()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejectsShortPassword() {
        assertThatThrownBy(() -> userAdminService.create("x", "123", EnumSet.of(Role.VIEWER), true))
                .isInstanceOf(ResponseStatusException.class);
    }
}
