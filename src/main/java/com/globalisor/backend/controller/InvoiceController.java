package com.globalisor.backend.controller;

import com.globalisor.backend.security.TenantContext;
import com.globalisor.backend.security.UserDetailsImpl;
import com.globalisor.backend.model.Invoice;
import com.globalisor.backend.model.Onboarding;
import com.globalisor.backend.model.TenantConfig;
import com.globalisor.backend.repository.InvoiceRepository;
import com.globalisor.backend.repository.OnboardingRepository;
import com.globalisor.backend.repository.RequirementRepository;
import com.globalisor.backend.repository.UserRepository;
import com.globalisor.backend.service.EmailService;
import com.globalisor.backend.service.TenantConfigService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/invoices")
public class InvoiceController {

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired(required = false)
    private TenantConfigService tenantConfigService;

    @Autowired(required = false)
    private EmailService emailService;

    @Autowired(required = false)
    private UserRepository userRepository;

    @Autowired(required = false)
    private RequirementRepository requirementRepository;

    @Autowired(required = false)
    private OnboardingRepository onboardingRepository;

    @Autowired
    private HttpServletRequest httpServletRequest;

    @GetMapping
    public ResponseEntity<?> listInvoices(
            @RequestParam(value = "status", required = false) String statusFilter,
            @RequestParam(value = "q", required = false) String query
    ) {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<Invoice> all = invoiceRepository.findAll();
        all.sort((a, b) -> Long.compare(
                b.getCreatedAt() != null ? b.getCreatedAt() : 0L,
                a.getCreatedAt() != null ? a.getCreatedAt() : 0L
        ));

        String todayStr = LocalDate.now().toString();
        String q = query != null ? query.trim().toLowerCase() : "";
        String stFilter = statusFilter != null ? statusFilter.trim().toUpperCase() : "ALL";

        int totalCount = 0;
        int paidCount = 0;
        int unpaidCount = 0;
        int overdueCount = 0;
        double paidAmount = 0.0;
        double unpaidAmount = 0.0;

        List<Invoice> filtered = new ArrayList<>();
        for (Invoice inv : all) {
            if (!TenantContext.matchesTenant(inv.getTenantId(), activeTenant)) continue;
            totalCount++;
            String st = inv.getStatus() != null ? inv.getStatus().toUpperCase() : "PENDING";
            double amt = resolveTotalAmount(inv);
            boolean isPaid = "PAID".equals(st);
            boolean isOverdue = !isPaid && !"CANCELLED".equals(st)
                    && inv.getDueDate() != null && !inv.getDueDate().isBlank()
                    && inv.getDueDate().compareTo(todayStr) < 0;

            if (isPaid) {
                paidCount++;
                paidAmount += amt;
            } else if (!"CANCELLED".equals(st)) {
                unpaidCount++;
                unpaidAmount += amt;
                if (isOverdue) overdueCount++;
            }

            if (!"ALL".equals(stFilter)) {
                if ("OVERDUE".equals(stFilter) && !isOverdue) continue;
                else if ("UNPAID".equals(stFilter) && (isPaid || "CANCELLED".equals(st))) continue;
                else if (!"OVERDUE".equals(stFilter) && !"UNPAID".equals(stFilter) && !st.equals(stFilter)) continue;
            }

            if (!q.isEmpty()) {
                String haystack = String.join(" ",
                        safeStr(inv.getInvoiceNumber()),
                        safeStr(inv.getCompanyName()),
                        safeStr(inv.getClientName()),
                        safeStr(inv.getClientEmail()),
                        safeStr(inv.getDescription())
                ).toLowerCase();
                if (!haystack.contains(q)) continue;
            }

            filtered.add(inv);
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("totalCount", totalCount);
        summary.put("paidCount", paidCount);
        summary.put("unpaidCount", unpaidCount);
        summary.put("overdueCount", overdueCount);
        summary.put("paidAmount", paidAmount);
        summary.put("unpaidAmount", unpaidAmount);

        Map<String, Object> paymentConfig = buildPaymentConfigSummary(activeTenant);

        return ResponseEntity.ok(Map.of(
                "invoices", filtered,
                "summary", summary,
                "paymentConfig", paymentConfig
        ));
    }

    @GetMapping("/clients")
    public ResponseEntity<?> listClientOptions() {
        Map<String, Map<String, Object>> clientMap = new LinkedHashMap<>();

        if (requirementRepository != null) {
            requirementRepository.findAll().forEach(r -> {
                Map<String, Object> d = r.getData();
                if (d == null) return;
                Object rawCo = d.get("companyName");
                if (rawCo == null) rawCo = d.get("proposedCompanyName");
                if (rawCo == null && d.get("names") instanceof List<?> nl && !nl.isEmpty()) rawCo = nl.get(0);
                String compName = rawCo != null ? String.valueOf(rawCo).trim() : "";
                String cName = "";
                String cEmail = "";
                String cPhone = "";
                if (d.get("contact") instanceof Map<?, ?> c) {
                    String fn = c.get("firstName") != null ? String.valueOf(c.get("firstName")).trim() : "";
                    String ln = c.get("lastName") != null ? String.valueOf(c.get("lastName")).trim() : "";
                    cName = (fn + " " + ln).trim();
                    cEmail = c.get("email") != null ? String.valueOf(c.get("email")).trim() : "";
                    cPhone = c.get("phone") != null ? String.valueOf(c.get("phone")).trim() : "";
                }
                if (!compName.isEmpty() || !cEmail.isEmpty()) {
                    String key = (!compName.isEmpty() ? compName : cEmail).toUpperCase();
                    if (!clientMap.containsKey(key)) {
                        Map<String, Object> item = new HashMap<>();
                        item.put("clientId", r.getUserId() != null ? r.getUserId() : r.getId());
                        item.put("companyName", !compName.isEmpty() ? compName : cName);
                        item.put("clientName", !cName.isEmpty() ? cName : compName);
                        item.put("clientEmail", cEmail);
                        item.put("clientPhone", cPhone);
                        clientMap.put(key, item);
                    }
                }
            });
        }

        if (userRepository != null) {
            userRepository.findAll().forEach(u -> {
                boolean isClientUser = u.getRole() == null
                        || "USER".equalsIgnoreCase(u.getRole())
                        || "CLIENT".equalsIgnoreCase(u.getRole());
                if (!isClientUser) return;
                String name = ((safeStr(u.getFirstName())) + " " + safeStr(u.getLastName())).trim();
                String comp = safeStr(u.getCompanyName());
                if (comp.isEmpty() || "N/A".equalsIgnoreCase(comp)) comp = name;
                String email = safeStr(u.getEmail());
                if (comp.isEmpty() && email.isEmpty()) return;
                String key = (!comp.isEmpty() ? comp : email).toUpperCase();
                if (!clientMap.containsKey(key)) {
                    Map<String, Object> item = new HashMap<>();
                    item.put("clientId", u.getId());
                    item.put("companyName", comp);
                    item.put("clientName", !name.isEmpty() ? name : comp);
                    item.put("clientEmail", email);
                    item.put("clientPhone", safeStr(u.getPhone()));
                    clientMap.put(key, item);
                }
            });
        }

        return ResponseEntity.ok(new ArrayList<>(clientMap.values()));
    }

    @PostMapping
    public ResponseEntity<?> createInvoice(@RequestBody Map<String, Object> body) {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        String clientType = body.get("clientType") != null ? String.valueOf(body.get("clientType")).trim().toUpperCase() : "EXISTING";
        String clientId = safeStr(body.get("clientId"));
        String clientName = safeStr(body.get("clientName"));
        String clientEmail = safeStr(body.get("clientEmail"));
        String clientPhone = safeStr(body.get("clientPhone"));
        String companyName = safeStr(body.get("companyName"));
        String currency = body.get("currency") != null && !String.valueOf(body.get("currency")).isBlank()
                ? String.valueOf(body.get("currency")).trim().toUpperCase()
                : "SGD";
        String dueDate = safeStr(body.get("dueDate"));
        String notes = safeStr(body.get("notes"));
        String createdBy = body.get("createdBy") != null ? String.valueOf(body.get("createdBy")).trim() : "Admin";
        boolean sendEmail = Boolean.TRUE.equals(body.get("sendEmail"));

        if (companyName.isEmpty() && clientName.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Company Name or Client Name is required."));
        }
        if (companyName.isEmpty()) companyName = clientName;
        if (clientName.isEmpty()) clientName = companyName;

        List<Invoice.InvoiceLineItem> items = new ArrayList<>();
        double total = 0.0;
        if (body.get("items") instanceof List<?> rawItems) {
            for (Object obj : rawItems) {
                if (obj instanceof Map<?, ?> m) {
                    String sName = m.get("serviceName") != null ? String.valueOf(m.get("serviceName")).trim() : "";
                    String sDesc = m.get("description") != null ? String.valueOf(m.get("description")).trim() : "";
                    double amt = 0.0;
                    if (m.get("amount") != null) {
                        try { amt = Double.parseDouble(String.valueOf(m.get("amount"))); } catch (NumberFormatException ignored) {}
                    }
                    if (!sName.isEmpty() || amt > 0) {
                        Invoice.InvoiceLineItem li = new Invoice.InvoiceLineItem();
                        li.setServiceName(sName.isEmpty() ? "Service Fee" : sName);
                        li.setDescription(sDesc);
                        li.setAmount(amt);
                        items.add(li);
                        total += amt;
                    }
                }
            }
        }
        if (items.isEmpty() || total <= 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "At least one line item with amount > 0 is required."));
        }

        String invoiceNo = generateNextInvoiceNumber();
        TenantConfig.PaymentGatewayConfig pg = getPaymentGatewayConfig(activeTenant);
        String provider = (pg != null && pg.getProvider() != null && !pg.getProvider().isBlank())
                ? pg.getProvider().trim().toUpperCase()
                : "WISE";
        String paymentLink = buildPaymentLink(pg, total, currency, invoiceNo, companyName);

        Invoice inv = new Invoice();
        inv.setInvoiceNumber(invoiceNo);
        inv.setTenantId(activeTenant);
        inv.setClientType(clientType);
        inv.setClientId(!clientId.isEmpty() ? clientId : ("NEW-" + invoiceNo));
        inv.setClientName(clientName);
        inv.setClientEmail(clientEmail);
        inv.setClientPhone(clientPhone);
        inv.setCompanyName(companyName);
        inv.setCurrency(currency);
        inv.setTotalAmount(total);
        inv.setAmount(String.format(Locale.US, "%s %.2f", currency, total));
        inv.setStatus("PENDING");
        inv.setDate(LocalDate.now().toString());
        inv.setDueDate(!dueDate.isEmpty() ? dueDate : LocalDate.now().plusDays(7).toString());
        inv.setDescription(items.get(0).getServiceName() + (items.size() > 1 ? " (+ " + (items.size() - 1) + " more)" : ""));
        inv.setItems(items);
        inv.setNotes(notes);
        inv.setPaymentProvider(provider);
        inv.setPaymentLink(paymentLink);
        inv.setCreatedBy(createdBy);
        inv.setCreatedAt(System.currentTimeMillis());

        Invoice saved = invoiceRepository.save(inv);

        boolean emailSent = false;
        if (sendEmail && !clientEmail.isEmpty()) {
            emailSent = dispatchInvoiceEmail(saved);
            if (emailSent) {
                saved.setEmailSentAt(System.currentTimeMillis());
                saved = invoiceRepository.save(saved);
            }
        }

        return ResponseEntity.ok(Map.of(
                "success", true,
                "invoice", saved,
                "emailSent", emailSent
        ));
    }

    @PostMapping("/{id}/mark-paid")
    public ResponseEntity<?> markInvoicePaid(@PathVariable String id, @RequestBody(required = false) Map<String, Object> body) {
        Optional<Invoice> opt = invoiceRepository.findById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();
        Invoice inv = opt.get();
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        if (!TenantContext.matchesTenant(inv.getTenantId(), activeTenant)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        String method = body != null && body.get("paymentMethod") != null ? String.valueOf(body.get("paymentMethod")).trim() : "Bank Transfer / PayNow";
        String ref = body != null && body.get("paymentReference") != null ? String.valueOf(body.get("paymentReference")).trim() : "";
        String confirmedBy = body != null && body.get("confirmedBy") != null ? String.valueOf(body.get("confirmedBy")).trim() : "Admin";

        inv.setStatus("PAID");
        inv.setPaymentMethod(method);
        inv.setPaymentReference(ref);
        inv.setConfirmedBy(confirmedBy);
        inv.setPaidAt(System.currentTimeMillis());
        return ResponseEntity.ok(invoiceRepository.save(inv));
    }

    @PostMapping("/{id}/mark-unpaid")
    public ResponseEntity<?> markInvoiceUnpaid(@PathVariable String id) {
        Optional<Invoice> opt = invoiceRepository.findById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();
        Invoice inv = opt.get();
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        if (!TenantContext.matchesTenant(inv.getTenantId(), activeTenant)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        inv.setStatus("PENDING");
        inv.setPaidAt(null);
        inv.setPaymentReference(null);
        inv.setConfirmedBy(null);
        return ResponseEntity.ok(invoiceRepository.save(inv));
    }

    @PostMapping("/{id}/send-email")
    public ResponseEntity<?> sendInvoiceEmail(@PathVariable String id) {
        Optional<Invoice> opt = invoiceRepository.findById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();
        Invoice inv = opt.get();
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        if (!TenantContext.matchesTenant(inv.getTenantId(), activeTenant)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        if (inv.getClientEmail() == null || inv.getClientEmail().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Client email is missing on this invoice."));
        }
        boolean sent = dispatchInvoiceEmail(inv);
        if (sent) {
            inv.setEmailSentAt(System.currentTimeMillis());
            invoiceRepository.save(inv);
        }
        return ResponseEntity.ok(Map.of("success", sent, "invoice", inv));
    }

    @PostMapping("/{id}/send-reminder")
    public ResponseEntity<?> sendInvoiceReminder(@PathVariable String id, @RequestBody(required = false) Map<String, Object> body) {
        Optional<Invoice> opt = invoiceRepository.findById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();
        Invoice inv = opt.get();
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        if (!TenantContext.matchesTenant(inv.getTenantId(), activeTenant)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        String statusUpper = inv.getStatus() != null ? inv.getStatus().trim().toUpperCase() : "";
        if ("PAID".equals(statusUpper) || "CANCELLED".equals(statusUpper)) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "Cannot send payment reminder for a paid or cancelled invoice."));
        }
        if (inv.getClientEmail() == null || inv.getClientEmail().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "Client email is missing on this invoice."));
        }
        if (emailService == null) {
            return ResponseEntity.status(500).body(Map.of("success", false, "error", "Email service is not configured."));
        }

        String customMessage = body != null ? safeStr(body.get("customMessage")) : "";
        String sentBy = body != null ? safeStr(body.get("sentBy")) : "";
        if (sentBy.isEmpty()) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl ud) {
                String fn = ud.getFirstName() != null ? ud.getFirstName().trim() : "";
                String ln = ud.getLastName() != null ? ud.getLastName().trim() : "";
                String full = (fn + " " + ln).trim();
                sentBy = !full.isEmpty() ? full : (ud.getEmail() != null ? ud.getEmail() : "Admin");
            } else {
                sentBy = "Admin";
            }
        }

        boolean overdue = inv.getDueDate() != null
                && !inv.getDueDate().trim().isEmpty()
                && inv.getDueDate().trim().compareTo(LocalDate.now().toString()) < 0;
        int nextCount = (inv.getReminderCount() != null ? inv.getReminderCount() : 0) + 1;

        List<Onboarding.PaymentLineItem> payItems = new ArrayList<>();
        if (inv.getItems() != null) {
            for (Invoice.InvoiceLineItem li : inv.getItems()) {
                Onboarding.PaymentLineItem p = new Onboarding.PaymentLineItem();
                p.setServiceName(li.getServiceName());
                p.setDescription(li.getDescription());
                p.setAmount(li.getAmount());
                payItems.add(p);
            }
        }

        boolean sent = emailService.sendPaymentReminderEmail(
                inv.getClientEmail(),
                inv.getClientName(),
                inv.getCompanyName(),
                inv.getInvoiceNumber(),
                inv.getCurrency(),
                resolveTotalAmount(inv),
                payItems,
                inv.getDueDate(),
                inv.getPaymentLink(),
                customMessage,
                nextCount,
                overdue,
                inv.getId(),
                inv.getTenantId()
        );

        if (!sent) {
            return ResponseEntity.status(500).body(Map.of("success", false, "error", "Failed to dispatch payment reminder email."));
        }

        long now = System.currentTimeMillis();
        inv.setReminderCount(nextCount);
        inv.setLastReminderSentAt(now);
        if (inv.getReminderHistory() == null) {
            inv.setReminderHistory(new ArrayList<>());
        }
        Invoice.ReminderLog log = new Invoice.ReminderLog();
        log.setReminderNumber(nextCount);
        log.setSentAt(now);
        log.setSentBy(sentBy);
        log.setRecipientEmail(inv.getClientEmail());
        log.setMessage(customMessage);
        log.setOverdue(overdue);
        inv.getReminderHistory().add(log);
        invoiceRepository.save(inv);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "reminderCount", inv.getReminderCount(),
                "invoice", inv
        ));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteInvoice(@PathVariable String id) {
        Optional<Invoice> opt = invoiceRepository.findById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        if (!TenantContext.matchesTenant(opt.get().getTenantId(), activeTenant)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        invoiceRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("success", true));
    }

    private boolean dispatchInvoiceEmail(Invoice inv) {
        if (emailService == null || inv.getClientEmail() == null || inv.getClientEmail().isBlank()) return false;
        try {
            List<Onboarding.PaymentLineItem> payItems = new ArrayList<>();
            if (inv.getItems() != null) {
                for (Invoice.InvoiceLineItem li : inv.getItems()) {
                    Onboarding.PaymentLineItem p = new Onboarding.PaymentLineItem();
                    p.setServiceName(li.getServiceName());
                    p.setDescription(li.getDescription());
                    p.setAmount(li.getAmount());
                    payItems.add(p);
                }
            }
            return emailService.sendPaymentRequestEmail(
                    inv.getClientEmail(),
                    inv.getClientName(),
                    inv.getCompanyName(),
                    inv.getInvoiceNumber(),
                    inv.getCurrency(),
                    resolveTotalAmount(inv),
                    payItems,
                    inv.getDueDate(),
                    inv.getNotes(),
                    inv.getId(),
                    inv.getTenantId()
            );
        } catch (Exception e) {
            return false;
        }
    }

    private TenantConfig.PaymentGatewayConfig getPaymentGatewayConfig(String tenantId) {
        if (tenantConfigService == null) return null;
        try {
            TenantConfig tc = tenantConfigService.getMaskedConfig(tenantId);
            return tc != null ? tc.getPaymentGateway() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private Map<String, Object> buildPaymentConfigSummary(String tenantId) {
        TenantConfig.PaymentGatewayConfig pg = getPaymentGatewayConfig(tenantId);
        Map<String, Object> map = new HashMap<>();
        map.put("provider", pg != null && pg.getProvider() != null ? pg.getProvider() : "WISE");
        map.put("paymentHandleUrl", pg != null && pg.getPaymentHandleUrl() != null ? pg.getPaymentHandleUrl() : "");
        map.put("payNowUen", pg != null && pg.getPayNowUen() != null ? pg.getPayNowUen() : "");
        map.put("bankDetails", pg != null && pg.getBankDetails() != null ? pg.getBankDetails() : Collections.emptyMap());
        map.put("currency", pg != null && pg.getCurrency() != null ? pg.getCurrency() : "SGD");
        return map;
    }

    private String buildPaymentLink(TenantConfig.PaymentGatewayConfig pg, double totalAmount, String currency, String invoiceNo, String companyName) {
        String handleUrl = pg != null && pg.getPaymentHandleUrl() != null ? pg.getPaymentHandleUrl().trim() : "";
        if (!handleUrl.isEmpty() && (handleUrl.contains("wise.com/pay") || handleUrl.contains("wise-sandbox.com/pay"))) {
            String sep = handleUrl.contains("?") ? "&" : "?";
            String encodedDesc = URLEncoder.encode(invoiceNo + " - " + companyName, StandardCharsets.UTF_8);
            return handleUrl + sep + "amount=" + String.format(Locale.US, "%.2f", totalAmount)
                    + "&currency=" + URLEncoder.encode(currency, StandardCharsets.UTF_8)
                    + "&description=" + encodedDesc;
        }
        return handleUrl;
    }

    private String generateNextInvoiceNumber() {
        long maxNum = 0;
        for (Invoice inv : invoiceRepository.findAll()) {
            String num = inv.getInvoiceNumber();
            if (num != null && num.startsWith("INV-")) {
                String digits = num.substring(4).replaceAll("[^0-9]", "");
                if (!digits.isEmpty()) {
                    try {
                        long v = Long.parseLong(digits);
                        if (v > maxNum) maxNum = v;
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return String.format("INV-%04d", maxNum + 1);
    }

    private double resolveTotalAmount(Invoice inv) {
        if (inv.getTotalAmount() != null) return inv.getTotalAmount();
        if (inv.getAmount() != null) {
            String clean = inv.getAmount().replaceAll("[^0-9.]", "");
            if (!clean.isEmpty()) {
                try { return Double.parseDouble(clean); } catch (NumberFormatException ignored) {}
            }
        }
        return 0.0;
    }

    private String safeStr(Object v) {
        return v != null ? String.valueOf(v).trim() : "";
    }
}
