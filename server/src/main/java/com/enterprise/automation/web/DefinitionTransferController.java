package com.enterprise.automation.web;

import com.enterprise.automation.domain.DefinitionSnapshot;
import com.enterprise.automation.service.DefinitionTransferService;
import com.enterprise.automation.transfer.PlanView;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

@Controller
@RequestMapping("/admin/definitions")
public class DefinitionTransferController {

    private final DefinitionTransferService transferService;

    public DefinitionTransferController(DefinitionTransferService transferService) {
        this.transferService = transferService;
    }

    @GetMapping
    public String index(Model model) {
        model.addAttribute("pageTitle", "Job file");
        model.addAttribute("activeNav", "definitions");
        model.addAttribute("snapshots", transferService.history());
        return "admin/definitions";
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> exportFile() {
        byte[] body = transferService.exportJson().getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=justrunit-jobs.json")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    @PostMapping("/import")
    public String importFile(@RequestParam("file") MultipartFile file, RedirectAttributes ra) {
        if (file == null || file.isEmpty()) {
            ra.addFlashAttribute("message", "Choose a JSON job file.");
            return "redirect:/admin/definitions";
        }
        if (file.getSize() > 1_000_000) {
            ra.addFlashAttribute("message", "Job file is too large.");
            return "redirect:/admin/definitions";
        }
        try {
            String json = new String(file.getBytes(), StandardCharsets.UTF_8);
            var plan = transferService.startImport(json);
            return "redirect:/admin/definitions/plans/" + plan.getId();
        } catch (ResponseStatusException ex) {
            ra.addFlashAttribute("message", ex.getReason() != null ? ex.getReason() : "Could not read the job file");
            return "redirect:/admin/definitions";
        } catch (Exception ex) {
            ra.addFlashAttribute("message", "Could not read the job file");
            return "redirect:/admin/definitions";
        }
    }

    @GetMapping("/plans/{id}")
    public String plan(@PathVariable Long id, Model model) {
        PlanView plan = transferService.view(id);
        model.addAttribute("pageTitle", "IMPORT".equals(plan.mode()) ? "Import plan" : "Restore plan");
        model.addAttribute("activeNav", "definitions");
        model.addAttribute("plan", plan);
        return "admin/definition-plan";
    }

    @PostMapping("/plans/{id}/apply")
    public String apply(@PathVariable Long id,
                        @RequestParam(name = "change", required = false) List<String> changes,
                        RedirectAttributes ra) {
        try {
            Long snapshotId = transferService.apply(id, changes == null ? Set.of() : Set.copyOf(changes));
            ra.addFlashAttribute("message",
                    "Applied. Snapshot " + snapshotId + " can restore the definitions from before this change.");
        } catch (ResponseStatusException ex) {
            ra.addFlashAttribute("message", ex.getReason() != null ? ex.getReason() : "Apply failed");
            if (ex.getStatusCode() == HttpStatus.BAD_REQUEST || ex.getStatusCode() == HttpStatus.CONFLICT) {
                return "redirect:/admin/definitions/plans/" + id;
            }
        }
        return "redirect:/admin/definitions";
    }

    @PostMapping("/snapshots/{id}/restore")
    public String restore(@PathVariable Long id) {
        var plan = transferService.startRestore(id);
        return "redirect:/admin/definitions/plans/" + plan.getId();
    }

    @GetMapping("/snapshots/{id}/download")
    public ResponseEntity<byte[]> downloadSnapshot(@PathVariable Long id) {
        DefinitionSnapshot snapshot = transferService.snapshot(id);
        byte[] body = snapshot.getDocumentJson().getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=justrunit-jobs-snapshot-" + id + ".json")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }
}
