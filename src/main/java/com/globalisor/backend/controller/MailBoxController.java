package com.globalisor.backend.controller;

import com.globalisor.backend.model.MailBoxItem;
import com.globalisor.backend.model.Notification;
import com.globalisor.backend.model.User;
import com.globalisor.backend.repository.MailBoxRepository;
import com.globalisor.backend.repository.NotificationRepository;
import com.globalisor.backend.repository.RequirementRepository;
import com.globalisor.backend.repository.UserRepository;
import com.globalisor.backend.security.TenantContext;
import com.globalisor.backend.service.EmailService;
import com.globalisor.backend.service.GcpStorageService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/mailbox")
public class MailBoxController {

    @Autowired
    private MailBoxRepository mailBoxRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired(required = false)
    private RequirementRepository requirementRepository;

    @Autowired
    private HttpServletRequest httpServletRequest;

    @Autowired(required = false)
    private GcpStorageService gcpStorageService;

    @Autowired(required = false)
    private EmailService emailService;

    @Autowired(required = false)
    private NotificationRepository notificationRepository;

    @GetMapping
    public ResponseEntity<Map<String, Object>> listMailItems(
            @RequestParam(value = "status", required = false) String statusFilter,
            @RequestParam(value = "mailType", required = false) String mailTypeFilter,
            @RequestParam(value = "clientId", required = false) String clientIdFilter,
            @RequestParam(value = "clientEmail", required = false) String clientEmailFilter,
            @RequestParam(value = "companyName", required = false) String companyNameFilter,
            @RequestParam(value = "q", required = false) String query
    ) {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<MailBoxItem> all = mailBoxRepository.findAllByOrderByCreatedAtDesc();

        String stFilter = statusFilter != null ? statusFilter.trim().toUpperCase() : "ALL";
        String typeFilter = mailTypeFilter != null ? mailTypeFilter.trim().toLowerCase() : "";
        String cidFilter = clientIdFilter != null ? clientIdFilter.trim() : "";
        String cemailFilter = clientEmailFilter != null ? clientEmailFilter.trim().toLowerCase() : "";
        String compFilter = companyNameFilter != null ? companyNameFilter.trim().toLowerCase() : "";
        String q = query != null ? query.trim().toLowerCase() : "";
        String thisMonthPrefix = LocalDate.now().toString().substring(0, 7);

        int totalCount = 0;
        int unreadCount = 0;
        int readCount = 0;
        int forwardedCount = 0;
        int thisMonthCount = 0;

        List<MailBoxItem> filtered = new ArrayList<>();
        for (MailBoxItem item : all) {
            if (!TenantContext.matchesTenant(item.getTenantId(), activeTenant)) continue;

            // Scope by client if requested (e.g., Client Portal)
            if (!cidFilter.isEmpty() || !cemailFilter.isEmpty() || !compFilter.isEmpty()) {
                boolean matchesCid = !cidFilter.isEmpty() && cidFilter.equals(item.getClientId());
                boolean matchesEmail = !cemailFilter.isEmpty()
                        && item.getClientEmail() != null
                        && cemailFilter.equalsIgnoreCase(item.getClientEmail().trim());
                boolean matchesComp = !compFilter.isEmpty()
                        && item.getCompanyName() != null
                        && compFilter.equalsIgnoreCase(item.getCompanyName().trim());
                if (!matchesCid && !matchesEmail && !matchesComp) continue;
            }

            totalCount++;
            String st = item.getStatus() != null ? item.getStatus().toUpperCase() : "UNREAD";
            if ("UNREAD".equals(st)) unreadCount++;
            else if ("READ".equals(st)) readCount++;
            else if ("FORWARDED".equals(st)) forwardedCount++;

            if (item.getReceivedDate() != null && item.getReceivedDate().startsWith(thisMonthPrefix)) {
                thisMonthCount++;
            }

            if (!"ALL".equals(stFilter) && !stFilter.equals(st)) continue;
            if (!typeFilter.isEmpty() && !"all".equals(typeFilter)) {
                if (item.getMailType() == null || !item.getMailType().toLowerCase().contains(typeFilter)) continue;
            }
            if (!q.isEmpty()) {
                String haystack = String.join(" ",
                        safeStr(item.getMailRef()),
                        safeStr(item.getCompanyName()),
                        safeStr(item.getClientName()),
                        safeStr(item.getClientEmail()),
                        safeStr(item.getSenderName()),
                        safeStr(item.getSubject()),
                        safeStr(item.getMailType()),
                        safeStr(item.getFileName())
                ).toLowerCase();
                if (!haystack.contains(q)) continue;
            }

            filtered.add(item);
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("totalCount", totalCount);
        summary.put("unreadCount", unreadCount);
        summary.put("readCount", readCount);
        summary.put("forwardedCount", forwardedCount);
        summary.put("thisMonthCount", thisMonthCount);

        Map<String, Object> resp = new HashMap<>();
        resp.put("items", filtered);
        resp.put("summary", summary);
        resp.put("bucketConfigured", gcpStorageService != null && gcpStorageService.isInitialized());
        resp.put("bucketName", gcpStorageService != null ? gcpStorageService.getBucketName() : "");
        return ResponseEntity.ok(resp);
    }

    @GetMapping("/clients")
    public ResponseEntity<List<Map<String, Object>>> getClientsForMailBox() {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<Map<String, Object>> result = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();

        if (requirementRepository != null) {
            requirementRepository.findAll().forEach(r -> {
                if (!TenantContext.matchesTenant(r.getTenantId(), activeTenant)) return;
                Map<String, Object> d = r.getData();
                if (d == null) return;
                Object rawCo = d.get("companyName");
                if (rawCo == null) rawCo = d.get("proposedCompanyName");
                if (rawCo == null && d.get("names") instanceof List<?> nl && !nl.isEmpty()) rawCo = nl.get(0);
                String compName = rawCo != null ? String.valueOf(rawCo).trim() : "";
                String cName = "";
                String cEmail = "";
                if (d.get("contact") instanceof Map<?, ?> c) {
                    String fn = c.get("firstName") != null ? String.valueOf(c.get("firstName")).trim() : "";
                    String ln = c.get("lastName") != null ? String.valueOf(c.get("lastName")).trim() : "";
                    cName = (fn + " " + ln).trim();
                    cEmail = c.get("email") != null ? String.valueOf(c.get("email")).trim() : "";
                }
                if (!compName.isEmpty() || !cEmail.isEmpty()) {
                    String key = (compName + "|" + cEmail).toLowerCase();
                    if (!seenKeys.contains(key)) {
                        seenKeys.add(key);
                        Map<String, Object> row = new HashMap<>();
                        row.put("clientId", r.getUserId() != null ? r.getUserId() : r.getId());
                        row.put("companyName", !compName.isEmpty() ? compName : cName);
                        row.put("clientName", !cName.isEmpty() ? cName : compName);
                        row.put("clientEmail", cEmail);
                        result.add(row);
                    }
                }
            });
        }

        for (User u : userRepository.findAll()) {
            if (!TenantContext.matchesTenant(u.getTenantId(), activeTenant)) continue;
            boolean isClientUser = u.getRole() == null
                    || "USER".equalsIgnoreCase(u.getRole())
                    || "CLIENT".equalsIgnoreCase(u.getRole());
            if (!isClientUser) continue;
            String name = (safeStr(u.getFirstName()) + " " + safeStr(u.getLastName())).trim();
            String comp = safeStr(u.getCompanyName());
            if (comp.isEmpty() || "N/A".equalsIgnoreCase(comp)) comp = name;
            String email = safeStr(u.getEmail());
            if (comp.isEmpty() && email.isEmpty()) continue;
            String key = (comp + "|" + email).toLowerCase();
            if (seenKeys.contains(key)) continue;
            seenKeys.add(key);
            Map<String, Object> row = new HashMap<>();
            row.put("clientId", u.getId());
            row.put("companyName", comp);
            row.put("clientName", !name.isEmpty() ? name : comp);
            row.put("clientEmail", email);
            result.add(row);
        }

        result.sort(Comparator.comparing(m -> safeStr((String) m.get("companyName")).toLowerCase()));
        return ResponseEntity.ok(result);
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> uploadMailItem(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "clientId", required = false) String clientId,
            @RequestParam(value = "companyName", required = false) String companyName,
            @RequestParam(value = "clientName", required = false) String clientName,
            @RequestParam(value = "clientEmail", required = false) String clientEmail,
            @RequestParam(value = "senderName", required = false) String senderName,
            @RequestParam(value = "mailType", defaultValue = "General") String mailType,
            @RequestParam(value = "subject", required = false) String subject,
            @RequestParam(value = "receivedDate", required = false) String receivedDate,
            @RequestParam(value = "notes", required = false) String notes,
            @RequestParam(value = "notifyClient", defaultValue = "true") boolean notifyClient,
            @RequestParam(value = "uploadedBy", defaultValue = "Admin") String uploadedBy
    ) {
        Map<String, Object> resp = new HashMap<>();
        if (file == null || file.isEmpty()) {
            resp.put("error", "Please select a scanned PDF or image file to upload.");
            return ResponseEntity.badRequest().body(resp);
        }
        if ((companyName == null || companyName.isBlank()) && (clientName == null || clientName.isBlank())) {
            resp.put("error", "Please select a client or enter a company/client name.");
            return ResponseEntity.badRequest().body(resp);
        }
        if (gcpStorageService == null || !gcpStorageService.isInitialized()) {
            resp.put("error", "GCP Storage bucket is not initialized. Please check GCP credentials.");
            return ResponseEntity.status(503).body(resp);
        }

        try {
            String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
            String cleanTenant = activeTenant.replaceAll("[^a-zA-Z0-9_-]", "_");
            String cleanClient = (clientId != null && !clientId.isBlank())
                    ? clientId.replaceAll("[^a-zA-Z0-9_-]", "_")
                    : "unlinked";
            String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "scanned-mail.pdf";
            String safeFileName = originalName.replaceAll("[^a-zA-Z0-9._-]", "_");
            String mailRef = generateNextMailRef(activeTenant);
            String blobName = String.format("tenants/%s/clients/%s/mailbox/%s_%s",
                    cleanTenant, cleanClient, mailRef, safeFileName);

            String contentType = file.getContentType() != null && !file.getContentType().isBlank()
                    ? file.getContentType()
                    : "application/pdf";

            gcpStorageService.uploadFile(blobName, file.getBytes(), contentType);

            MailBoxItem item = new MailBoxItem();
            item.setMailRef(mailRef);
            item.setTenantId(activeTenant);
            String resolvedClientId = clientId != null ? clientId.trim() : "";
            String resolvedCompany = companyName != null ? companyName.trim() : "";
            String resolvedClientName = clientName != null ? clientName.trim() : "";
            String resolvedEmail = clientEmail != null ? clientEmail.trim() : "";

            // Auto-resolve clientId / email from UserRepository if staff typed company/email manually
            if ((resolvedClientId.isEmpty() || resolvedEmail.isEmpty()) && userRepository != null) {
                for (User u : userRepository.findAll()) {
                    if (!TenantContext.matchesTenant(u.getTenantId(), activeTenant)) continue;
                    boolean emailMatch = !resolvedEmail.isEmpty() && u.getEmail() != null && resolvedEmail.equalsIgnoreCase(u.getEmail().trim());
                    boolean compMatch = !resolvedCompany.isEmpty() && u.getCompanyName() != null && resolvedCompany.equalsIgnoreCase(u.getCompanyName().trim());
                    if (emailMatch || compMatch) {
                        if (resolvedClientId.isEmpty()) resolvedClientId = u.getId();
                        if (resolvedEmail.isEmpty() && u.getEmail() != null) resolvedEmail = u.getEmail().trim();
                        if (resolvedClientName.isEmpty()) {
                            resolvedClientName = (safeStr(u.getFirstName()) + " " + safeStr(u.getLastName())).trim();
                        }
                        break;
                    }
                }
            }

            item.setClientId(resolvedClientId);
            item.setCompanyName(resolvedCompany);
            item.setClientName(resolvedClientName);
            item.setClientEmail(resolvedEmail);
            item.setSenderName(senderName != null && !senderName.isBlank() ? senderName.trim() : "Postal / Courier");
            item.setMailType(mailType != null && !mailType.isBlank() ? mailType.trim() : "General");
            item.setSubject(subject != null && !subject.isBlank() ? subject.trim() : originalName);
            item.setReceivedDate(receivedDate != null && !receivedDate.isBlank() ? receivedDate.trim() : LocalDate.now().toString());
            item.setNotes(notes != null ? notes.trim() : "");
            item.setFileName(originalName);
            item.setContentType(contentType);
            item.setFileSize(file.getSize());
            item.setGcsBucket(gcpStorageService.getBucketName());
            item.setGcsBlobName(blobName);
            item.setStatus("UNREAD");
            item.setUploadedBy(uploadedBy);
            item.setCreatedAt(System.currentTimeMillis());

            boolean emailSent = false;
            if (notifyClient && emailService != null && item.getClientEmail() != null && !item.getClientEmail().isBlank()) {
                emailSent = emailService.sendMailBoxNotificationEmail(
                        item.getClientEmail(),
                        item.getClientName(),
                        item.getCompanyName(),
                        item.getMailRef(),
                        item.getSenderName(),
                        item.getMailType(),
                        item.getSubject(),
                        item.getReceivedDate(),
                        item.getTenantId()
                );
                if (emailSent) {
                    item.setEmailSentAt(System.currentTimeMillis());
                }
            }

            MailBoxItem saved = mailBoxRepository.save(item);

            boolean systemNotified = false;
            if (notificationRepository != null && !resolvedClientId.isEmpty()) {
                try {
                    Notification notif = new Notification();
                    notif.setClientId(resolvedClientId);
                    notif.setTitle("New Scanned Mail (" + saved.getMailRef() + ")");
                    notif.setMessage(saved.getSenderName() + " — " + saved.getSubject()
                            + (!resolvedCompany.isEmpty() ? " (" + resolvedCompany + ")" : ""));
                    notif.setType("MAILBOX");
                    notif.setRelatedId(saved.getId());
                    notif.setLink("/client/portal.html?tab=mailbox");
                    notif.setPriority("Info");
                    notif.setTimestamp(System.currentTimeMillis());
                    notificationRepository.save(notif);
                    systemNotified = true;
                } catch (Exception ignored) {}
            }

            resp.put("status", "success");
            resp.put("item", saved);
            resp.put("emailSent", emailSent);
            resp.put("systemNotified", systemNotified);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            resp.put("error", "Failed to upload mail scan to GCP bucket: " + e.getMessage());
            return ResponseEntity.internalServerError().body(resp);
        }
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<?> downloadMailItem(@PathVariable String id) {
        com.globalisor.backend.security.UserDetailsImpl user = com.globalisor.backend.security.DocumentAccessGuard.getCurrentUser();
        if (user == null) {
            return ResponseEntity.status(401)
                    .body(Map.of("success", false, "error", "Unauthorized: Authentication required"));
        }
        Optional<MailBoxItem> opt = mailBoxRepository.findById(id);
        if (opt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        MailBoxItem item = opt.get();
        if (!com.globalisor.backend.security.DocumentAccessGuard.canAccessRecord(user, item.getTenantId(), item.getClientId(), item.getClientEmail())) {
            return ResponseEntity.status(403)
                    .body(Map.of("success", false, "error", "Forbidden: You do not have access to this mail item"));
        }
        if (gcpStorageService == null || !gcpStorageService.isInitialized() || item.getGcsBlobName() == null) {
            return ResponseEntity.status(404).body(Map.of("error", "Mail file not found in GCP storage."));
        }
        try {
            InputStream is = gcpStorageService.getDownloadInputStream(item.getGcsBlobName());
            if (is == null) {
                return ResponseEntity.status(404).body(Map.of("error", "File object missing in GCP bucket."));
            }
            MediaType mediaType = MediaType.APPLICATION_OCTET_STREAM;
            if (item.getContentType() != null && !item.getContentType().isBlank()) {
                try {
                    mediaType = MediaType.parseMediaType(item.getContentType());
                } catch (Exception ignored) {}
            }
            String fname = item.getFileName() != null ? item.getFileName().replace("\"", "") : "mail.pdf";
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + fname + "\"")
                    .body(new InputStreamResource(is));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/{id}/status")
    public ResponseEntity<Map<String, Object>> updateMailStatus(
            @PathVariable String id,
            @RequestBody Map<String, Object> body
    ) {
        Optional<MailBoxItem> opt = mailBoxRepository.findById(id);
        if (opt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        MailBoxItem item = opt.get();
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        if (!TenantContext.matchesTenant(item.getTenantId(), activeTenant)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        String newStatus = body != null && body.get("status") != null
                ? String.valueOf(body.get("status")).trim().toUpperCase()
                : "READ";
        item.setStatus(newStatus);
        if ("READ".equals(newStatus) && item.getReadAt() == null) {
            item.setReadAt(System.currentTimeMillis());
        }
        mailBoxRepository.save(item);
        return ResponseEntity.ok(Map.of("status", "success", "item", item));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> deleteMailItem(@PathVariable String id) {
        Optional<MailBoxItem> opt = mailBoxRepository.findById(id);
        if (opt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        MailBoxItem item = opt.get();
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        if (!TenantContext.matchesTenant(item.getTenantId(), activeTenant)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        try {
            if (gcpStorageService != null && gcpStorageService.isInitialized() && item.getGcsBlobName() != null) {
                gcpStorageService.deleteFile(item.getGcsBlobName());
            }
        } catch (Exception ignored) {}
        mailBoxRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("status", "deleted"));
    }

    private String generateNextMailRef(String tenantId) {
        int maxNum = 1000;
        for (MailBoxItem existing : mailBoxRepository.findAll()) {
            if (!TenantContext.matchesTenant(existing.getTenantId(), tenantId)) continue;
            String ref = existing.getMailRef();
            if (ref != null && ref.startsWith("MAIL-")) {
                try {
                    int n = Integer.parseInt(ref.substring(5).trim());
                    if (n > maxNum) maxNum = n;
                } catch (NumberFormatException ignored) {}
            }
        }
        return "MAIL-" + (maxNum + 1);
    }

    private String safeStr(String s) {
        return s != null ? s : "";
    }
}
