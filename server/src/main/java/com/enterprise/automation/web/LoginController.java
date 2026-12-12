package com.enterprise.automation.web;

import com.enterprise.automation.security.SecurityProperties;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class LoginController {

    private final SecurityProperties securityProperties;

    public LoginController(SecurityProperties securityProperties) {
        this.securityProperties = securityProperties;
    }

    @GetMapping("/login")
    public String login(Model model, String error, String logout) {
        model.addAttribute("pageTitle", "Sign in");
        model.addAttribute("oidcEnabled", securityProperties.isOidcEnabled());
        model.addAttribute("localFormEnabled", securityProperties.isLocalFormEnabled());
        model.addAttribute("securityMode", securityProperties.getMode());
        if (error != null) {
            model.addAttribute("loginError", "Invalid username or password");
        }
        if (logout != null) {
            model.addAttribute("loginMessage",
                    "Signed out successfully. Use Sign in with SSO to choose a different user.");
        }
        return "login";
    }
}
