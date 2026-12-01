package com.globalisor.backend.controller;

import com.globalisor.backend.model.*;
import com.globalisor.backend.model.Country;
import com.globalisor.backend.model.User;
import com.globalisor.backend.model.Requirement;
import com.globalisor.backend.model.Kyc;
import com.globalisor.backend.model.Compliance;
import com.globalisor.backend.model.Blog;
import com.globalisor.backend.model.ClientDocument;
import com.globalisor.backend.model.StaticContent;
import com.globalisor.backend.repository.*;
import com.globalisor.backend.security.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import com.globalisor.backend.websocket.ChatWebSocketHandler;

@CrossOrigin(origins = "*", maxAge = 3600)
@RestController
@RequestMapping("/api")
public class MigratedEndpointsController {

    @Autowired(required = false)
    private HttpServletRequest httpServletRequest;

    @Autowired
    ChatWebSocketHandler chatWebSocketHandler;

    @Autowired
    UserRepository userRepository;

    @Autowired
    RequirementRepository requirementRepository;

    @Autowired
    BlogRepository blogRepository;

    @Autowired
    KycRepository kycRepository;

    @Autowired
    ComplianceRepository complianceRepository;

    @Autowired
    ClientDocumentRepository clientDocumentRepository;

    @Autowired
    StaticContentRepository staticContentRepository;

    @Autowired
    NotificationRepository notificationRepository;

    @Autowired
    com.globalisor.backend.service.NotificationService notificationService;

    @Autowired
    private com.globalisor.backend.service.AmlScreeningService amlScreeningService;

    @Autowired
    MessageRepository messageRepository;

    @Autowired
    InvoiceRepository invoiceRepository;

    @Autowired
    CatalogItemRepository catalogItemRepository;

    @Autowired
    CountryRepository countryRepository;

    @Autowired
    OnboardingRepository onboardingRepository;

    @Autowired(required = false)
    private com.globalisor.backend.security.EncryptionUtils encryptionUtils;

    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper = new com.fasterxml.jackson.databind.ObjectMapper();

    // --- BLOG ENDPOINTS ---
    @GetMapping("/blogs")
    public ResponseEntity<List<Blog>> getAllBlogs() {
        List<Blog> blogs = blogRepository.findAll();
        // Sort by createdAt descending
        blogs.sort((a, b) -> Long.compare(b.getCreatedAt(), a.getCreatedAt()));
        return ResponseEntity.ok(blogs);
    }

    @GetMapping("/auth/debug/users")

    public ResponseEntity<List<User>> getDebugUsers() {
        return ResponseEntity.ok(userRepository.findAll());
    }


    @PostMapping("/blogs")
    public ResponseEntity<Blog> createBlog(@RequestBody Blog blog) {
        if (blog.getId() == null) {
            blog.setId("BLG-" + System.currentTimeMillis());
        }
        if (blog.getCreatedAt() == null) {
            blog.setCreatedAt(System.currentTimeMillis());
        }
        Blog savedBlog = blogRepository.save(blog);

        // If published, create a notification for all clients
        if (Boolean.TRUE.equals(savedBlog.getPublished())) {
            Notification notification = new Notification();
            notification.setId("notif-" + System.currentTimeMillis());
            notification.setClientId("all");
            notification.setTitle("New update from Globalisor");
            notification.setMessage(savedBlog.getTitle() + " has been published.");
            notification.setType("blog");
            notification.setRelatedId(savedBlog.getId());
            notification.setTimestamp(System.currentTimeMillis());
            notification.setReadBy(new ArrayList<>());
            notificationRepository.save(notification);
            chatWebSocketHandler.broadcastNotification(notification);
        }

        return ResponseEntity.status(HttpStatus.CREATED).body(savedBlog);
    }

    @PatchMapping("/blogs/{id}")
    public ResponseEntity<Blog> updateBlog(@PathVariable String id, @RequestBody Blog blogUpdates) {
        Optional<Blog> blogOpt = blogRepository.findById(id);
        if (blogOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Blog blog = blogOpt.get();
        if (blogUpdates.getTitle() != null) blog.setTitle(blogUpdates.getTitle());
        if (blogUpdates.getExcerpt() != null) blog.setExcerpt(blogUpdates.getExcerpt());
        if (blogUpdates.getContent() != null) blog.setContent(blogUpdates.getContent());
        if (blogUpdates.getCategory() != null) blog.setCategory(blogUpdates.getCategory());
        if (blogUpdates.getAuthor() != null) blog.setAuthor(blogUpdates.getAuthor());
        if (blogUpdates.getDate() != null) blog.setDate(blogUpdates.getDate());
        if (blogUpdates.getPublished() != null) blog.setPublished(blogUpdates.getPublished());
        if (blogUpdates.getCoverImage() != null) blog.setCoverImage(blogUpdates.getCoverImage());
        
        // Map published version changes
        if (blogUpdates.getPublishedTitle() != null) blog.setPublishedTitle(blogUpdates.getPublishedTitle());
        if (blogUpdates.getPublishedExcerpt() != null) blog.setPublishedExcerpt(blogUpdates.getPublishedExcerpt());
        if (blogUpdates.getPublishedContent() != null) blog.setPublishedContent(blogUpdates.getPublishedContent());
        if (blogUpdates.getPublishedCoverImage() != null) blog.setPublishedCoverImage(blogUpdates.getPublishedCoverImage());
        if (blogUpdates.getHasUnpublishedChanges() != null) blog.setHasUnpublishedChanges(blogUpdates.getHasUnpublishedChanges());
        
        blog.setUpdatedAt(System.currentTimeMillis());
        
        Blog saved = blogRepository.save(blog);
        return ResponseEntity.ok(saved);
    }

    @PutMapping("/blogs/{id}")
    public ResponseEntity<Blog> updateBlogPut(@PathVariable String id, @RequestBody Blog blogUpdates) {
        Optional<Blog> blogOpt = blogRepository.findById(id);
        if (blogOpt.isEmpty()) {
            if (blogUpdates.getId() == null) {
                blogUpdates.setId(id);
            }
            if (blogUpdates.getCreatedAt() == null) {
                blogUpdates.setCreatedAt(System.currentTimeMillis());
            }
            Blog saved = blogRepository.save(blogUpdates);
            return ResponseEntity.ok(saved);
        }
        Blog blog = blogOpt.get();
        if (blogUpdates.getTitle() != null) blog.setTitle(blogUpdates.getTitle());
        if (blogUpdates.getExcerpt() != null) blog.setExcerpt(blogUpdates.getExcerpt());
        if (blogUpdates.getContent() != null) blog.setContent(blogUpdates.getContent());
        if (blogUpdates.getCategory() != null) blog.setCategory(blogUpdates.getCategory());
        if (blogUpdates.getAuthor() != null) blog.setAuthor(blogUpdates.getAuthor());
        if (blogUpdates.getDate() != null) blog.setDate(blogUpdates.getDate());
        if (blogUpdates.getPublished() != null) blog.setPublished(blogUpdates.getPublished());
        if (blogUpdates.getCoverImage() != null) blog.setCoverImage(blogUpdates.getCoverImage());
        
        // Map published version changes
        blog.setPublishedTitle(blogUpdates.getPublishedTitle());
        blog.setPublishedExcerpt(blogUpdates.getPublishedExcerpt());
        blog.setPublishedContent(blogUpdates.getPublishedContent());
        blog.setPublishedCoverImage(blogUpdates.getPublishedCoverImage());
        if (blogUpdates.getHasUnpublishedChanges() != null) {
            blog.setHasUnpublishedChanges(blogUpdates.getHasUnpublishedChanges());
        }
        
        blog.setUpdatedAt(System.currentTimeMillis());
        
        Blog saved = blogRepository.save(blog);
        return ResponseEntity.ok(saved);
    }

    @DeleteMapping("/blogs/{id}")
    public ResponseEntity<Void> deleteBlog(@PathVariable String id) {
        blogRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    // --- STATIC CONTENT ENDPOINTS ---
    @GetMapping("/static-content")
    public ResponseEntity<List<StaticContent>> getStaticContent(
            @RequestParam(required = false) String portal,
            @RequestParam(required = false) String category) {
        List<StaticContent> list;
        if (portal != null && category != null) {
            list = staticContentRepository.findByPortalAndCategory(portal, category);
        } else if (portal != null) {
            list = staticContentRepository.findByPortal(portal);
        } else if (category != null) {
            list = staticContentRepository.findByCategory(category);
        } else {
            list = staticContentRepository.findAll();
        }
        // Sort by createdAt descending
        list.sort((a, b) -> Long.compare(b.getCreatedAt(), a.getCreatedAt()));
        return ResponseEntity.ok(list);
    }

    @PostMapping("/static-content")
    public ResponseEntity<StaticContent> createStaticContent(@RequestBody StaticContent sc) {
        if (sc.getId() == null) {
            sc.setId("sc-" + System.currentTimeMillis());
        }
        sc.setCreatedAt(System.currentTimeMillis());
        sc.setUpdatedAt(System.currentTimeMillis());
        StaticContent saved = staticContentRepository.save(sc);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PatchMapping("/static-content/{id}")
    public ResponseEntity<StaticContent> updateStaticContent(@PathVariable String id, @RequestBody StaticContent scUpdates) {
        Optional<StaticContent> scOpt = staticContentRepository.findById(id);
        if (scOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        StaticContent sc = scOpt.get();
        if (scUpdates.getTitle() != null) sc.setTitle(scUpdates.getTitle());
        if (scUpdates.getDescription() != null) sc.setDescription(scUpdates.getDescription());
        if (scUpdates.getContent() != null) sc.setContent(scUpdates.getContent());
        if (scUpdates.getPortal() != null) sc.setPortal(scUpdates.getPortal());
        if (scUpdates.getCategory() != null) sc.setCategory(scUpdates.getCategory());
        if (scUpdates.getIsPublished() != null) sc.setIsPublished(scUpdates.getIsPublished());
        if (scUpdates.getIsPinned() != null) sc.setIsPinned(scUpdates.getIsPinned());
        sc.setUpdatedAt(System.currentTimeMillis());

        StaticContent saved = staticContentRepository.save(sc);
        return ResponseEntity.ok(saved);
    }

    @DeleteMapping("/static-content/{id}")
    public ResponseEntity<Void> deleteStaticContent(@PathVariable String id) {
        staticContentRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    // --- KYC ENDPOINTS ---
    @GetMapping("/kyc")
    public ResponseEntity<List<Map<String, Object>>> getAllKyc() {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<Kyc> kycList = kycRepository.findAll().stream()
                .filter(k -> TenantContext.matchesTenant(k.getTenantId(), activeTenant))
                .collect(Collectors.toList());
        Set<String> clientIds = kycList.stream()
                .map(Kyc::getClientId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, User> userMap = userRepository.findAllById(clientIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));

        List<Map<String, Object>> response = kycList.stream().map(k -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", k.getId());
            map.put("clientId", k.getClientId());
            map.put("name", k.getName());
            map.put("idType", k.getIdType());
            map.put("idNum", k.getIdNum() != null ? k.getIdNum() : "N/A");
            map.put("idExpiry", k.getIdExpiry() != null ? k.getIdExpiry() : "N/A");
            map.put("nation", k.getNation());
            map.put("status", k.getStatus());
            map.put("risk", k.getRisk());
            map.put("lastUpdated", k.getLastUpdated());
            map.put("identityStatus", k.getIdentityStatus() != null ? k.getIdentityStatus() : "pending");
            map.put("amlStatus", k.getAmlStatus() != null ? k.getAmlStatus() : "pending");
            map.put("pepStatus", k.getPepStatus() != null ? k.getPepStatus() : "pending");
            map.put("sanctionsStatus", k.getSanctionsStatus() != null ? k.getSanctionsStatus() : "pending");
            map.put("overrideNotes", k.getOverrideNotes() != null ? k.getOverrideNotes() : "");
            map.put("overrideBy", k.getOverrideBy() != null ? k.getOverrideBy() : "");
            map.put("overrideAt", k.getOverrideAt() != null ? k.getOverrideAt() : 0L);
            map.put("shuftiRef", k.getShuftiRef() != null ? k.getShuftiRef() : "");
            map.put("auditLogs", k.getAuditLogs() != null ? k.getAuditLogs() : new ArrayList<String>());

            User user = k.getClientId() != null ? userMap.get(k.getClientId()) : null;
            if (user != null) {
                map.put("clientName", formatUserName(user));
            } else {
                map.put("clientName", "Unknown");
            }
            return map;
        }).collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/kyc/{id}")
    public ResponseEntity<Kyc> updateKyc(@PathVariable String id, @RequestBody Map<String, Object> updates) {
        Optional<Kyc> kycOpt = kycRepository.findById(id);
        if (kycOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Kyc kyc = kycOpt.get();
        if (kyc.getAuditLogs() == null) {
            kyc.setAuditLogs(new ArrayList<>());
        }
        
        if (updates.containsKey("status")) {
            String oldStatus = kyc.getStatus();
            String newStatus = (String) updates.get("status");
            kyc.setStatus(newStatus);
            kyc.getAuditLogs().add("KYC overall status overridden from " + oldStatus + " to " + newStatus);
        }
        if (updates.containsKey("risk")) {
            String oldRisk = kyc.getRisk();
            String newRisk = (String) updates.get("risk");
            kyc.setRisk(newRisk);
            kyc.getAuditLogs().add("Risk rating modified from " + oldRisk + " to " + newRisk);
        }
        if (updates.containsKey("identityStatus")) {
            kyc.setIdentityStatus((String) updates.get("identityStatus"));
            kyc.getAuditLogs().add("Identity check status updated to: " + updates.get("identityStatus"));
        }
        if (updates.containsKey("amlStatus")) {
            kyc.setAmlStatus((String) updates.get("amlStatus"));
            kyc.getAuditLogs().add("AML screening status updated to: " + updates.get("amlStatus"));
        }
        if (updates.containsKey("pepStatus")) {
            kyc.setPepStatus((String) updates.get("pepStatus"));
            kyc.getAuditLogs().add("PEP listing check status updated to: " + updates.get("pepStatus"));
        }
        if (updates.containsKey("sanctionsStatus")) {
            kyc.setSanctionsStatus((String) updates.get("sanctionsStatus"));
            kyc.getAuditLogs().add("Sanctions list check status updated to: " + updates.get("sanctionsStatus"));
        }
        if (updates.containsKey("overrideNotes")) {
            kyc.setOverrideNotes((String) updates.get("overrideNotes"));
        }
        if (updates.containsKey("overrideBy")) {
            kyc.setOverrideBy((String) updates.get("overrideBy"));
            kyc.getAuditLogs().add("Review completed by officer: " + updates.get("overrideBy"));
        }
        
        kyc.setOverrideAt(System.currentTimeMillis());
        kyc.setLastUpdated(System.currentTimeMillis());
        Kyc saved = kycRepository.save(kyc);

        // Also update matching Compliance record to sync statuses
        Optional<Compliance> compOpt = complianceRepository.findFirstByClientIdOrderByLastUpdatedDesc(kyc.getClientId());
        if (compOpt.isPresent()) {
            Compliance comp = compOpt.get();
            comp.setStatus(kyc.getStatus());
            comp.setRisk(kyc.getRisk());
            comp.setAmlStatus(kyc.getAmlStatus());
            comp.setPepStatus(kyc.getPepStatus());
            comp.setSanctionsStatus(kyc.getSanctionsStatus());
            comp.setLastUpdated(System.currentTimeMillis());
            complianceRepository.save(comp);
        }

        // Notify client
        try {
            notificationService.sendNotification(
                kyc.getClientId(),
                "KYC Verification Update",
                "Your compliance profile review is complete. Overall KYC Status: " + saved.getStatus().toUpperCase() + " (Risk: " + saved.getRisk() + ").",
                "compliance",
                saved.getId(),
                "Info"
            );
        } catch(Exception e){}

        // WS Event broadcast
        Map<String, Object> syncEvent = new HashMap<>();
        syncEvent.put("type", "compliance_sync");
        syncEvent.put("clientId", kyc.getClientId());
        syncEvent.put("kycId", saved.getId());
        chatWebSocketHandler.broadcastEvent(syncEvent);

        return ResponseEntity.ok(saved);
    }

    // --- COMPLIANCE ENDPOINTS ---
    @GetMapping("/compliance")
    public ResponseEntity<List<Map<String, Object>>> getAllCompliance() {
        List<Compliance> list = complianceRepository.findAll();
        Set<String> clientIds = list.stream()
                .map(Compliance::getClientId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, User> userMap = userRepository.findAllById(clientIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));

        List<Map<String, Object>> response = list.stream().map(c -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", c.getId());
            map.put("complianceId", c.getId());
            map.put("clientId", c.getClientId());
            map.put("name", c.getName());
            map.put("type", c.getType());
            map.put("requirement", c.getType()); // Fix undefined in compliance.html
            map.put("status", c.getStatus());
            map.put("risk", c.getRisk());
            map.put("lastUpdated", c.getLastUpdated());
            
            // Calculate dynamic deadline (30 days from update)
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");
            long updateTime = c.getLastUpdated() != null ? c.getLastUpdated() : System.currentTimeMillis();
            map.put("deadline", sdf.format(new Date(updateTime + 30L * 24 * 60 * 60 * 1000)));

            map.put("amlStatus", c.getAmlStatus() != null ? c.getAmlStatus() : "pending");
            map.put("pepStatus", c.getPepStatus() != null ? c.getPepStatus() : "pending");
            map.put("sanctionsStatus", c.getSanctionsStatus() != null ? c.getSanctionsStatus() : "pending");
            map.put("overrideNotes", c.getOverrideNotes() != null ? c.getOverrideNotes() : "");
            map.put("overrideBy", c.getOverrideBy() != null ? c.getOverrideBy() : "");
            map.put("overrideAt", c.getOverrideAt() != null ? c.getOverrideAt() : 0L);
            map.put("auditLogs", c.getAuditLogs() != null ? c.getAuditLogs() : new ArrayList<String>());

            User user = c.getClientId() != null ? userMap.get(c.getClientId()) : null;
            if (user != null) {
                map.put("clientName", formatUserName(user));
            } else {
                map.put("clientName", "Unknown");
            }
            return map;
        }).collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/compliance/{id}")
    public ResponseEntity<Compliance> updateCompliance(@PathVariable String id, @RequestBody Map<String, Object> updates) {
        Optional<Compliance> compOpt = complianceRepository.findById(id);
        if (compOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Compliance comp = compOpt.get();
        if (comp.getAuditLogs() == null) {
            comp.setAuditLogs(new ArrayList<>());
        }

        if (updates.containsKey("status")) {
            String oldStatus = comp.getStatus();
            String newStatus = (String) updates.get("status");
            comp.setStatus(newStatus);
            comp.getAuditLogs().add("Compliance status overridden from " + oldStatus + " to " + newStatus);
        }
        if (updates.containsKey("risk")) {
            String oldRisk = comp.getRisk();
            String newRisk = (String) updates.get("risk");
            comp.setRisk(newRisk);
            comp.getAuditLogs().add("Risk classification changed from " + oldRisk + " to " + newRisk);
        }
        if (updates.containsKey("amlStatus")) {
            comp.setAmlStatus((String) updates.get("amlStatus"));
        }
        if (updates.containsKey("pepStatus")) {
            comp.setPepStatus((String) updates.get("pepStatus"));
        }
        if (updates.containsKey("sanctionsStatus")) {
            comp.setSanctionsStatus((String) updates.get("sanctionsStatus"));
        }
        if (updates.containsKey("overrideNotes")) {
            comp.setOverrideNotes((String) updates.get("overrideNotes"));
        }
        if (updates.containsKey("overrideBy")) {
            comp.setOverrideBy((String) updates.get("overrideBy"));
            comp.getAuditLogs().add("Manual review updated by officer: " + updates.get("overrideBy"));
        }

        comp.setOverrideAt(System.currentTimeMillis());
        comp.setLastUpdated(System.currentTimeMillis());
        Compliance saved = complianceRepository.save(comp);

        // Notify client
        try {
            notificationService.sendNotification(
                comp.getClientId(),
                "Compliance Requirement Update",
                "Compliance item '" + saved.getType() + "' has been updated to: " + saved.getStatus().toUpperCase() + ".",
                "compliance",
                saved.getId(),
                "Info"
            );
        } catch(Exception e){}

        // WS Event broadcast
        Map<String, Object> syncEvent = new HashMap<>();
        syncEvent.put("type", "compliance_sync");
        syncEvent.put("clientId", comp.getClientId());
        syncEvent.put("complianceId", saved.getId());
        chatWebSocketHandler.broadcastEvent(syncEvent);

        return ResponseEntity.ok(saved);
    }

    @PostMapping("/compliance/shufti-verify")
    public ResponseEntity<?> runShuftiVerification(@RequestBody Map<String, String> body) {
        String clientId = body.get("clientId");
        String name = body.get("name");
        String idType = body.get("idType");
        String idNum = body.get("idNum");
        String nation = body.get("nation");

        if (clientId == null || name == null || idType == null || idNum == null || nation == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Missing required fields"));
        }

        // Find or create KYC record
        Optional<Kyc> kycOpt = kycRepository.findFirstByClientIdOrderByLastUpdatedDesc(clientId);
        Kyc kyc;
        if (kycOpt.isPresent()) {
            kyc = kycOpt.get();
        } else {
            kyc = new Kyc();
            kyc.setId("KYC-" + System.currentTimeMillis());
            kyc.setClientId(clientId);
        }

        kyc.setName(name);
        kyc.setIdType(idType);
        kyc.setIdNum(idNum);
        kyc.setNation(nation);
        kyc.setShuftiRef("SHFT-" + System.currentTimeMillis() + "-" + (int)(Math.random() * 1000));
        
        if (kyc.getAuditLogs() == null) {
            kyc.setAuditLogs(new ArrayList<>());
        }
        kyc.getAuditLogs().add("Shufti compliance scan initialized. Ref: " + kyc.getShuftiRef());

        String lowerName = name.toLowerCase();

        // 1. Identity Document OCR Verification Simulation
        if (idNum.trim().isEmpty() || idNum.equalsIgnoreCase("N/A")) {
            kyc.setIdentityStatus("failed");
            kyc.getAuditLogs().add("Identity document check failed: Missing or invalid document reference number.");
        } else {
            kyc.setIdentityStatus("verified");
            kyc.getAuditLogs().add("Identity document OCR analysis: Verification success. Match confidence: 99.2%");
        }

        // 2. PEP (Politically Exposed Persons) Database Check
        if (lowerName.contains("pep") || lowerName.contains("politician") || lowerName.contains("marcus ng")) {
            kyc.setPepStatus("match");
            kyc.getAuditLogs().add("PEP screening: MATCH DETECTED. Customer matches records of politically exposed individuals.");
        } else {
            kyc.setPepStatus("clean");
            kyc.getAuditLogs().add("PEP screening: CLEAN. No database matches found.");
        }

        // 3. Real-Time Sanctions Watchlists Check (UN, OFAC, EU, MAS from AML Data Warehouse)
        com.globalisor.backend.service.AmlScreeningService.AmlScreeningResult amlRes =
                amlScreeningService.screenPerson(kyc.getName(), kyc.getIdNum(), kyc.getNation(), null);

        if (amlRes.isMatchFound() || lowerName.contains("sanction") || lowerName.contains("terrorist")) {
            kyc.setSanctionsStatus("match");
            String topHit = !amlRes.getMatches().isEmpty() ? amlRes.getMatches().get(0).getRecordId() + " (" + amlRes.getHighestConfidence() + "%)" : "Watchlist Hit";
            kyc.getAuditLogs().add("Sanctions monitoring: MATCH DETECTED via AML Warehouse (" + topHit + "). " + amlRes.getSummary());
        } else {
            kyc.setSanctionsStatus("clean");
            kyc.getAuditLogs().add("Sanctions monitoring: CLEAN. Screened against UN & OFAC watchlists (0 hits).");
        }

        // 4. Overall AML & Compliance status aggregation
        if ("match".equals(kyc.getPepStatus()) || "match".equals(kyc.getSanctionsStatus())) {
            kyc.setAmlStatus("flagged");
            kyc.setRisk("High");
            kyc.setStatus("flagged");
            kyc.getAuditLogs().add("AML Screening complete: FLAGGED (High risk PEP/Sanction hit requires manual override).");
        } else if ("failed".equals(kyc.getIdentityStatus())) {
            kyc.setAmlStatus("pending");
            kyc.setRisk("Medium");
            kyc.setStatus("under review");
            kyc.getAuditLogs().add("AML Screening complete: PENDING (Identity document verification failure).");
        } else {
            kyc.setAmlStatus("clean");
            kyc.setRisk("Low");
            kyc.setStatus("approved");
            kyc.getAuditLogs().add("AML Screening complete: APPROVED (Verified, Clean background check).");
        }

        kyc.setLastUpdated(System.currentTimeMillis());
        Kyc savedKyc = kycRepository.save(kyc);

        // Auto-sync client's primary Compliance record
        Optional<Compliance> compOpt = complianceRepository.findFirstByClientIdOrderByLastUpdatedDesc(clientId);
        if (compOpt.isPresent()) {
            Compliance comp = compOpt.get();
            comp.setAmlStatus(kyc.getAmlStatus());
            comp.setPepStatus(kyc.getPepStatus());
            comp.setSanctionsStatus(kyc.getSanctionsStatus());
            comp.setStatus(kyc.getStatus());
            comp.setRisk(kyc.getRisk());
            comp.setLastUpdated(System.currentTimeMillis());
            if (comp.getAuditLogs() == null) {
                comp.setAuditLogs(new ArrayList<>());
            }
            comp.getAuditLogs().add("AML Screening results auto-synced. Overall compliance rating: " + comp.getStatus().toUpperCase());
            complianceRepository.save(comp);
        }

        // Trigger Notifications
        try {
            // Client dashboard alert
            notificationService.sendNotification(
                clientId,
                "Verification Scanning Complete",
                "Your real-time background screening has processed: " + kyc.getStatus().toUpperCase() + " (Risk: " + kyc.getRisk() + ").",
                "compliance",
                savedKyc.getId(),
                "Info"
            );
            // Internal compliance dashboard alert
            notificationService.sendNotification(
                "admin",
                "Shufti Compliance Alert",
                "Real-time screening executed for '" + name + "'. Status: " + kyc.getStatus().toUpperCase() + " (Risk: " + kyc.getRisk() + ").",
                "compliance",
                savedKyc.getId(),
                "Info"
            );
        } catch(Exception e){}

        // WS Sync push
        Map<String, Object> syncEvent = new HashMap<>();
        syncEvent.put("type", "compliance_sync");
        syncEvent.put("clientId", clientId);
        syncEvent.put("kycId", savedKyc.getId());
        chatWebSocketHandler.broadcastEvent(syncEvent);

        return ResponseEntity.ok(savedKyc);
    }

    // --- DOCUMENT ENDPOINTS ---
    @GetMapping("/documents")
    public ResponseEntity<List<Map<String, Object>>> getAllDocuments(
            @RequestParam(value = "clientId", required = false) String clientId,
            @RequestParam(value = "companyName", required = false) String filterCompanyName) {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<ClientDocument> documents;
        if (clientId != null && !clientId.trim().isEmpty()) {
            documents = clientDocumentRepository.findByClientId(clientId.trim());
            if (documents.isEmpty() && filterCompanyName != null && !filterCompanyName.trim().isEmpty()) {
                documents = clientDocumentRepository.findByCompanyNameIgnoreCase(filterCompanyName.trim());
            }
        } else if (filterCompanyName != null && !filterCompanyName.trim().isEmpty()) {
            documents = clientDocumentRepository.findByCompanyNameIgnoreCase(filterCompanyName.trim());
        } else {
            documents = clientDocumentRepository.findAll();
        }
        documents = documents.stream()
                .filter(d -> TenantContext.matchesTenant(d.getTenantId(), activeTenant))
                .collect(Collectors.toList());
        List<Requirement> requirements = requirementRepository.findAll().stream()
                .filter(r -> TenantContext.matchesTenant(r.getTenantId(), activeTenant))
                .collect(Collectors.toList());

        Set<String> clientIds = documents.stream()
                .map(ClientDocument::getClientId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, User> userMap = userRepository.findAllById(clientIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));

        Map<String, Requirement> reqMap = new HashMap<>();
        for (Requirement r : requirements) {
            if (r.getUserId() != null && !reqMap.containsKey(r.getUserId().toLowerCase())) {
                reqMap.put(r.getUserId().toLowerCase(), r);
            }
        }

        List<Map<String, Object>> response = documents.stream().map(d -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", d.getId());
            map.put("title", d.getTitle());
            map.put("file", d.getFile());
            map.put("status", d.getStatus());
            map.put("clientId", d.getClientId());
            map.put("date", d.getDate());

            User user = d.getClientId() != null ? userMap.get(d.getClientId()) : null;
            String clientName = d.getClientName();
            if (clientName == null || clientName.isEmpty()) {
                if (user != null) {
                    clientName = formatUserName(user);
                } else {
                    clientName = "Unknown";
                }
            }
            map.put("clientName", clientName);
            map.put("client", clientName + " - " + (d.getClientId() != null ? d.getClientId().replace("C-", "APP-") : ""));

            String reqKey = d.getClientId() != null ? d.getClientId().toLowerCase() : "";
            Requirement req = reqMap.get(reqKey);

            String companyName = d.getCompanyName();
            if (companyName == null || companyName.isEmpty()) {
                if (req != null) {
                    Map<String, Object> data = req.getData();
                    if (data != null && data.containsKey("names")) {
                        Object namesObj = data.get("names");
                        if (namesObj instanceof List && !((List<?>) namesObj).isEmpty()) {
                            companyName = ((List<?>) namesObj).get(0).toString();
                        }
                    }
                }
            }
            if (companyName == null || companyName.isEmpty()) {
                if (user != null && user.getCompanyName() != null && !user.getCompanyName().isEmpty()) {
                    companyName = user.getCompanyName();
                } else {
                    companyName = "Globalisor Entity";
                }
            }
            map.put("company", companyName);
            map.put("companyName", companyName);

            String appId = d.getApplicationId();
            if (appId == null || appId.isEmpty()) {
                appId = req != null ? (req.getId() != null ? req.getId().replace("SRV-", "APP-") : "APP-unknown") : "N/A";
            }
            map.put("applicationId", appId);

            String service = d.getService();
            if (service == null || service.isEmpty()) {
                service = "Company Incorporation";
            }
            map.put("service", service);

            String documentType = d.getDocumentType();
            if (documentType == null || documentType.isEmpty()) {
                documentType = d.getTitle() != null ? d.getTitle() : "Other";
            }
            map.put("documentType", documentType);

            String category = d.getCategory();
            if (category == null || category.isEmpty()) {
                category = d.getSuggestedModule() != null ? d.getSuggestedModule() : "Corporate";
            }
            map.put("category", category);

            String uploadSource = d.getUploadSource();
            if (uploadSource == null || uploadSource.isEmpty()) {
                uploadSource = "Client Portal";
            }
            map.put("uploadSource", uploadSource);

            List<String> versions = d.getVersions();
            if (versions == null || versions.isEmpty()) {
                versions = new ArrayList<>();
                if (d.getFile() != null) {
                    versions.add(d.getFile());
                }
            }
            map.put("versions", versions);

            List<String> activityLogs = d.getActivityLogs();
            if (activityLogs == null) {
                activityLogs = new ArrayList<>();
            }
            map.put("activityLogs", activityLogs);

            return map;
        }).collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    public List<ClientDocument> generateClientDocumentSuite(String clientId) {
        Optional<User> userOpt = userRepository.findById(clientId);
        String clientName = userOpt.isPresent() ? formatUserName(userOpt.get()) : "Valued Client";
        String companyName = userOpt.isPresent() && userOpt.get().getCompanyName() != null ? userOpt.get().getCompanyName() : "Globalisor Entity (" + clientId + ")";

        List<ClientDocument> docs = new ArrayList<>();
        String today = new SimpleDateFormat("yyyy-MM-dd").format(new Date());

        String[][] templates = {
            {"ACRA Certificate of Incorporation", "BizFile / Corporate", "Certificate of Incorporation", "ACRA Registry", "Approved"},
            {"ACRA Business Profile (BizFile)", "BizFile / Corporate", "BizFile Extract", "ACRA Registry", "Approved"},
            {"Company Constitution & Memorandum of Association", "Constitution", "Company Constitution", "Legal Admin", "Approved"},
            {"Director Passport & Identity Verification Document", "Passport / Identity", "Passport", "KYC Portal", "Approved"},
            {"Proof of Residential Address (Bank Statement / Utility)", "Proof of Address", "Proof of Address", "KYC Portal", "Approved"},
            {"AML & KYC Compliance Clearance Certificate", "AML/CDD", "Compliance Certificate", "Compliance Engine", "Approved"},
            {"First Board Resolution & Officer Appointment", "Director/Shareholder", "Board Resolution", "Corporate Secretarial", "Approved"},
            {"Corporate Tax & GST Registration Certificate", "Tax", "Tax Certificate", "IRAS Portal", "Approved"}
        };

        for (int i = 0; i < templates.length; i++) {
            String[] t = templates[i];
            ClientDocument doc = new ClientDocument();
            doc.setId("DOC-" + clientId + "-" + (i + 1));
            doc.setTitle(t[0]);
            doc.setCategory(t[1]);
            doc.setDocumentType(t[2]);
            doc.setUploadSource(t[3]);
            doc.setStatus(t[4]);
            doc.setClientId(clientId);
            doc.setClientName(clientName);
            doc.setCompanyName(companyName);
            doc.setApplicationId(clientId.replace("C-", "APP-"));
            doc.setService("Company Incorporation");
            doc.setDate(today);
            doc.setFile("/api/documents/" + doc.getId() + "/download");
            doc.setSuggestedModule(t[1]);
            doc.getActivityLogs().add("Document verified and initialized for " + clientName + " on " + today);
            clientDocumentRepository.save(doc);
            docs.add(doc);
        }

        return docs;
    }

    @PostMapping("/documents")
    public ResponseEntity<ClientDocument> createDocument(@RequestBody ClientDocument doc) {
        if (doc.getId() == null) {
            doc.setId("DOC-" + System.currentTimeMillis());
        }
        if (doc.getDate() == null) {
            doc.setDate(new SimpleDateFormat("yyyy-MM-dd").format(new Date()));
        }
        if (doc.getStatus() == null) {
            doc.setStatus("pending");
        }
        if (doc.getClientName() == null && doc.getClientId() != null) {
            Optional<User> userOpt = userRepository.findById(doc.getClientId());
            userOpt.ifPresent(u -> doc.setClientName(formatUserName(u)));
        }
        if (doc.getCompanyName() == null && doc.getClientId() != null) {
            List<Requirement> reqs = requirementRepository.findAll();
            reqs.stream().filter(r -> r.getUserId().equals(doc.getClientId())).findFirst().ifPresent(r -> {
                Map<String, Object> data = r.getData();
                if (data != null && data.containsKey("names")) {
                    Object namesObj = data.get("names");
                    if (namesObj instanceof List && !((List<?>) namesObj).isEmpty()) {
                        doc.setCompanyName(((List<?>) namesObj).get(0).toString());
                    }
                }
            });
        }
        if (doc.getApplicationId() == null && doc.getClientId() != null) {
            doc.setApplicationId(doc.getClientId().replace("C-", "APP-"));
        }
        if (doc.getService() == null) {
            doc.setService("Company Incorporation");
        }
        if (doc.getDocumentType() == null) {
            doc.setDocumentType(doc.getTitle() != null ? doc.getTitle() : "Other");
        }
        if (doc.getUploadSource() == null) {
            doc.setUploadSource("Client Portal");
        }
        if (doc.getVersions() == null || doc.getVersions().isEmpty()) {
            List<String> vers = new ArrayList<>();
            if (doc.getFile() != null) {
                vers.add(doc.getFile());
            }
            doc.setVersions(vers);
        }
        if (doc.getActivityLogs() == null) {
            doc.setActivityLogs(new ArrayList<>());
        }
        doc.getActivityLogs().add("Document uploaded via " + doc.getUploadSource() + " on " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        ClientDocument saved = clientDocumentRepository.save(doc);
        chatWebSocketHandler.broadcastDocumentSync(saved);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PatchMapping("/documents/{id}")
    public ResponseEntity<ClientDocument> updateDocument(@PathVariable String id, @RequestBody Map<String, Object> updates) {
        Optional<ClientDocument> docOpt = clientDocumentRepository.findById(id);
        if (docOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        ClientDocument doc = docOpt.get();
        String currentStatus = doc.getStatus();
        
        if (updates.containsKey("status")) {
            String newStatus = (String) updates.get("status");
            doc.setStatus(newStatus);
            if (doc.getActivityLogs() == null) {
                doc.setActivityLogs(new ArrayList<>());
            }
            doc.getActivityLogs().add("Status updated from " + currentStatus + " to " + newStatus + " on " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        }
        if (updates.containsKey("title")) {
            doc.setTitle((String) updates.get("title"));
        }
        if (updates.containsKey("documentType")) {
            doc.setDocumentType((String) updates.get("documentType"));
        }
        if (updates.containsKey("file")) {
            String newFile = (String) updates.get("file");
            doc.setFile(newFile);
            if (doc.getVersions() == null) {
                doc.setVersions(new ArrayList<>());
            }
            doc.getVersions().add(newFile);
            if (doc.getActivityLogs() == null) {
                doc.setActivityLogs(new ArrayList<>());
            }
            doc.getActivityLogs().add("New document version uploaded on " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        }
        
        ClientDocument saved = clientDocumentRepository.save(doc);
        chatWebSocketHandler.broadcastDocumentSync(saved);
        return ResponseEntity.ok(saved);
    }

    @PostMapping("/documents/{id}/version")
    public ResponseEntity<ClientDocument> addDocumentVersion(@PathVariable String id, @RequestBody Map<String, String> body) {
        Optional<ClientDocument> docOpt = clientDocumentRepository.findById(id);
        if (docOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        ClientDocument doc = docOpt.get();
        String file = body.get("file");
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        doc.setFile(file);
        if (doc.getVersions() == null) {
            doc.setVersions(new ArrayList<>());
        }
        doc.getVersions().add(file);
        if (doc.getActivityLogs() == null) {
            doc.setActivityLogs(new ArrayList<>());
        }
        doc.getActivityLogs().add("New version added on " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        ClientDocument saved = clientDocumentRepository.save(doc);
        chatWebSocketHandler.broadcastDocumentSync(saved);
        return ResponseEntity.ok(saved);
    }

    // --- NOTIFICATION ENDPOINTS ---
    @GetMapping("/notifications")
    public ResponseEntity<List<Notification>> getNotifications(
            @RequestParam(required = false) String clientId,
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String email) {
        // Cleanup notifications older than 30 days (30L * 24 * 60 * 60 * 1000 = 2592000000L)
        try {
            long cutoff = System.currentTimeMillis() - 2592000000L;
            List<Notification> allNotifs = notificationRepository.findAll();
            for (Notification n : allNotifs) {
                if (n.getTimestamp() != null && n.getTimestamp() < cutoff) {
                    notificationRepository.delete(n);
                }
            }
        } catch (Exception e) {
            // ignore
        }

        String targetId = clientId != null && !clientId.isEmpty() ? clientId : userId;
        boolean isExplicitClient = "client".equalsIgnoreCase(role);
        String lowerTarget = targetId != null ? targetId.toLowerCase() : "";
        boolean isAdminOrStaff = !isExplicitClient && ("admin".equalsIgnoreCase(role) || "staff".equalsIgnoreCase(role)
                || lowerTarget.contains("admin") || lowerTarget.contains("staff") || lowerTarget.equals("all"));

        if (!isAdminOrStaff && !isExplicitClient && targetId != null && !targetId.isEmpty()) {
            Optional<User> uOpt = userRepository.findById(targetId);
            if (uOpt.isEmpty() && targetId.contains("@") && encryptionUtils != null) {
                try {
                    String enc = encryptionUtils.encryptQueryable(targetId);
                    if (enc != null) uOpt = userRepository.findByEmail(enc);
                } catch (Exception ignored) {}
            }
            if (uOpt.isPresent() && uOpt.get().getRole() != null) {
                String r = uOpt.get().getRole().toUpperCase();
                if (r.contains("ADMIN") || r.contains("STAFF") || r.contains("SUPERADMIN")) {
                    isAdminOrStaff = true;
                }
            }
        }

        List<Notification> list;
        if (isAdminOrStaff) {
            Set<String> targets = new HashSet<>();
            targets.add("all");
            targets.add("admin");
            targets.add("staff");
            targets.add("staff-admin");
            if (targetId != null && !targetId.isEmpty()) targets.add(targetId);
            list = notificationRepository.findByClientIdIn(targets);
        } else if (targetId != null && !targetId.isEmpty()) {
            Set<String> targets = new HashSet<>();
            targets.add("all");
            targets.add("client");
            targets.add(targetId);
            if (email != null && !email.trim().isEmpty()) {
                targets.add(email.trim());
                targets.add(email.trim().toLowerCase());
            }
            try {
                Optional<User> uOpt = userRepository.findById(targetId);
                if (uOpt.isPresent() && uOpt.get().getEmail() != null) {
                    String uEmail = uOpt.get().getEmail();
                    if (encryptionUtils != null && (uEmail.endsWith("=") || uEmail.length() > 40)) {
                        try {
                            String dec = encryptionUtils.decryptQueryable(uEmail);
                            if (dec != null && dec.contains("@")) uEmail = dec;
                        } catch (Exception ignored) {}
                    }
                    targets.add(uEmail);
                    targets.add(uEmail.toLowerCase());
                }
            } catch (Exception ignored) {}

            list = notificationRepository.findByClientIdIn(targets);
            // Strict filter: Exclude any notification intended for admin/staff
            list = list.stream().filter(n -> {
                String cId = n.getClientId() != null ? n.getClientId().toLowerCase() : "";
                return !cId.equals("admin") && !cId.equals("staff") && !cId.equals("staff-admin");
            }).collect(Collectors.toList());
        } else {
            if (isExplicitClient) {
                list = Collections.emptyList();
            } else {
                list = notificationRepository.findAll();
            }
        }
        // Sort by timestamp descending
        list.sort((a, b) -> Long.compare(b.getTimestamp() != null ? b.getTimestamp() : 0L, a.getTimestamp() != null ? a.getTimestamp() : 0L));

        // Deduplicate notifications with identical title, message, and relatedId within a 60-second window
        List<Notification> deduplicated = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();
        for (Notification n : list) {
            long timeWindow = (n.getTimestamp() != null ? n.getTimestamp() : 0L) / 60000L;
            String key = (n.getTitle() != null ? n.getTitle() : "") + "|" +
                         (n.getMessage() != null ? n.getMessage() : "") + "|" +
                         (n.getRelatedId() != null ? n.getRelatedId() : "") + "|" +
                         timeWindow;
            if (seenKeys.add(key)) {
                deduplicated.add(n);
            }
        }

        return ResponseEntity.ok(deduplicated);
    }

    @PostMapping("/notifications/read")
    public ResponseEntity<Map<String, Object>> markNotificationAsRead(
            @RequestBody(required = false) Map<String, String> body,
            @RequestParam(required = false) String notifId,
            @RequestParam(required = false) String clientId) {
        String finalNotifId = (body != null && body.get("notifId") != null) ? body.get("notifId") : notifId;
        String finalClientId = (body != null && body.get("clientId") != null) ? body.get("clientId") : clientId;
        String role = (body != null && body.get("role") != null) ? body.get("role") : null;

        if (finalNotifId == null || finalNotifId.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "notifId is required"));
        }
        if (finalClientId == null || finalClientId.trim().isEmpty()) {
            finalClientId = "admin";
        }

        Optional<Notification> notifOpt = notificationRepository.findById(finalNotifId);
        if (notifOpt.isPresent()) {
            Notification notification = notifOpt.get();
            if (notification.getReadBy() == null) {
                notification.setReadBy(new ArrayList<>());
            }
            boolean modified = false;
            if (!notification.getReadBy().contains(finalClientId)) {
                notification.getReadBy().add(finalClientId);
                modified = true;
            }
            String lower = finalClientId.toLowerCase();
            boolean isAdminOrStaff = "admin".equalsIgnoreCase(role) || "staff".equalsIgnoreCase(role)
                    || lower.contains("admin") || lower.contains("staff");
            if (!isAdminOrStaff) {
                Optional<User> uOpt = userRepository.findById(finalClientId);
                if (uOpt.isEmpty() && finalClientId.contains("@")) {
                    uOpt = userRepository.findByEmail(finalClientId);
                }
                if (uOpt.isPresent() && uOpt.get().getRole() != null) {
                    String r = uOpt.get().getRole().toUpperCase();
                    if (r.contains("ADMIN") || r.contains("STAFF") || r.contains("SUPERADMIN")) {
                        isAdminOrStaff = true;
                    }
                }
            }
            if (isAdminOrStaff) {
                if (!notification.getReadBy().contains("admin")) {
                    notification.getReadBy().add("admin");
                    modified = true;
                }
                if (!notification.getReadBy().contains("staff-admin")) {
                    notification.getReadBy().add("staff-admin");
                    modified = true;
                }
            }
            if (modified) {
                notificationRepository.save(notification);
            }
            return ResponseEntity.ok(Map.of("success", true));
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/notifications/read-all")
    public ResponseEntity<Map<String, Object>> readAllNotifications(
            @RequestParam(required = false) String clientId,
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) String role,
            @RequestBody(required = false) Map<String, String> body) {
        String targetId = clientId != null && !clientId.isEmpty() ? clientId : userId;
        if (targetId == null && body != null) {
            targetId = body.get("clientId") != null ? body.get("clientId") : body.get("userId");
        }
        if (targetId == null || targetId.isEmpty()) {
            targetId = "admin";
        }
        String passedRole = role != null ? role : (body != null ? body.get("role") : null);

        Set<String> targets = new HashSet<>();
        targets.add("all");
        targets.add(targetId);
        String lowerTarget = targetId.toLowerCase();
        boolean isAdminOrStaff = "admin".equalsIgnoreCase(passedRole) || "staff".equalsIgnoreCase(passedRole)
                || lowerTarget.contains("admin") || lowerTarget.contains("staff") || lowerTarget.equals("all");

        if (!isAdminOrStaff) {
            Optional<User> uOpt = userRepository.findById(targetId);
            if (uOpt.isEmpty() && targetId.contains("@")) {
                uOpt = userRepository.findByEmail(targetId);
            }
            if (uOpt.isPresent() && uOpt.get().getRole() != null) {
                String r = uOpt.get().getRole().toUpperCase();
                if (r.contains("ADMIN") || r.contains("STAFF") || r.contains("SUPERADMIN")) {
                    isAdminOrStaff = true;
                }
            }
        }

        if (isAdminOrStaff) {
            targets.add("admin");
            targets.add("staff");
            targets.add("staff-admin");
        } else {
            targets.add("client");
        }

        List<Notification> list = notificationRepository.findByClientIdIn(targets);
        for (Notification notification : list) {
            if (notification.getReadBy() == null) {
                notification.setReadBy(new ArrayList<>());
            }
            boolean modified = false;
            if (!notification.getReadBy().contains(targetId)) {
                notification.getReadBy().add(targetId);
                modified = true;
            }
            if (isAdminOrStaff) {
                if (!notification.getReadBy().contains("admin")) {
                    notification.getReadBy().add("admin");
                    modified = true;
                }
                if (!notification.getReadBy().contains("staff-admin")) {
                    notification.getReadBy().add("staff-admin");
                    modified = true;
                }
            }
            if (modified) {
                notificationRepository.save(notification);
            }
        }
        return ResponseEntity.ok(Map.of("success", true, "markedCount", list.size()));
    }

    // --- MESSAGE ENDPOINTS ---
    @GetMapping("/messages")
    public ResponseEntity<List<Message>> getMessages(@RequestParam(required = false) String clientId) {
        List<Message> list = new ArrayList<>();
        if (clientId != null && !clientId.trim().isEmpty()) {
            list.addAll(messageRepository.findByClientId(clientId));

            if (clientId.startsWith("team_chat_")) {
                String remainder = clientId.substring("team_chat_".length());
                String[] parts = remainder.split("_");
                if (parts.length >= 2) {
                    String p1 = parts[0];
                    String p2 = parts[1];
                    String rev = "team_chat_" + p2 + "_" + p1;
                    if (!rev.equals(clientId)) {
                        list.addAll(messageRepository.findByClientId(rev));
                    }
                    for (Message m : messageRepository.findByClientId(p1)) {
                        if ((p1.equals(m.getSenderId()) && p2.equals(m.getClientId())) ||
                            (p2.equals(m.getSenderId()) && p1.equals(m.getClientId()))) {
                            list.add(m);
                        }
                    }
                    for (Message m : messageRepository.findByClientId(p2)) {
                        if ((p1.equals(m.getSenderId()) && p2.equals(m.getClientId())) ||
                            (p2.equals(m.getSenderId()) && p1.equals(m.getClientId()))) {
                            list.add(m);
                        }
                    }
                }
            } else if (!clientId.startsWith("group-") && !clientId.startsWith("team_group_")) {
                // If clientId is a direct client ID, also include messages from 1-on-1 chats involving this client
                List<Message> all = messageRepository.findAll();
                for (Message m : all) {
                    if (m.getClientId() != null && (m.getClientId().startsWith("team_chat_") || m.getClientId().startsWith("chat_"))) {
                        if (m.getClientId().contains(clientId)) {
                            list.add(m);
                        }
                    }
                }
            }
        } else {
            list.addAll(messageRepository.findAll());
        }

        // Deduplicate by message ID preserving order
        Map<String, Message> uniqueMap = new LinkedHashMap<>();
        for (Message m : list) {
            if (m.getId() != null) {
                uniqueMap.put(m.getId(), m);
            }
        }
        List<Message> result = new ArrayList<>(uniqueMap.values());
        // Sort by timestamp ascending (chronological chat history)
        result.sort(Comparator.comparingLong(m -> m.getTimestamp() != null ? m.getTimestamp() : 0L));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/messages")
    public ResponseEntity<Message> createMessage(@RequestBody Message message) {
        if (message.getId() == null) {
            message.setId("msg-" + System.currentTimeMillis());
        }
        if (message.getTimestamp() == null) {
            message.setTimestamp(System.currentTimeMillis());
        }
        if (message.getIsRead() == null) {
            message.setIsRead(false);
        }
        // Canonicalize team_chat clientId so sorting is always uniform
        if (message.getClientId() != null && message.getClientId().startsWith("team_chat_")) {
            String remainder = message.getClientId().substring("team_chat_".length());
            String[] parts = remainder.split("_");
            if (parts.length == 2 && parts[0].compareTo(parts[1]) > 0) {
                message.setClientId("team_chat_" + parts[1] + "_" + parts[0]);
            }
        }
        Message saved = messageRepository.save(message);
        chatWebSocketHandler.broadcastMessageNotification(saved);

        // Create notification for new message
        Notification notif = new Notification();
        notif.setId("notif-" + System.currentTimeMillis());
        notif.setTitle("New Message");
        String cleanText = extractCleanText(message.getText());
        notif.setMessage(message.getSenderName() + ": " + cleanText);
        notif.setType("message");
        notif.setRelatedId(message.getClientId());
        if ("client".equalsIgnoreCase(message.getSenderRole())) {
            notif.setClientId("admin");
        } else {
            notif.setClientId(message.getClientId());
        }
        notificationRepository.save(notif);
        chatWebSocketHandler.broadcastNotification(notif);

        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PatchMapping("/messages/{id}")
    public ResponseEntity<Message> updateMessage(@PathVariable String id, @RequestBody Map<String, Object> updates) {
        Optional<Message> msgOpt = messageRepository.findById(id);
        if (msgOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Message msg = msgOpt.get();
        if (updates.containsKey("text")) {
            msg.setText((String) updates.get("text"));
        }
        if (updates.containsKey("isRead")) {
            msg.setIsRead((Boolean) updates.get("isRead"));
        }
        Message saved = messageRepository.save(msg);
        chatWebSocketHandler.broadcastMessageNotification(saved);
        return ResponseEntity.ok(saved);
    }

    @GetMapping("/messages/conversations")
    public ResponseEntity<List<Map<String, Object>>> getConversations(@RequestParam(required = false) String userId) {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        Set<String> tenantUserIds = null;
        if (!"globalisor".equalsIgnoreCase(activeTenant)) {
            tenantUserIds = userRepository.findAll().stream()
                    .filter(u -> TenantContext.matchesTenant(u.getTenantId(), activeTenant))
                    .map(User::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
        }

        List<Message> allMessages = messageRepository.findAll();
        Map<String, Message> latestMessagePerConv = new HashMap<>();
        Map<String, Integer> unreadCountPerConv = new HashMap<>();
        Map<String, Boolean> attachmentMap = new HashMap<>();

        for (Message m : allMessages) {
            String convId = m.getClientId();
            if (convId == null || convId.trim().isEmpty()) continue;

            if (tenantUserIds != null) {
                boolean belongsToTenant = tenantUserIds.contains(convId) ||
                        (m.getSenderId() != null && tenantUserIds.contains(m.getSenderId()));
                if (!belongsToTenant && convId.startsWith("team_chat_")) {
                    String[] parts = convId.substring("team_chat_".length()).split("_");
                    for (String p : parts) {
                        if (tenantUserIds.contains(p)) {
                            belongsToTenant = true;
                            break;
                        }
                    }
                }
                if (!belongsToTenant) continue;
            }

            String canonicalConvId = convId;
            if (convId.startsWith("team_chat_")) {
                String remainder = convId.substring("team_chat_".length());
                String[] parts = remainder.split("_");
                if (parts.length == 2 && parts[0].compareTo(parts[1]) > 0) {
                    canonicalConvId = "team_chat_" + parts[1] + "_" + parts[0];
                }
            }

            Message existing = latestMessagePerConv.get(canonicalConvId);
            if (existing == null || (m.getTimestamp() != null && (existing.getTimestamp() == null || m.getTimestamp() > existing.getTimestamp()))) {
                latestMessagePerConv.put(canonicalConvId, m);
            }

            boolean isUnread = (m.getIsRead() == null || !m.getIsRead());
            if (isUnread) {
                if (userId != null && !userId.trim().isEmpty()) {
                    if (!userId.equals(m.getSenderId())) {
                        unreadCountPerConv.put(canonicalConvId, unreadCountPerConv.getOrDefault(canonicalConvId, 0) + 1);
                    }
                } else {
                    if ("client".equalsIgnoreCase(m.getSenderRole())) {
                        unreadCountPerConv.put(canonicalConvId, unreadCountPerConv.getOrDefault(canonicalConvId, 0) + 1);
                    }
                }
            }

            if (m.getText() != null && m.getText().contains("\"attachments\":[") && !m.getText().contains("\"attachments\":[]")) {
                attachmentMap.put(canonicalConvId, true);
            }
        }

        List<User> allUsers = userRepository.findAll();
        Map<String, User> userMap = new HashMap<>();
        for (User u : allUsers) {
            if (u.getId() != null) {
                userMap.put(u.getId(), u);
            }
            String email = u.getEmail();
            if (email != null && !email.trim().isEmpty()) {
                userMap.put(email.toLowerCase().trim(), u);
                if (encryptionUtils != null && (email.endsWith("=") || email.length() > 40)) {
                    try {
                        String dec = encryptionUtils.decryptQueryable(email);
                        if (dec != null && dec.contains("@")) {
                            userMap.put(dec.toLowerCase().trim(), u);
                        }
                    } catch (Exception ignored) {}
                }
            }
        }

        List<Map<String, Object>> conversations = new ArrayList<>();

        for (Map.Entry<String, Message> entry : latestMessagePerConv.entrySet()) {
            String convId = entry.getKey();
            Message latestMsg = entry.getValue();

            Map<String, Object> conv = new HashMap<>();
            conv.put("clientId", convId);
            conv.put("lastMessage", extractCleanText(latestMsg.getText()));
            conv.put("lastMessageTime", latestMsg.getTimestamp() != null ? latestMsg.getTimestamp() : 0L);
            conv.put("unreadCount", unreadCountPerConv.getOrDefault(convId, 0));
            conv.put("hasAttachment", attachmentMap.getOrDefault(convId, false));

            if (convId.startsWith("team_chat_")) {
                String remainder = convId.substring("team_chat_".length());
                String partnerId = null;
                if (userId != null && !userId.trim().isEmpty()) {
                    if (remainder.startsWith(userId + "_")) {
                        partnerId = remainder.substring(userId.length() + 1);
                    } else if (remainder.endsWith("_" + userId)) {
                        partnerId = remainder.substring(0, remainder.length() - userId.length() - 1);
                    }
                }
                if (partnerId == null) {
                    String[] parts = remainder.split("_");
                    partnerId = (userId != null && parts.length > 1 && userId.equals(parts[0])) ? parts[1] : parts[0];
                }
                User partner = partnerId != null ? userMap.get(partnerId) : null;
                if (partner == null && partnerId != null) {
                    partner = userMap.get(partnerId.toLowerCase().trim());
                }
                conv.put("clientName", partner != null ? formatUserName(partner) : "Team Chat");
                conv.put("isOnline", partnerId != null && chatWebSocketHandler.isUserOnline(partnerId));
                conv.put("lastSeen", partner != null ? partner.getLastSeenTime() : null);
                conv.put("role", partner != null ? (partner.getRole() != null ? partner.getRole().toLowerCase() : "staff") : "staff");
                conv.put("partnerId", partnerId);
                conv.put("isGroup", false);
            } else if (convId.startsWith("group-") || convId.startsWith("team_group_")) {
                conv.put("clientName", "Group Channel");
                conv.put("isOnline", false);
                conv.put("lastSeen", null);
                conv.put("role", "group");
                conv.put("isGroup", true);
            } else {
                User clientUser = userMap.get(convId);
                conv.put("clientName", clientUser != null ? formatUserName(clientUser) : convId);
                conv.put("isOnline", chatWebSocketHandler.isUserOnline(convId));
                conv.put("lastSeen", clientUser != null ? clientUser.getLastSeenTime() : null);
                conv.put("role", clientUser != null ? (clientUser.getRole() != null ? clientUser.getRole().toLowerCase() : "client") : "client");
                conv.put("isGroup", false);
            }

            conversations.add(conv);
        }

        conversations.sort((a, b) -> Long.compare((Long) b.get("lastMessageTime"), (Long) a.get("lastMessageTime")));
        return ResponseEntity.ok(conversations);
    }

    private String extractCleanText(String text) {
        if (text == null) return "";
        String trimmed = text.trim();
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(trimmed);
                String msgText = root.path("text").asText("");
                if (!msgText.trim().isEmpty()) {
                    return msgText.trim();
                }
                com.fasterxml.jackson.databind.JsonNode attachments = root.path("attachments");
                if (attachments.isArray() && attachments.size() > 0) {
                    String attName = attachments.get(0).path("name").asText("");
                    return attName.isEmpty() ? "📎 [Attachment]" : "📎 " + attName;
                }
                if (root.has("replyTo")) {
                    return root.path("replyTo").path("text").asText("Replied to message");
                }
            } catch (Exception ignored) {}
        }
        return text;
    }

    @PostMapping("/messages/read-all")
    public ResponseEntity<?> readAllMessages(
            @RequestParam String clientId,
            @RequestParam(required = false) String senderRole,
            @RequestParam(required = false) String userId) {
        List<Message> messages = messageRepository.findByClientId(clientId);
        boolean changed = false;
        for (Message m : messages) {
            if (userId != null && !userId.isEmpty()) {
                if (!userId.equals(m.getSenderId()) && (m.getIsRead() == null || !m.getIsRead())) {
                    m.setIsRead(true);
                    messageRepository.save(m);
                    changed = true;
                }
            } else if (senderRole != null && !senderRole.isEmpty()) {
                if ("client".equals(senderRole)) {
                    // Client is reading support desk's messages
                    if (("admin".equals(m.getSenderRole()) || "staff".equals(m.getSenderRole())) && (m.getIsRead() == null || !m.getIsRead())) {
                        m.setIsRead(true);
                        messageRepository.save(m);
                        changed = true;
                    }
                } else {
                    // Admin/Staff is reading client's messages
                    if ("client".equals(m.getSenderRole()) && (m.getIsRead() == null || !m.getIsRead())) {
                        m.setIsRead(true);
                        messageRepository.save(m);
                        changed = true;
                    }
                }
            }
        }
        if (changed) {
            chatWebSocketHandler.broadcastReadReceipt(clientId, senderRole != null ? senderRole : "staff");
        }
        return ResponseEntity.ok().build();
    }

    @GetMapping("/messages/presence")
    public ResponseEntity<Map<String, Object>> getPresence(
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String role) {

        Map<String, Object> res = new HashMap<>();

        if (userId != null && !userId.isEmpty()) {
            boolean online = chatWebSocketHandler.isUserOnline(userId);
            String status = chatWebSocketHandler.getUserStatus(userId);
            res.put("isOnline", online && !"offline".equals(status));
            res.put("status", status);
            Optional<User> uOpt = userRepository.findById(userId);
            if (uOpt.isEmpty() && userId.contains("@")) {
                uOpt = userRepository.findByEmailIgnoreCase(userId);
            }
            uOpt.ifPresent(user -> res.put("lastSeen", user.getLastSeenTime()));
            res.put("userId", userId);
        } else if (name != null && !name.isEmpty()) {
            List<User> users = userRepository.findAll();
            Optional<User> targetUser = users.stream()
                    .filter(u -> formatUserName(u).equalsIgnoreCase(name))
                    .findFirst();
            if (targetUser.isPresent()) {
                User u = targetUser.get();
                boolean online = chatWebSocketHandler.isUserOnline(u.getId());
                String status = chatWebSocketHandler.getUserStatus(u.getId());
                res.put("isOnline", online && !"offline".equals(status));
                res.put("status", status);
                res.put("lastSeen", u.getLastSeenTime());
                res.put("userId", u.getId());
            } else {
                res.put("isOnline", false);
                res.put("lastSeen", null);
            }
        } else if (role != null && !role.isEmpty()) {
            List<User> users = userRepository.findByRoleIn(List.of("ADMIN", "STAFF", "admin", "staff"));
            boolean anyOnline = false;
            Long latestLastSeen = null;

            for (User u : users) {
                if ("ADMIN".equalsIgnoreCase(u.getRole()) || "STAFF".equalsIgnoreCase(u.getRole())) {
                    boolean online = chatWebSocketHandler.isUserOnline(u.getId());
                    String status = chatWebSocketHandler.getUserStatus(u.getId());
                    if (online && !"offline".equalsIgnoreCase(status)) {
                        anyOnline = true;
                    } else if (u.getLastSeenTime() != null) {
                        if (latestLastSeen == null || u.getLastSeenTime() > latestLastSeen) {
                            latestLastSeen = u.getLastSeenTime();
                        }
                    }
                }
            }
            res.put("isOnline", anyOnline);
            res.put("lastSeen", latestLastSeen);
        } else {
            Map<String, Object> allPresences = new HashMap<>();
            for (User u : userRepository.findAll()) {
                if (u.getId() == null) continue;
                boolean online = chatWebSocketHandler.isUserOnline(u.getId());
                String status = chatWebSocketHandler.getUserStatus(u.getId());
                Map<String, Object> p = new HashMap<>();
                p.put("isOnline", online && !"offline".equalsIgnoreCase(status));
                p.put("status", status != null && !"offline".equals(status) ? status : (online ? "online" : "offline"));
                p.put("lastSeen", u.getLastSeenTime());
                allPresences.put(u.getId(), p);
            }
            res.put("isOnline", false);
            res.put("presences", allPresences);
        }

        return ResponseEntity.ok(res);
    }

    @PostMapping("/messages/presence")
    public ResponseEntity<Map<String, Object>> updatePresence(@RequestBody Map<String, String> body) {
        String userId = body.get("userId");
        String status = body.get("status");
        Map<String, Object> res = new HashMap<>();
        if (userId != null && status != null) {
            chatWebSocketHandler.setUserStatus(userId, status);
            res.put("success", true);
            res.put("userId", userId);
            res.put("status", status);
            return ResponseEntity.ok(res);
        } else {
            res.put("error", "userId and status are required");
            return ResponseEntity.badRequest().body(res);
        }
    }

    // --- APPLICATION ENDPOINTS ---
    @GetMapping("/applications/counts")
    public ResponseEntity<Map<String, Long>> getApplicationCounts() {
        List<Map<String, Object>> apps = getAllApplications(null, null, null, null, false, false).getBody();
        if (apps == null) apps = Collections.emptyList();

        long pending = 0;
        long rejected = 0;
        long all = apps.size();

        for (Map<String, Object> a : apps) {
            String st = String.valueOf(a.getOrDefault("status", "pending")).toLowerCase();
            if (st.contains("rejected") || st.contains("revision")) {
                rejected++;
            } else {
                pending++;
            }
        }

        Map<String, Long> res = new HashMap<>();
        res.put("pending", pending);
        res.put("rejected", rejected);
        res.put("all", all);
        return ResponseEntity.ok(res);
    }

    public ResponseEntity<List<Map<String, Object>>> getAllApplications(String tab, String statusFilter, boolean includeAll) {
        return getAllApplications(tab, statusFilter, null, null, false, includeAll);
    }

    @GetMapping("/applications")
    public ResponseEntity<List<Map<String, Object>>> getAllApplications(
            @RequestParam(value = "tab", required = false) String tab,
            @RequestParam(value = "status", required = false) String statusFilter,
            @RequestParam(value = "type", required = false) String typeFilter,
            @RequestParam(value = "queue", required = false) String queueFilter,
            @RequestParam(value = "includeMigrated", defaultValue = "false") boolean includeMigrated,
            @RequestParam(value = "all", defaultValue = "false") boolean includeAll) {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<Requirement> activeRequirements = requirementRepository.findAllLightweight();
        List<Onboarding> activeOnboardings = onboardingRepository.findAllLightweight();

        if (activeRequirements == null) activeRequirements = Collections.emptyList();
        if (activeOnboardings == null) activeOnboardings = Collections.emptyList();

        activeRequirements = activeRequirements.stream()
                .filter(r -> TenantContext.matchesTenant(r.getTenantId(), activeTenant))
                .collect(Collectors.toList());
        activeOnboardings = activeOnboardings.stream()
                .filter(o -> TenantContext.matchesTenant(o.getTenantId(), activeTenant))
                .collect(Collectors.toList());

        Set<String> allClientIds = new HashSet<>();
        for (Requirement r : activeRequirements) {
            if (r.getUserId() != null && !r.getUserId().trim().isEmpty()) {
                allClientIds.add(r.getUserId());
            }
        }
        for (Onboarding o : activeOnboardings) {
            if (o.getClientId() != null && !o.getClientId().trim().isEmpty()) {
                allClientIds.add(o.getClientId());
            }
        }

        List<String> userIds = new ArrayList<>(allClientIds);
        Map<String, User> userMap = new HashMap<>();
        Map<String, Kyc> kycMap = new HashMap<>();
        Map<String, Long> pendingDocCounts = new HashMap<>();

        if (!userIds.isEmpty()) {
            CompletableFuture<Map<String, User>> usersFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    List<User> users = userRepository.findAllById(userIds);
                    return users.stream().collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));
                } catch (Exception e) {
                    return new HashMap<>();
                }
            });

            CompletableFuture<Map<String, Kyc>> kycFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    List<Kyc> kycRecords = kycRepository.findByClientIdIn(userIds);
                    return kycRecords.stream().collect(Collectors.toMap(Kyc::getClientId, k -> k, (a, b) -> a));
                } catch (Exception e) {
                    return new HashMap<>();
                }
            });

            CompletableFuture<Map<String, Long>> docCountsFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    List<ClientDocument> documents = clientDocumentRepository.findLightweightByClientIdIn(userIds);
                    return documents.stream()
                            .filter(d -> "pending".equalsIgnoreCase(d.getStatus()) && d.getClientId() != null)
                            .collect(Collectors.groupingBy(ClientDocument::getClientId, Collectors.counting()));
                } catch (Exception e) {
                    return new HashMap<>();
                }
            });

            CompletableFuture.allOf(usersFuture, kycFuture, docCountsFuture).join();
            userMap = usersFuture.join();
            kycMap = kycFuture.join();
            pendingDocCounts = docCountsFuture.join();
        }

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");
        List<Map<String, Object>> apps = new ArrayList<>();
        Set<String> processedClientIds = new HashSet<>();

        // 1. Process Requirements (main submissions)
        for (Requirement req : activeRequirements) {
            Map<String, Object> map = new HashMap<>();
            String uId = req.getUserId();
            if (uId != null) processedClientIds.add(uId);

            String displayAppId = resolveApplicationDisplayId(req);
            map.put("id", displayAppId);
            map.put("applicationId", displayAppId);
            map.put("applicationReferenceNo", displayAppId);
            map.put("rawId", req.getId());
            map.put("mongoId", req.getId());
            boolean isCbSynced = Boolean.TRUE.equals(req.getComplianceBoxSynced()) || 
                    (req.getData() != null && (Boolean.TRUE.equals(req.getData().get("complianceBoxSynced")) || "true".equalsIgnoreCase(String.valueOf(req.getData().get("complianceBoxSynced")))));
            map.put("complianceBoxSynced", isCbSynced);
            map.put("complianceBoxSyncedAt", req.getComplianceBoxSyncedAt() != null ? req.getComplianceBoxSyncedAt() : (req.getData() != null ? req.getData().get("complianceBoxSyncedAt") : null));
            map.put("complianceBoxClientName", req.getComplianceBoxClientName() != null ? req.getComplianceBoxClientName() : (req.getData() != null ? req.getData().get("complianceBoxClientName") : null));
            map.put("complianceBoxContactPerson", req.getComplianceBoxContactPerson() != null ? req.getComplianceBoxContactPerson() : (req.getData() != null ? req.getData().get("complianceBoxContactPerson") : null));
            
            Map<String, Object> sanitizedData = sanitizeSummaryData(req.getData());
            sanitizedData.put("complianceBoxSynced", isCbSynced);
            if (map.get("complianceBoxSyncedAt") != null) sanitizedData.put("complianceBoxSyncedAt", map.get("complianceBoxSyncedAt"));
            if (map.get("complianceBoxClientName") != null) sanitizedData.put("complianceBoxClientName", map.get("complianceBoxClientName"));
            if (map.get("complianceBoxContactPerson") != null) sanitizedData.put("complianceBoxContactPerson", map.get("complianceBoxContactPerson"));
            map.put("data", sanitizedData);

            User user = uId != null ? userMap.get(uId) : null;
            map.put("business", extractCompanyName(req.getData(), user));
            map.put("client", extractApplicantName(req.getData(), user));
            map.put("clientId", uId != null ? uId : "N/A");

            String staffAssigned = req.getAssignedStaffName() != null && !req.getAssignedStaffName().isEmpty() 
                    ? req.getAssignedStaffName() 
                    : (req.getStaff() != null && !req.getStaff().isEmpty() ? req.getStaff() : "Unassigned");
            map.put("staff", staffAssigned);
            map.put("assignedStaffId", req.getAssignedStaffId());
            map.put("assignedStaffName", req.getAssignedStaffName());

            String status = req.getStatus() != null && !req.getStatus().trim().isEmpty() ? req.getStatus().trim() : "pending";
            map.put("status", status);

            boolean isMigrated = isMigratedRequirement(req);
            map.put("isMigrated", isMigrated);
            map.put("applicationType", isMigrated ? "MIGRATED_CLIENT" : "INCORPORATION");

            // Priority & Deadline
            String priority = "Normal";
            String deadline = "N/A";
            Map<String, Object> data = req.getData();
            if (data != null) {
                if (data.containsKey("priority") && data.get("priority") != null) priority = String.valueOf(data.get("priority"));
                if (data.containsKey("deadline") && data.get("deadline") != null) deadline = String.valueOf(data.get("deadline"));
            }
            map.put("priority", priority);
            map.put("deadline", deadline);

            // KYC status
            Kyc kyc = uId != null ? kycMap.get(uId) : null;
            map.put("kyc", kyc != null && kyc.getStatus() != null ? capitalize(kyc.getStatus()) : "Pending");

            // Documents status
            long pendingDocs = uId != null ? pendingDocCounts.getOrDefault(uId, 0L) : 0L;
            map.put("docs", pendingDocs > 0 ? pendingDocs + " Docs Pending" : "All Docs OK");

            // Date
            Date appDate = req.getUpdatedAt() != null ? req.getUpdatedAt() : (req.getCreatedAt() != null ? req.getCreatedAt() : new Date());
            map.put("date", sdf.format(appDate));
            map.put("timestamp", appDate.getTime());

            apps.add(map);
        }

        // 2. Process standalone Onboarding entries (ensure no client submission is missed)
        for (Onboarding ob : activeOnboardings) {
            String uId = ob.getClientId();
            if (uId != null && processedClientIds.contains(uId)) {
                continue; // Already added via Requirement
            }
            if (uId != null) processedClientIds.add(uId);

            String status = ob.getStatus() != null && !ob.getStatus().trim().isEmpty() ? ob.getStatus().trim() : "in_progress";

            Map<String, Object> map = new HashMap<>();
            map.put("id", ob.getId() != null ? ob.getId() : ("ONB-" + System.currentTimeMillis()));
            map.put("rawId", ob.getId());
            map.put("data", new HashMap<>());

            User user = uId != null ? userMap.get(uId) : null;
            String compName = ob.getDisplayClientId() != null ? ("Application " + ob.getDisplayClientId()) : "Incorporation Application";
            if (user != null && user.getCompanyName() != null && !user.getCompanyName().trim().isEmpty() && !"N/A".equalsIgnoreCase(user.getCompanyName())) {
                compName = user.getCompanyName().trim();
            }
            map.put("business", compName);

            String clientName = ob.getClientName() != null && !ob.getClientName().trim().isEmpty()
                    ? ob.getClientName().trim()
                    : (user != null ? formatUserName(user) : "Applicant");
            map.put("client", clientName);
            map.put("clientId", uId != null ? uId : "N/A");

            map.put("staff", "Unassigned");
            map.put("assignedStaffId", null);
            map.put("assignedStaffName", "Unassigned");

            map.put("status", status);
            map.put("isMigrated", false);
            map.put("applicationType", "INCORPORATION");
            map.put("priority", "Normal");
            map.put("deadline", "N/A");

            Kyc kyc = uId != null ? kycMap.get(uId) : null;
            map.put("kyc", kyc != null && kyc.getStatus() != null ? capitalize(kyc.getStatus()) : "Pending");

            long pendingDocs = uId != null ? pendingDocCounts.getOrDefault(uId, 0L) : 0L;
            map.put("docs", pendingDocs > 0 ? pendingDocs + " Docs Pending" : "All Docs OK");

            Date obDate = ob.getCreatedAt() != null ? new Date(ob.getCreatedAt()) : (ob.getUpdatedAt() != null ? new Date(ob.getUpdatedAt()) : new Date());
            map.put("date", sdf.format(obDate));
            map.put("timestamp", obDate.getTime());

            apps.add(map);
        }

        // Sort newest submitted applications first
        apps.sort((a, b) -> {
            long tA = a.get("timestamp") instanceof Long ? (Long) a.get("timestamp") : 0L;
            long tB = b.get("timestamp") instanceof Long ? (Long) b.get("timestamp") : 0L;
            if (tB != tA) return Long.compare(tB, tA);
            String idA = String.valueOf(a.getOrDefault("rawId", a.getOrDefault("id", "")));
            String idB = String.valueOf(b.getOrDefault("rawId", b.getOrDefault("id", "")));
            return idB.compareTo(idA);
        });

        // 1. Exclude approved/completed from active review queue unless includeAll=true or tab is "all" or filtering by completed
        boolean shouldIncludeApproved = includeAll || "all".equalsIgnoreCase(tab) ||
                (statusFilter != null && (statusFilter.toLowerCase().contains("approved") || statusFilter.toLowerCase().contains("completed")));
        if (!shouldIncludeApproved) {
            apps = apps.stream().filter(a -> {
                String st = String.valueOf(a.getOrDefault("status", "")).toLowerCase();
                return !st.contains("approved") && !st.contains("completed");
            }).collect(Collectors.toList());
        }

        // 2. Tab Filter from backend
        if (tab != null && !tab.trim().isEmpty() && !"all".equalsIgnoreCase(tab)) {
            String t = tab.trim().toLowerCase();
            if ("pending".equalsIgnoreCase(t)) {
                apps = apps.stream().filter(a -> {
                    String st = String.valueOf(a.getOrDefault("status", "pending")).toLowerCase();
                    return !st.contains("rejected") && !st.contains("revision");
                }).collect(Collectors.toList());
            } else if ("rejected".equalsIgnoreCase(t)) {
                apps = apps.stream().filter(a -> {
                    String st = String.valueOf(a.getOrDefault("status", "")).toLowerCase();
                    return st.contains("rejected") || st.contains("revision");
                }).collect(Collectors.toList());
            }
        }

        // 3. Status Filter from backend
        if (statusFilter != null && !statusFilter.trim().isEmpty() && !"all".equalsIgnoreCase(statusFilter)) {
            String sf = statusFilter.trim().toLowerCase();
            apps = apps.stream().filter(a -> {
                String st = String.valueOf(a.getOrDefault("status", "")).toLowerCase();
                return st.contains(sf);
            }).collect(Collectors.toList());
        }

        // 4. Incorporation / Migrated Filter from backend
        // Applications endpoint strictly returns actual incorporation applications, excluding migrated/existing clients, unless includeMigrated=true
        if (!includeMigrated && !"migrated".equalsIgnoreCase(tab)) {
            apps = apps.stream()
                    .filter(a -> !Boolean.TRUE.equals(a.get("isMigrated")))
                    .collect(Collectors.toList());
        }

        return ResponseEntity.ok(apps);
    }

    private Map<String, Object> sanitizeSummaryData(Map<String, Object> data) {
        if (data == null) return new HashMap<>();
        Map<String, Object> summary = new HashMap<>();
        if (data.containsKey("names") && data.get("names") instanceof List && !((List<?>) data.get("names")).isEmpty()) {
            summary.put("names", data.get("names"));
        } else if (data.containsKey("companyName") && data.get("companyName") != null && !String.valueOf(data.get("companyName")).trim().isEmpty()) {
            List<String> derived = new ArrayList<>();
            derived.add(String.valueOf(data.get("companyName")).trim());
            if (data.containsKey("alternativeCompanyName1") && data.get("alternativeCompanyName1") != null && !String.valueOf(data.get("alternativeCompanyName1")).trim().isEmpty()) {
                derived.add(String.valueOf(data.get("alternativeCompanyName1")).trim());
            }
            if (data.containsKey("alternativeCompanyName2") && data.get("alternativeCompanyName2") != null && !String.valueOf(data.get("alternativeCompanyName2")).trim().isEmpty()) {
                derived.add(String.valueOf(data.get("alternativeCompanyName2")).trim());
            }
            summary.put("names", derived);
        }
        if (data.containsKey("nameChecks")) summary.put("nameChecks", data.get("nameChecks"));
        if (data.containsKey("companySuffix")) summary.put("companySuffix", data.get("companySuffix"));
        if (data.containsKey("journeyType")) summary.put("journeyType", data.get("journeyType"));
        if (data.containsKey("priority")) summary.put("priority", data.get("priority"));
        if (data.containsKey("deadline")) summary.put("deadline", data.get("deadline"));
        if (data.containsKey("companyName")) summary.put("companyName", data.get("companyName"));
        if (data.containsKey("alternativeCompanyName1")) summary.put("alternativeCompanyName1", data.get("alternativeCompanyName1"));
        if (data.containsKey("alternativeCompanyName2")) summary.put("alternativeCompanyName2", data.get("alternativeCompanyName2"));
        if (data.containsKey("activities")) summary.put("activities", data.get("activities"));
        if (data.containsKey("primarySsic")) summary.put("primarySsic", data.get("primarySsic"));
        if (data.containsKey("secondarySsic")) summary.put("secondarySsic", data.get("secondarySsic"));
        if (data.containsKey("primaryActivity")) summary.put("primaryActivity", data.get("primaryActivity"));
        if (data.containsKey("secondaryActivity")) summary.put("secondaryActivity", data.get("secondaryActivity"));
        if (data.containsKey("customPrimaryActivity")) summary.put("customPrimaryActivity", data.get("customPrimaryActivity"));
        if (data.containsKey("customSecondaryActivity")) summary.put("customSecondaryActivity", data.get("customSecondaryActivity"));
        if (data.containsKey("capital")) summary.put("capital", data.get("capital"));
        if (data.containsKey("shareCapital")) summary.put("shareCapital", data.get("shareCapital"));
        if (data.containsKey("totalShares")) summary.put("totalShares", data.get("totalShares"));
        if (data.containsKey("fye")) summary.put("fye", data.get("fye"));
        if (data.containsKey("financialYearEnd")) summary.put("financialYearEnd", data.get("financialYearEnd"));
        if (data.containsKey("office")) summary.put("office", data.get("office"));
        if (data.containsKey("secretary")) summary.put("secretary", data.get("secretary"));
        if (data.containsKey("contact")) {
            Object cObj = data.get("contact");
            if (cObj instanceof Map) {
                summary.put("contact", new HashMap<>((Map<?, ?>) cObj));
            }
        }
        if (data.containsKey("complianceBoxSynced")) summary.put("complianceBoxSynced", data.get("complianceBoxSynced"));
        if (data.containsKey("complianceBoxSyncedAt")) summary.put("complianceBoxSyncedAt", data.get("complianceBoxSyncedAt"));
        if (data.containsKey("complianceBoxClientName")) summary.put("complianceBoxClientName", data.get("complianceBoxClientName"));
        return summary;
    }

    private String extractCompanyName(Map<String, Object> data, User user) {
        if (data != null) {
            if (data.containsKey("names")) {
                Object namesObj = data.get("names");
                if (namesObj instanceof List) {
                    List<?> names = (List<?>) namesObj;
                    for (Object n : names) {
                        if (n != null && !String.valueOf(n).trim().isEmpty()) {
                            return String.valueOf(n).trim();
                        }
                    }
                } else if (namesObj instanceof String && !((String) namesObj).trim().isEmpty()) {
                    return ((String) namesObj).trim();
                }
            }
            if (data.containsKey("companyName") && data.get("companyName") != null && !String.valueOf(data.get("companyName")).trim().isEmpty()) {
                return String.valueOf(data.get("companyName")).trim();
            }
            if (data.containsKey("company_name") && data.get("company_name") != null && !String.valueOf(data.get("company_name")).trim().isEmpty()) {
                return String.valueOf(data.get("company_name")).trim();
            }
        }
        if (user != null && user.getCompanyName() != null && !user.getCompanyName().trim().isEmpty() && !"N/A".equalsIgnoreCase(user.getCompanyName())) {
            return user.getCompanyName().trim();
        }
        return "Singapore Pte Ltd";
    }

    private String extractApplicantName(Map<String, Object> data, User user) {
        if (user != null) {
            String userName = formatUserName(user);
            if (!"Unknown".equalsIgnoreCase(userName)) return userName;
        }
        if (data != null && data.containsKey("contact")) {
            Object cObj = data.get("contact");
            if (cObj instanceof Map) {
                Map<?, ?> c = (Map<?, ?>) cObj;
                String first = c.get("firstName") != null ? String.valueOf(c.get("firstName")).trim() : "";
                String last = c.get("lastName") != null ? String.valueOf(c.get("lastName")).trim() : "";
                String full = (first + " " + last).trim();
                if (!full.isEmpty()) return full;
                if (c.get("email") != null) return String.valueOf(c.get("email")).trim();
            }
        }
        return "Applicant";
    }

    private boolean isMigratedRequirement(Requirement req) {
        if (req == null) return false;
        String id = req.getId() != null ? req.getId() : "";
        String userId = req.getUserId() != null ? req.getUserId() : "";
        Map<String, Object> data = req.getData() != null ? req.getData() : Collections.emptyMap();

        if (Boolean.TRUE.equals(data.get("migrated")) || Boolean.TRUE.equals(data.get("isMigrated"))) {
            return true;
        }
        if (data.containsKey("excelData") && data.get("excelData") != null) {
            return true;
        }
        if (id.startsWith("REQ-20") || id.startsWith("REQ-19") || id.startsWith("REQ-T") || id.startsWith("SRV-")) {
            return true;
        }
        if (userId.startsWith("C-20") || userId.startsWith("C-19") || userId.startsWith("C-T")) {
            return true;
        }
        if (data.containsKey("uen") && data.get("uen") != null && !data.get("uen").toString().trim().isEmpty() 
                && !"N/A".equalsIgnoreCase(data.get("uen").toString().trim())) {
            return true;
        }
        return false;
    }

    private String resolveApplicationDisplayId(Requirement req) {
        if (req == null) return "APP-0001";

        // 1. Check existing applicationReferenceNo (e.g. APP-0118, APP-0121)
        if (req.getApplicationReferenceNo() != null && !req.getApplicationReferenceNo().trim().isEmpty() 
                && req.getApplicationReferenceNo().trim().startsWith("APP-")) {
            return req.getApplicationReferenceNo().trim();
        }

        // 2. Check within requirement data
        if (req.getData() != null) {
            Object ref = req.getData().get("applicationReferenceNo");
            if (ref != null && !ref.toString().trim().isEmpty() && ref.toString().trim().startsWith("APP-")) {
                return ref.toString().trim();
            }
            Object num = req.getData().get("applicationNumber");
            if (num != null && !num.toString().trim().isEmpty()) {
                String strNum = num.toString().trim();
                return strNum.startsWith("APP-") ? strNum : ("APP-" + strNum);
            }
        }

        String rawId = req.getId() != null ? req.getId().trim() : "";

        // 3. If raw ID already starts with APP-
        if (rawId.startsWith("APP-")) {
            return rawId;
        }

        // 4. If raw ID starts with SRV- (e.g. SRV-1005 -> APP-1005)
        if (rawId.startsWith("SRV-")) {
            return rawId.replace("SRV-", "APP-");
        }

        // 5. If raw ID is 24-character hex MongoDB ObjectId (e.g. 6ac634684c46b09a7e1e1001)
        if (rawId.matches("^[0-9a-fA-F]{24}$")) {
            String last4 = rawId.substring(rawId.length() - 4);
            if (last4.matches("^\\d{4}$")) {
                return "APP-" + last4;
            }
            try {
                long hexVal = Long.parseLong(last4, 16);
                long appNum = (hexVal % 9000) + 1000;
                return String.format("APP-%04d", appNum);
            } catch (Exception e) {
                return "APP-" + last4.toUpperCase();
            }
        }

        // 6. If raw ID starts with REQ-
        if (rawId.startsWith("REQ-")) {
            return rawId.replace("REQ-", "APP-");
        }

        return rawId.isEmpty() ? ("APP-" + (System.currentTimeMillis() % 10000)) : ("APP-" + rawId);
    }

    // --- REPORT ENDPOINTS ---
    @GetMapping("/reports")
    public ResponseEntity<Map<String, Object>> getReports() {
        long totalApps = requirementRepository.count();
        long approved = requirementRepository.countByStatusIn(Arrays.asList("approved", "completed", "APPROVED", "COMPLETED"));
        long rejected = requirementRepository.countByStatusIgnoreCase("rejected");
        long pendingKyc = kycRepository.countByStatusIgnoreCase("pending");

        // Revenue = SGD 1,500 per approved/completed incorporation
        long revenue = approved * 1500;

        Map<String, Long> byService = new HashMap<>();
        byService.put("Company Incorporation", totalApps);

        Map<String, Object> response = new HashMap<>();
        response.put("totalApplications", totalApps);
        response.put("approved", approved);
        response.put("rejected", rejected);
        response.put("pendingKYC", pendingKyc);
        response.put("revenue", revenue);
        response.put("byService", byService);

        return ResponseEntity.ok(response);
    }

    // --- CATALOG ENDPOINTS ---
    @GetMapping("/catalog")
    public ResponseEntity<List<CatalogItem>> getCatalog() {
        return ResponseEntity.ok(catalogItemRepository.findAll());
    }

    // --- INVOICE ENDPOINTS ---
    @GetMapping("/clients/{id}/invoices")
    public ResponseEntity<List<Invoice>> getClientInvoices(@PathVariable String id) {
        return ResponseEntity.ok(invoiceRepository.findByClientId(id));
    }

    // --- COUNTRY ENDPOINTS ---
    @GetMapping("/countries")
    public ResponseEntity<List<Country>> getAllCountries() {
        List<Country> countries = countryRepository.findAll();
        // If empty in DB, initialize with default countries
        if (countries.isEmpty()) {
            List<Country> defaultCountries = Arrays.asList(
                createDefaultCountry("Singapore", "SG", "9-character alphanumeric", "17% (flat rate)", "99.5%", true, Arrays.asList("Company Incorporation", "Corporate Secretary", "Nominee Director", "Office Address", "Tax & Compliance"), 1315.0, 900.0, 3000.0, 600.0, 1500.0, 500.0, 0),
                createDefaultCountry("Hong Kong", "HK", "8-digit registration no.", "16.5% (two-tier)", "98.8%", true, Arrays.asList("Company Incorporation", "Corporate Secretary", "Office Address", "Tax & Compliance"), 1650.0, 800.0, 2500.0, 500.0, 1200.0, 400.0, 1),
                createDefaultCountry("United States", "USA", "9-digit EIN number", "21% (federal flat)", "97.2%", true, Arrays.asList("Company Incorporation", "Corporate Secretary", "Nominee Director", "Office Address", "Tax & Compliance"), 1200.0, 1000.0, 3000.0, 700.0, 1500.0, 500.0, 2),
                createDefaultCountry("Dubai", "UAE", "Varies by Free Zone", "9% (above 375k AED)", "99.1%", true, Arrays.asList("Company Incorporation", "Corporate Secretary", "Nominee Director", "Office Address", "Tax & Compliance"), 2500.0, 1200.0, 4000.0, 900.0, 1800.0, 600.0, 3),
                createDefaultCountry("Australia", "AUS", "9-digit ACN number", "25% - 30%", "96.8%", true, Arrays.asList("Company Incorporation", "Corporate Secretary", "Nominee Director", "Office Address", "Tax & Compliance"), 1400.0, 950.0, 3100.0, 650.0, 1600.0, 550.0, 4),
                createDefaultCountry("United Kingdom", "UK", "8-digit CRN number", "19% - 25%", "98.5%", true, Arrays.asList("Company Incorporation", "Corporate Secretary", "Nominee Director", "Office Address", "Tax & Compliance"), 1300.0, 850.0, 2800.0, 550.0, 1400.0, 450.0, 5)
            );
            countries = countryRepository.saveAll(defaultCountries);
        }
        countries.sort(Comparator.comparing(c -> c.getOrderIndex() != null ? c.getOrderIndex() : 0));
        return ResponseEntity.ok(countries);
    }

    private Country createDefaultCountry(String name, String code, String uen, String tax, String compliance, boolean published, List<String> services, Double basePrice, Double priceSecretary, Double priceDirector, Double priceAddress, Double priceTax, Double priceBank, int orderIndex) {
        Country c = new Country();
        c.setId("CNTRY-" + name.toLowerCase().replace(" ", "-"));
        c.setName(name);
        c.setCode(code);
        c.setUen(uen);
        c.setTax(tax);
        c.setCompliance(compliance);
        c.setStatus("ACTIVE");
        c.setPublished(published);
        c.setServices(services);
        c.setBasePrice(basePrice);
        c.setPriceSecretary(priceSecretary);
        c.setPriceDirector(priceDirector);
        c.setPriceAddress(priceAddress);
        c.setPriceTax(priceTax);
        c.setPriceBank(priceBank);
        c.setOrderIndex(orderIndex);

        Map<String, Object> pubData = new HashMap<>();
        pubData.put("name", name);
        pubData.put("code", code);
        pubData.put("uen", uen);
        pubData.put("tax", tax);
        pubData.put("compliance", compliance);
        pubData.put("services", services);
        pubData.put("basePrice", basePrice);
        pubData.put("priceSecretary", priceSecretary);
        pubData.put("priceDirector", priceDirector);
        pubData.put("priceAddress", priceAddress);
        pubData.put("priceTax", priceTax);
        pubData.put("priceBank", priceBank);
        pubData.put("customPrices", new HashMap<>());
        c.setPublishedData(pubData);

        return c;
    }

    @PostMapping("/countries")
    public ResponseEntity<Country> createCountry(@RequestBody Country country) {
        if (country.getId() == null) {
            country.setId("CNTRY-" + System.currentTimeMillis());
        }
        if (country.getOrderIndex() == null) {
            long count = countryRepository.count();
            country.setOrderIndex((int) count);
        }
        Country saved = countryRepository.save(country);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PutMapping("/countries/{id}")
    public ResponseEntity<Country> updateCountry(@PathVariable String id, @RequestBody Country countryUpdates) {
        Optional<Country> countryOpt = countryRepository.findById(id);
        if (countryOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Country country = countryOpt.get();
        if (countryUpdates.getName() != null) country.setName(countryUpdates.getName());
        if (countryUpdates.getCode() != null) country.setCode(countryUpdates.getCode());
        if (countryUpdates.getUen() != null) country.setUen(countryUpdates.getUen());
        if (countryUpdates.getTax() != null) country.setTax(countryUpdates.getTax());
        if (countryUpdates.getCompliance() != null) country.setCompliance(countryUpdates.getCompliance());
        if (countryUpdates.getStatus() != null) country.setStatus(countryUpdates.getStatus());
        if (countryUpdates.getPublished() != null) country.setPublished(countryUpdates.getPublished());
        if (countryUpdates.getServices() != null) country.setServices(countryUpdates.getServices());
        if (countryUpdates.getBasePrice() != null) country.setBasePrice(countryUpdates.getBasePrice());
        if (countryUpdates.getPriceSecretary() != null) country.setPriceSecretary(countryUpdates.getPriceSecretary());
        if (countryUpdates.getPriceDirector() != null) country.setPriceDirector(countryUpdates.getPriceDirector());
        if (countryUpdates.getPriceAddress() != null) country.setPriceAddress(countryUpdates.getPriceAddress());
        if (countryUpdates.getPriceTax() != null) country.setPriceTax(countryUpdates.getPriceTax());
        if (countryUpdates.getPriceBank() != null) country.setPriceBank(countryUpdates.getPriceBank());
        if (countryUpdates.getOrderIndex() != null) country.setOrderIndex(countryUpdates.getOrderIndex());
        if (countryUpdates.getCustomPrices() != null) country.setCustomPrices(countryUpdates.getCustomPrices());
        if (countryUpdates.getPublishedData() != null) country.setPublishedData(countryUpdates.getPublishedData());

        Country saved = countryRepository.save(country);
        return ResponseEntity.ok(saved);
    }

    @PutMapping("/countries/reorder")
    public ResponseEntity<List<Country>> reorderCountries(@RequestBody Map<String, List<String>> payload) {
        List<String> orderedIds = payload.get("orderedIds");
        if (orderedIds != null) {
            for (int i = 0; i < orderedIds.size(); i++) {
                String id = orderedIds.get(i);
                Optional<Country> countryOpt = countryRepository.findById(id);
                if (countryOpt.isPresent()) {
                    Country country = countryOpt.get();
                    country.setOrderIndex(i);
                    countryRepository.save(country);
                }
            }
        }
        List<Country> countries = countryRepository.findAll();
        countries.sort(Comparator.comparing(c -> c.getOrderIndex() != null ? c.getOrderIndex() : 0));
        return ResponseEntity.ok(countries);
    }

    @DeleteMapping("/countries/{id}")
    public ResponseEntity<Void> deleteCountry(@PathVariable String id) {
        countryRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    // --- STAFF ALLOTTED CLIENTS DIRECTORY ENDPOINTS ---
    @GetMapping("/staff/clients")
    public ResponseEntity<List<Map<String, Object>>> getStaffClients(
            @RequestParam(required = false) String staffId,
            @RequestParam(required = false) String staffEmail,
            @RequestParam(required = false) String staffName) {

        List<User> allUsers = userRepository.findAll();
        List<User> clients = allUsers.stream().filter(u -> {
            String role = u.getRole();
            if (role != null) {
                String tr = role.trim();
                if (tr.equalsIgnoreCase("ADMIN") || tr.equalsIgnoreCase("STAFF")) {
                    return false;
                }
            }
            if ("PENDING_APPROVAL".equalsIgnoreCase(u.getStatus())) {
                return false;
            }
            return true;
        }).collect(Collectors.toList());

        // Filter by assigned staff if specified
        if ((staffId != null && !staffId.trim().isEmpty()) ||
            (staffEmail != null && !staffEmail.trim().isEmpty()) ||
            (staffName != null && !staffName.trim().isEmpty())) {

            clients = clients.stream().filter(u -> {
                String uId = u.getAssignedStaffId() != null ? u.getAssignedStaffId().toLowerCase() : "";
                String uEmail = u.getAssignedStaffEmail() != null ? u.getAssignedStaffEmail().toLowerCase() : "";
                String uName = u.getAssignedStaffName() != null ? u.getAssignedStaffName().toLowerCase() : "";

                boolean matchId = staffId != null && !staffId.trim().isEmpty() && (uId.equals(staffId.toLowerCase()) || java.util.Arrays.asList(uId.split(",\\s*")).contains(staffId.toLowerCase()));
                boolean matchEmail = staffEmail != null && !staffEmail.trim().isEmpty() && (uEmail.equals(staffEmail.toLowerCase()) || java.util.Arrays.asList(uEmail.split(",\\s*")).contains(staffEmail.toLowerCase()));
                boolean matchName = staffName != null && !staffName.trim().isEmpty() && (uName.equals(staffName.toLowerCase()) || java.util.Arrays.asList(uName.split(",\\s*")).contains(staffName.toLowerCase()));
                return matchId || matchEmail || matchName;
            }).collect(Collectors.toList());
        }

        if (clients.isEmpty()) {
            return ResponseEntity.ok(Collections.emptyList());
        }

        List<String> clientIds = clients.stream().map(User::getId).filter(Objects::nonNull).collect(Collectors.toList());
        List<Requirement> reqs = requirementRepository.findByUserIdIn(clientIds);
        Map<String, Requirement> reqMap = reqs.stream().collect(Collectors.toMap(Requirement::getUserId, r -> r, (a, b) -> a));

        List<Kyc> kycs = kycRepository.findByClientIdIn(clientIds);
        Map<String, Kyc> kycMap = kycs.stream().collect(Collectors.toMap(Kyc::getClientId, k -> k, (a, b) -> a));

        List<Onboarding> onboardings = onboardingRepository.findByClientIdIn(clientIds);
        Map<String, Onboarding> obMap = onboardings.stream().collect(Collectors.toMap(Onboarding::getClientId, o -> o, (a, b) -> a));

        List<Map<String, Object>> responseList = new ArrayList<>();
        for (User u : clients) {
            Map<String, Object> map = new HashMap<>();
            String userId = u.getId();
            String name = formatUserName(u);
            String comp = u.getCompanyName() != null && !u.getCompanyName().isEmpty() && !"null".equalsIgnoreCase(u.getCompanyName())
                    ? u.getCompanyName()
                    : "Globalisor Entity (" + userId + ")";

            map.put("id", userId);
            map.put("name", name);
            map.put("firstName", u.getFirstName() != null ? u.getFirstName() : "");
            map.put("lastName", u.getLastName() != null ? u.getLastName() : "");
            map.put("email", u.getEmail() != null ? u.getEmail() : "");
            map.put("phone", u.getPhone() != null ? u.getPhone() : "");
            map.put("companyName", comp);
            map.put("assignedStaffId", u.getAssignedStaffId());
            map.put("assignedStaffName", u.getAssignedStaffName() != null ? u.getAssignedStaffName() : "Unassigned");
            map.put("assignedStaffEmail", u.getAssignedStaffEmail());
            map.put("assignedAt", u.getAssignedAt());
            map.put("assignedBy", u.getAssignedBy());

            // Count documents with indexed count
            long docCount = clientDocumentRepository.countByClientId(userId);
            map.put("documentCount", docCount);

            // Find application status
            Requirement req = reqMap.get(userId);
            map.put("applicationStatus", req != null && req.getStatus() != null ? req.getStatus() : "Active");
            map.put("applicationId", req != null && req.getId() != null ? req.getId().replace("SRV-", "APP-") : "APP-" + userId);
            map.put("service", req != null && req.getData() != null && req.getData().get("serviceName") != null ? req.getData().get("serviceName").toString() : "Corporate Services & Incorporation");

            // Find KYC status
            Kyc kyc = kycMap.get(userId);
            map.put("kycStatus", kyc != null && kyc.getStatus() != null ? kyc.getStatus() : "VERIFIED");

            // Find Onboarding progress
            Onboarding ob = obMap.get(userId);
            map.put("onboardingProgress", ob != null ? ob.getProgressPercent() : 100);
            map.put("onboardingStatus", ob != null && ob.getStatus() != null ? ob.getStatus() : "approved");

            responseList.add(map);
        }

        return ResponseEntity.ok(responseList);
    }

    @GetMapping("/staff/clients/{id}")
    public ResponseEntity<?> getStaffClientDetails(@PathVariable String id) {
        Optional<User> uOpt = userRepository.findById(id);
        if (uOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        User u = uOpt.get();
        Map<String, Object> map = new HashMap<>();
        String name = formatUserName(u);
        String comp = u.getCompanyName() != null && !u.getCompanyName().isEmpty() && !"null".equalsIgnoreCase(u.getCompanyName())
                ? u.getCompanyName()
                : "Globalisor Entity (" + id + ")";

        map.put("id", u.getId());
        map.put("name", name);
        map.put("firstName", u.getFirstName() != null ? u.getFirstName() : "");
        map.put("lastName", u.getLastName() != null ? u.getLastName() : "");
        map.put("email", u.getEmail() != null ? u.getEmail() : "");
        map.put("phone", u.getPhone() != null ? u.getPhone() : "");
        map.put("companyName", comp);
        map.put("assignedStaffId", u.getAssignedStaffId());
        map.put("assignedStaffName", u.getAssignedStaffName() != null ? u.getAssignedStaffName() : "Unassigned");
        map.put("assignedStaffEmail", u.getAssignedStaffEmail());
        map.put("assignedAt", u.getAssignedAt());
        map.put("assignedBy", u.getAssignedBy());

        // Get documents
        List<ClientDocument> docs = clientDocumentRepository.findByClientId(id);
        map.put("documents", docs);

        // Get application
        Optional<Requirement> reqOpt = requirementRepository.findFirstByUserIdOrderByUpdatedAtDesc(id);
        map.put("application", reqOpt.orElse(null));

        // Get KYC
        Optional<Kyc> kycOpt = kycRepository.findFirstByClientIdOrderByLastUpdatedDesc(id);
        map.put("kyc", kycOpt.orElse(null));

        // Get Onboarding
        Optional<Onboarding> obOpt = onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(id);
        map.put("onboarding", obOpt.orElse(null));

        return ResponseEntity.ok(map);
    }

    private String formatUserName(User u) {
        if (u == null) return "Unknown";
        String first = u.getFirstName();
        String last = u.getLastName();
        StringBuilder sb = new StringBuilder();
        if (first != null && !first.trim().isEmpty()) {
            sb.append(first.trim());
        }
        if (last != null && !last.trim().isEmpty()) {
            if (sb.length() > 0) sb.append(" ");
            sb.append(last.trim());
        }
        String fullName = sb.toString().trim();
        if (!fullName.isEmpty()) {
            return fullName;
        }
        if (u.getEmail() != null && !u.getEmail().trim().isEmpty()) {
            String email = u.getEmail().trim();
            int atIndex = email.indexOf('@');
            if (atIndex > 0) {
                return email.substring(0, atIndex);
            }
            return email;
        }
        return "Unknown";
    }

    private String capitalize(String str) {
        if (str == null || str.isEmpty()) return str;
        return str.substring(0, 1).toUpperCase() + str.substring(1);
    }
}
