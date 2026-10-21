package pl.schoolalarm.backend.controller;

import java.security.Principal;
import java.util.UUID;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import pl.schoolalarm.backend.dto.AdminDeletionPreview;
import pl.schoolalarm.backend.service.AdminDataService;
import pl.schoolalarm.backend.service.AdminDeletionService;

/** Covered by the existing /admin password + MFA policy and normal POST CSRF checks. */
@Controller
public class AdminDeletionController {
    private final AdminDeletionService deletion;
    private final AdminDataService data;

    public AdminDeletionController(AdminDeletionService deletion, AdminDataService data) {
        this.deletion = deletion;
        this.data = data;
    }

    @GetMapping("/admin/schools/{id}/delete")
    public String school(@PathVariable UUID id, Model model, Principal principal) {
        return preview(deletion.schoolPreview(id), model, principal);
    }

    @GetMapping("/admin/devices/{id}/delete")
    public String device(@PathVariable UUID id, Model model, Principal principal) {
        return preview(deletion.devicePreview(id), model, principal);
    }

    @GetMapping("/admin/join-codes/{id}/delete")
    public String joinCode(@PathVariable UUID id, Model model, Principal principal) {
        return preview(deletion.joinCodePreview(id), model, principal);
    }

    @PostMapping("/admin/schools/{id}/delete")
    public String deleteSchool(@PathVariable UUID id, @RequestParam String confirmation, Principal principal,
            RedirectAttributes redirects) {
        try {
            deletion.deleteSchool(id, confirmation, principal.getName());
        } catch (AdminDeletionService.ConfirmationMismatch exception) {
            redirects.addFlashAttribute("error", "Nazwa nie jest zgodna. Niczego nie usunięto.");
            return "redirect:/admin/schools/" + id + "/delete";
        }
        redirects.addFlashAttribute("success", "Usunięto szkołę i wszystkie powiązane z nią dane. Dostęp jej urządzeń został zakończony.");
        return "redirect:/admin/schools";
    }

    @PostMapping("/admin/devices/{id}/delete")
    public String deleteDevice(@PathVariable UUID id, @RequestParam String confirmation, Principal principal,
            RedirectAttributes redirects) {
        try {
            deletion.deleteDevice(id, confirmation, principal.getName());
        } catch (AdminDeletionService.ConfirmationMismatch exception) {
            redirects.addFlashAttribute("error", "Identyfikator nie jest zgodny. Niczego nie usunięto.");
            return "redirect:/admin/devices/" + id + "/delete";
        }
        redirects.addFlashAttribute("success", "Usunięto urządzenie i zakończono jego dostęp. Historia alarmów szkoły została zachowana.");
        return "redirect:/admin/records/devices";
    }

    @PostMapping("/admin/join-codes/{id}/delete")
    public String deleteJoinCode(@PathVariable UUID id, @RequestParam String confirmation, Principal principal,
            RedirectAttributes redirects) {
        try {
            deletion.deleteJoinCode(id, confirmation, principal.getName());
        } catch (AdminDeletionService.ConfirmationMismatch exception) {
            redirects.addFlashAttribute("error", "Wpisz USUŃ, aby potwierdzić. Niczego nie usunięto.");
            return "redirect:/admin/join-codes/" + id + "/delete";
        }
        redirects.addFlashAttribute("success", "Usunięto kod QR. Nie można nim już dołączyć do szkoły. Dostęp dotychczasowych użytkowników został zachowany.");
        return "redirect:/admin/join-codes";
    }

    private String preview(AdminDeletionPreview preview, Model model, Principal principal) {
        model.addAttribute("tables", data.summaries());
        model.addAttribute("currentUsername", principal.getName());
        model.addAttribute("selectedTable", switch (preview.kind()) {
            case "school" -> "schools";
            case "join-code" -> "school_join_codes";
            default -> "devices";
        });
        model.addAttribute("deletion", preview);
        return "admin/delete-confirmation";
    }
}
