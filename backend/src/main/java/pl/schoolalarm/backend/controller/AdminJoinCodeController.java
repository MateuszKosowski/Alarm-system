package pl.schoolalarm.backend.controller;

import java.security.Principal;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import pl.schoolalarm.backend.dto.SchoolJoinCodeForm;
import pl.schoolalarm.backend.dto.SchoolJoinCodePage;
import pl.schoolalarm.backend.dto.SchoolJoinCodeView;
import pl.schoolalarm.backend.service.AdminDataService;
import pl.schoolalarm.backend.service.QrCodeService;
import pl.schoolalarm.backend.service.SchoolJoinCodeService;

@Controller
public class AdminJoinCodeController {

    private final SchoolJoinCodeService joinCodes;
    private final AdminDataService adminData;
    private final QrCodeService qr;

    public AdminJoinCodeController(SchoolJoinCodeService joinCodes, AdminDataService adminData, QrCodeService qr) {
        this.joinCodes = joinCodes;
        this.adminData = adminData;
        this.qr = qr;
    }

    @InitBinder("joinCodeForm")
    void joinCodeFields(WebDataBinder binder) {
        binder.setAllowedFields("schoolId", "roleId");
    }

    @GetMapping("/admin/join-codes")
    public String list(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
                       Model model, Principal principal) {
        model.addAttribute("joinCodeForm", new SchoolJoinCodeForm());
        listPage(model, principal, page, size);
        return "admin/join-codes";
    }

    @PostMapping("/admin/join-codes")
    public String create(@Valid @ModelAttribute("joinCodeForm") SchoolJoinCodeForm form, BindingResult binding,
                         Model model, Principal principal, RedirectAttributes redirects) {
        if (binding.hasErrors()) {
            listPage(model, principal, 0, 25);
            return "admin/join-codes";
        }
        UUID id = joinCodes.create(form.getSchoolId(), form.getRoleId());
        redirects.addFlashAttribute("success", "Wygenerowano kod dołączenia do szkoły.");
        return "redirect:/admin/join-codes/" + id;
    }

    @GetMapping("/admin/join-codes/{id}")
    public String details(@PathVariable UUID id, Model model, Principal principal) {
        SchoolJoinCodeView code = joinCodes.find(id);
        common(model, principal);
        model.addAttribute("joinCode", code);
        model.addAttribute("qrSvg", qr.svg(code.code()));
        return "admin/join-code";
    }

    @GetMapping("/admin/join-codes/{id}/qr.svg")
    public ResponseEntity<String> downloadQr(@PathVariable UUID id) {
        SchoolJoinCodeView code = joinCodes.find(id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("image/svg+xml;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("join-code-" + id + ".svg").build().toString())
                .body(qr.svg(code.code()));
    }

    private void listPage(Model model, Principal principal, int page, int size) {
        SchoolJoinCodePage result = joinCodes.page(page, size);
        common(model, principal);
        model.addAttribute("schools", joinCodes.schools());
        model.addAttribute("roles", joinCodes.roles());
        model.addAttribute("ttlLabel", joinCodes.ttlLabel());
        model.addAttribute("rows", result.rows());
        model.addAttribute("page", result.page());
        model.addAttribute("size", result.size());
        model.addAttribute("totalRows", result.totalRows());
        model.addAttribute("totalPages", result.totalPages());
    }

    private void common(Model model, Principal principal) {
        model.addAttribute("tables", adminData.summaries());
        model.addAttribute("currentUsername", principal.getName());
        model.addAttribute("selectedTable", "school_join_codes");
    }
}
