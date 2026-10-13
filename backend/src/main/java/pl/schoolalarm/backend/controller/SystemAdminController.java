package pl.schoolalarm.backend.controller;

import java.security.Principal;
import java.util.List;

import jakarta.validation.Valid;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import pl.schoolalarm.backend.dto.AdminTablePage;
import pl.schoolalarm.backend.dto.AdminTableSummary;
import pl.schoolalarm.backend.dto.SchoolForm;
import pl.schoolalarm.backend.service.AdminDataService;

@Controller
public class SystemAdminController {

    private final AdminDataService data;

    public SystemAdminController(AdminDataService data) {
        this.data = data;
    }

    @GetMapping("/")
    public String root() {
        return "redirect:/admin";
    }

    @GetMapping("/admin")
    public String dashboard(Model model, Principal principal) {
        List<AdminTableSummary> summaries = common(model, principal, "dashboard");
        model.addAttribute("totalSchools", count(summaries, "schools"));
        model.addAttribute("totalDevices", count(summaries, "devices"));
        model.addAttribute("activeAlarms", data.activeAlarms());
        model.addAttribute("pendingNotifications", data.pendingNotifications());
        return "admin/dashboard";
    }

    @GetMapping("/admin/schools")
    public String schools(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
                          Model model, Principal principal) {
        model.addAttribute("schoolForm", new SchoolForm());
        schoolPage(model, principal, page, size);
        return "admin/schools";
    }

    @PostMapping("/admin/schools")
    public String createSchool(@Valid @ModelAttribute("schoolForm") SchoolForm form, BindingResult binding,
                               Model model, Principal principal, RedirectAttributes redirects) {
        if (binding.hasErrors()) {
            schoolPage(model, principal, 0, 25);
            return "admin/schools";
        }
        data.createSchool(form.getName());
        redirects.addFlashAttribute("success", "Utworzono szkołę „" + form.getName() + "”.");
        return "redirect:/admin/schools";
    }

    @GetMapping("/admin/records/{slug}")
    public String records(@PathVariable String slug, @RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "25") int size, Model model, Principal principal) {
        AdminTablePage result = data.page(slug, page, size);
        common(model, principal, slug);
        page(model, result);
        return "admin/records";
    }

    private void schoolPage(Model model, Principal principal, int page, int size) {
        AdminTablePage result = data.page("schools", page, size);
        common(model, principal, "schools");
        page(model, result);
    }

    private List<AdminTableSummary> common(Model model, Principal principal, String selectedTable) {
        List<AdminTableSummary> summaries = data.summaries();
        model.addAttribute("tables", summaries);
        model.addAttribute("currentUsername", principal.getName());
        model.addAttribute("selectedTable", selectedTable);
        return summaries;
    }

    private void page(Model model, AdminTablePage result) {
        model.addAttribute("table", result.table());
        model.addAttribute("columns", result.table().columns());
        model.addAttribute("rows", result.rows());
        model.addAttribute("page", result.page());
        model.addAttribute("size", result.size());
        model.addAttribute("totalRows", result.totalRows());
        model.addAttribute("totalPages", result.totalPages());
    }

    private long count(List<AdminTableSummary> summaries, String slug) {
        return summaries.stream().filter(table -> table.slug().equals(slug)).findFirst().orElseThrow().rowCount();
    }
}
