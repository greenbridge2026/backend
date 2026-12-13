package com.globalisor.backend.controller;

import com.globalisor.backend.model.AmlWatchlistRecord;
import com.globalisor.backend.repository.AmlWatchlistRepository;
import com.globalisor.backend.service.AmlDataIngestionService;
import com.globalisor.backend.service.AmlScreeningService;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;

@CrossOrigin(origins = "*", maxAge = 3600)
@RestController
@RequestMapping("/api/admin/aml")
public class AmlController {

    @Autowired
    private AmlDataIngestionService amlDataIngestionService;

    @Autowired
    private AmlScreeningService amlScreeningService;

    @Autowired
    private AmlWatchlistRepository amlWatchlistRepository;

    /**
     * Get AML Watchlist Warehouse status & statistics
     */
    @GetMapping("/stats")
    public ResponseEntity<?> getStats() {
        return ResponseEntity.ok(amlDataIngestionService.getSyncStats());
    }

    /**
     * Trigger live XML ingestion from UN & OFAC feeds
     */
    @PostMapping("/sync")
    public ResponseEntity<?> triggerLiveSync() {
        return ResponseEntity.ok(amlDataIngestionService.syncLiveWatchlistsAsync());
    }

    /**
     * Test screening endpoint for any individual or entity
     */
    @PostMapping("/screen")
    public ResponseEntity<?> screenPerson(@RequestBody Map<String, String> payload) {
        String name = payload.getOrDefault("name", "");
        String idNumber = payload.getOrDefault("idNumber", "");
        String nationality = payload.getOrDefault("nationality", "");
        String dob = payload.getOrDefault("dob", "");

        AmlScreeningService.AmlScreeningResult result = amlScreeningService.screenPerson(name, idNumber, nationality, dob);
        return ResponseEntity.ok(result);
    }

    /**
     * Render previewed AML Case Report HTML into an A4 PDF download
     */
    @PostMapping("/report/pdf")
    public ResponseEntity<byte[]> downloadAmlReportPdf(@RequestBody Map<String, Object> body) {
        String bodyHtml = body != null && body.get("html") != null ? String.valueOf(body.get("html")) : "<p>No AML report content.</p>";
        String fileName = body != null && body.get("fileName") != null
                ? String.valueOf(body.get("fileName")).replaceAll("[^a-zA-Z0-9._-]", "_")
                : "AML_Screening_Report.pdf";
        if (!fileName.toLowerCase().endsWith(".pdf")) fileName += ".pdf";

        String sanitized = bodyHtml
                .replaceAll("<br\\s*(?<!/)>", "<br/>")
                .replaceAll("<hr\\s*(?<!/)>", "<hr/>")
                .replaceAll("<(img\\b[^>]*?)(?<!/)>", "<$1/>")
                .replaceAll("&(?!(amp|lt|gt|quot|apos|#\\d+|#x[0-9a-fA-F]+);)", "&amp;");

        String xhtml = "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Strict//EN\" \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd\">\n"
                + "<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><meta charset=\"UTF-8\"/><style>"
                + "@page { size: A4; margin: 16mm 14mm; @bottom-center { content: counter(page); font-size: 9pt; color: #64748b; } }"
                + "body { font-family: Helvetica, Arial, sans-serif; font-size: 9.5pt; line-height: 1.4; color: #0f172a; }"
                + "table { width: 100%; border-collapse: collapse; margin: 8px 0; }"
                + "th { background: #e2e8f0; color: #0f172a; font-weight: bold; text-align: left; padding: 6px 8px; font-size: 8.5pt; }"
                + "td { padding: 6px 8px; vertical-align: top; font-size: 8.5pt; border-bottom: 1px solid #f1f5f9; }"
                + "tr:nth-child(even) td { background: #f8fafc; }"
                + "h1 { font-size: 16pt; color: #1e3a8a; margin: 0 0 12px 0; }"
                + "h2 { font-size: 11pt; color: #0f172a; border-bottom: 1.5px solid #0f172a; padding-bottom: 3px; margin: 14px 0 6px 0; }"
                + "</style></head><body>"
                + sanitized
                + "</body></html>";

        try (ByteArrayOutputStream pdfOut = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.withHtmlContent(xhtml, null);
            builder.toStream(pdfOut);
            builder.run();
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                    .contentType(MediaType.APPLICATION_PDF)
                    .body(pdfOut.toByteArray());
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * Screen an entire incorporation application (applicant, directors, shareholders, ubos)
     */
    @PostMapping("/screen-application")
    public ResponseEntity<?> screenApplication(@RequestBody Map<String, Object> payload) {
        Map<String, Object> result = amlScreeningService.screenIncorporationApplication(payload);
        return ResponseEntity.ok(result);
    }

    /**
     * Search sanctions warehouse records
     */
    @GetMapping("/search")
    public ResponseEntity<?> searchRecords(
            @RequestParam(value = "q", defaultValue = "") String query,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {

        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "lastUpdated"));
        Page<AmlWatchlistRecord> records;

        if (query == null || query.trim().isEmpty()) {
            records = amlWatchlistRepository.findAll(pageRequest);
        } else {
            records = amlWatchlistRepository.searchRecords(query.trim(), pageRequest);
        }

        Map<String, Object> response = new HashMap<>();
        response.put("records", records.getContent());
        response.put("totalElements", records.getTotalElements());
        response.put("totalPages", records.getTotalPages());
        response.put("currentPage", records.getNumber());

        return ResponseEntity.ok(response);
    }
}
