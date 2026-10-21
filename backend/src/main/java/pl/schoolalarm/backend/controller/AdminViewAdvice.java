package pl.schoolalarm.backend.controller;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import pl.schoolalarm.backend.config.AdminDisplayProperties;

@ControllerAdvice(assignableTypes = {SystemAdminController.class, AdminJoinCodeController.class,
        AdminDeletionController.class})
public class AdminViewAdvice {
    private final AdminDisplayProperties properties;

    public AdminViewAdvice(AdminDisplayProperties properties) {
        this.properties = properties;
    }

    @ModelAttribute("adminRefreshSeconds")
    public int adminRefreshSeconds() {
        return properties.getRefreshSeconds();
    }
}
