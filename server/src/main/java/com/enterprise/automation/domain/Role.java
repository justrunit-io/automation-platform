package com.enterprise.automation.domain;

public enum Role {
    VIEWER,
    OPERATOR,
    ADMIN;

    public String authority() {
        return "ROLE_" + name();
    }
}
