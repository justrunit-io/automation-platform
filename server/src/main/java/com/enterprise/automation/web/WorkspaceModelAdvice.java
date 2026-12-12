package com.enterprise.automation.web;

import jakarta.servlet.http.HttpSession;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class WorkspaceModelAdvice {

    private final WorkspaceWebSupport workspaceWebSupport;

    public WorkspaceModelAdvice(WorkspaceWebSupport workspaceWebSupport) {
        this.workspaceWebSupport = workspaceWebSupport;
    }

    @ModelAttribute
    public void addWorkspaceAttrs(Model model, HttpSession session) {
        try {
            workspaceWebSupport.addModelAttrs(model, session);
        } catch (Exception ignored) {
            // unauthenticated or early bootstrap
        }
    }
}
