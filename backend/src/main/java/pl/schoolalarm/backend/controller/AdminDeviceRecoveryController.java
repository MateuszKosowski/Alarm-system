package pl.schoolalarm.backend.controller;

import java.security.Principal;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import pl.schoolalarm.backend.service.AdminDataService;
import pl.schoolalarm.backend.service.MembershipPushRecoveryService;

/** Existing /admin/** authorization requires password + MFA; POST also requires the normal CSRF token. */
@Controller
public class AdminDeviceRecoveryController {
    private final MembershipPushRecoveryService recovery;
    private final AdminDataService admin;

    public AdminDeviceRecoveryController(MembershipPushRecoveryService recovery, AdminDataService admin) {
        this.recovery = recovery;
        this.admin = admin;
    }

    @GetMapping("/admin/device-recovery")
    public String page(@RequestParam(required = false) UUID deviceId, Model model, Principal principal) {
        model.addAttribute("tables", admin.summaries());
        model.addAttribute("currentUsername", principal.getName());
        model.addAttribute("selectedTable", "device-recovery");
        if (deviceId != null) {
            model.addAttribute("installation", recovery.find(deviceId));
        }
        return "admin/device-recovery";
    }

    @PostMapping("/admin/devices/{id}/release-push-route")
    public String release(@PathVariable UUID id, @RequestParam String confirmation, Principal principal,
                          RedirectAttributes redirects) {
        if (!"RELEASE".equals(confirmation)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        recovery.release(id, principal.getName());
        redirects.addFlashAttribute("success",
                "Zakończono dostęp starej instalacji i zwolniono jej trasy Pushy do ponownej rejestracji.");
        return "redirect:/admin/device-recovery?deviceId=" + id;
    }
}
