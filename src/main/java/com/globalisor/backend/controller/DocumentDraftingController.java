package com.globalisor.backend.controller;

import com.globalisor.backend.model.DraftDocument;
import com.globalisor.backend.model.Onboarding;
import com.globalisor.backend.model.Requirement;
import com.globalisor.backend.repository.DraftDocumentRepository;
import com.globalisor.backend.repository.OnboardingRepository;
import com.globalisor.backend.repository.RequirementRepository;
import com.globalisor.backend.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;

@CrossOrigin(origins = "*", maxAge = 3600)
@RestController
@RequestMapping("/api")
public class DocumentDraftingController {

    @Autowired private DraftDocumentRepository draftDocumentRepository;
    @Autowired private RequirementRepository requirementRepository;
    @Autowired private OnboardingRepository onboardingRepository;
    @Autowired private NotificationService notificationService;

    @GetMapping({"/admin/applications/{id}/draft-documents", "/applications/{id}/draft-documents"})
    public ResponseEntity<List<DraftDocument>> listApplicationDrafts(@PathVariable String id) {
        return ResponseEntity.ok(draftDocumentRepository.findByRequirementIdOrderByCreatedAtAsc(id));
    }

    @PostMapping({"/admin/applications/{id}/draft-documents", "/applications/{id}/draft-documents"})
    public ResponseEntity<?> generateDraftPack(@PathVariable String id,
                                             @RequestBody(required = false) Map<String, Object> body) {
        Optional<Requirement> reqOpt = requirementRepository.findById(id);
        if (reqOpt.isEmpty()) return ResponseEntity.notFound().build();
        Requirement req = reqOpt.get();

        String createdBy = (body != null && body.get("createdBy") != null) ? String.valueOf(body.get("createdBy")) : "Admin";
        Map<String, Object> data = req.getData() != null ? req.getData() : Collections.emptyMap();

        // Remove previous un-sent DRAFTs so regeneration stays clean; preserve SENT_FOR_SIGNATURE / SIGNED
        draftDocumentRepository.deleteByRequirementIdAndStatus(req.getId(), "DRAFT");

        Onboarding ob = req.getUserId() != null
                ? onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(req.getUserId()).orElse(null)
                : null;

        String companyName = extractCompanyName(data);
        String appRef = req.getApplicationReferenceNo() != null ? req.getApplicationReferenceNo() : "APP-PENDING";
        String regAddress = extractRegisteredAddress(data);
        String today = LocalDate.now().toString();

        List<Map<String, Object>> directors = extractDirectors(data, ob);
        List<Map<String, Object>> shareholders = extractShareholders(data, ob);
        Map<String, Object> cap = extractShareCapital(data, ob);
        String fyeDate = extractFye(data, ob);
        String fyeDayMonth = extractFyeDayMonth(data, ob);

        List<DraftDocument> generated = new ArrayList<>();

        // 1. Form 45 + Director Declaration per Director
        for (int i = 0; i < directors.size(); i++) {
            Map<String, Object> dir = directors.get(i);
            String dName = str(dir, "fullName", str(dir, "name", "Director " + (i + 1)));
            generated.add(buildDoc(req, appRef, companyName, "FORM_45",
                    "Form 45 & Director Declaration — " + dName, dName, "Director", createdBy,
                    renderForm45AndDeclarationHtml(companyName, dir, today)));
        }

        // 2. Form 24 — Return of Allotment of Shares
        String firstDirName = !directors.isEmpty()
                ? str(directors.get(0), "fullName", str(directors.get(0), "name", "Director"))
                : "Director";
        generated.add(buildDoc(req, appRef, companyName, "FORM_24",
                "Form 24 — Return of Allotment of Shares", firstDirName, "Director", createdBy,
                renderForm24Html(companyName, cap, shareholders, today)));

        // 3. Form 44 — Notice of Situation of Registered Office
        generated.add(buildDoc(req, appRef, companyName, "FORM_44",
                "Form 44 — Notice of Registered Office & Office Hours", firstDirName, "Director", createdBy,
                renderForm44Html(companyName, regAddress, firstDirName, today)));

        // 4. Register of Nominee Director (+ Letter of Indemnity if nominee)
        boolean hasNomineeDir = directors.stream().anyMatch(d ->
                Boolean.TRUE.equals(d.get("isNominee")) || "globalisor".equalsIgnoreCase(str(d, "source", "")));
        generated.add(buildDoc(req, appRef, companyName, "REGISTER_NOMINEE_DIRECTOR",
                "Register of Nominee Director", firstDirName, "Director", createdBy,
                renderRegisterOfNomineeDirectorHtml(companyName, regAddress, directors, hasNomineeDir)));
        if (hasNomineeDir) {
            generated.add(buildDoc(req, appRef, companyName, "LETTER_OF_INDEMNITY",
                    "Letter of Indemnity — Nominee Director", firstDirName, "Director / Client", createdBy,
                    renderLetterOfIndemnityHtml(companyName, firstDirName)));
        }

        // 5. Certificate of Appointment of Corporate Representative (per Corporate Shareholder)
        for (Map<String, Object> sh : shareholders) {
            if ("corporate".equalsIgnoreCase(str(sh, "type", ""))) {
                String corpName = str(sh, "companyName", str(sh, "name", "Corporate Shareholder"));
                generated.add(buildDoc(req, appRef, companyName, "CORP_REP_CERT",
                        "Certificate of Corporate Representative — " + corpName, corpName, "Corporate Shareholder", createdBy,
                        renderCorpRepCertHtml(companyName, sh, today)));
            }
        }

        // 6. Consent to Act as Data Protection Officer (DPO)
        Map<String, Object> dpoPerson = !directors.isEmpty() ? directors.get(0) : Collections.emptyMap();
        String dpoName = str(dpoPerson, "fullName", str(dpoPerson, "name", firstDirName));
        generated.add(buildDoc(req, appRef, companyName, "DPO_CONSENT",
                "Consent to Act as Data Protection Officer (DPO)", dpoName, "DPO / Director", createdBy,
                renderDpoConsentHtml(companyName, dpoPerson, today)));

        // 7. First Directors' Resolution in Writing
        generated.add(buildDoc(req, appRef, companyName, "DIRECTORS_RESOLUTION",
                "Directors' Resolution in Writing (Incorporation)", firstDirName, "Board of Directors", createdBy,
                renderDirectorsResolutionHtml(companyName, regAddress, directors, shareholders, cap, fyeDayMonth, fyeDate, dpoName, today)));

        // 8. RONS Notice per Shareholder
        for (int i = 0; i < shareholders.size(); i++) {
            Map<String, Object> sh = shareholders.get(i);
            String shName = str(sh, "fullName", str(sh, "companyName", str(sh, "name", "Shareholder " + (i + 1))));
            generated.add(buildDoc(req, appRef, companyName, "RONS_NOTICE",
                    "RONS Declaration — " + shName, shName, "Shareholder", createdBy,
                    renderRonsNoticeHtml(companyName, regAddress, sh, today)));
        }

        List<DraftDocument> saved = draftDocumentRepository.saveAll(generated);
        return ResponseEntity.ok(saved);
    }

    @PutMapping({"/admin/draft-documents/{docId}", "/draft-documents/{docId}"})
    public ResponseEntity<?> updateDraftDocument(@PathVariable String docId, @RequestBody Map<String, Object> body) {
        Optional<DraftDocument> opt = draftDocumentRepository.findById(docId);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();
        DraftDocument doc = opt.get();
        if (body.get("title") != null) doc.setTitle(String.valueOf(body.get("title")));
        if (body.get("htmlContent") != null) doc.setHtmlContent(String.valueOf(body.get("htmlContent")));
        doc.setUpdatedAt(System.currentTimeMillis());
        return ResponseEntity.ok(draftDocumentRepository.save(doc));
    }

    @PostMapping({"/admin/applications/{id}/draft-documents/send", "/applications/{id}/draft-documents/send"})
    public ResponseEntity<?> sendDraftsForSignature(@PathVariable String id,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        Optional<Requirement> reqOpt = requirementRepository.findById(id);
        if (reqOpt.isEmpty()) return ResponseEntity.notFound().build();
        Requirement req = reqOpt.get();

        List<DraftDocument> docs = draftDocumentRepository.findByRequirementIdOrderByCreatedAtAsc(id);
        if (docs.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "No draft documents found. Please generate drafts first."));
        }

        long now = System.currentTimeMillis();
        int sentCount = 0;
        for (DraftDocument doc : docs) {
            if ("DRAFT".equals(doc.getStatus())) {
                doc.setStatus("SENT_FOR_SIGNATURE");
                doc.setSentAt(now);
                doc.setUpdatedAt(now);
                draftDocumentRepository.save(doc);
                sentCount++;
            }
        }

        if (req.getUserId() != null) {
            try {
                notificationService.sendNotification(
                        req.getUserId(),
                        "Incorporation Documents Ready for Signature",
                        sentCount + " statutory incorporation document(s) are ready for your review and e-signature in the Client Portal.",
                        "documents",
                        req.getId(),
                        "Action Required"
                );
            } catch (Exception ignored) {}
        }

        return ResponseEntity.ok(Map.of("success", true, "sentCount", sentCount, "documents", draftDocumentRepository.findByRequirementIdOrderByCreatedAtAsc(id)));
    }

    @GetMapping("/clients/{clientId}/draft-documents")
    public ResponseEntity<List<DraftDocument>> listClientDrafts(@PathVariable String clientId) {
        List<DraftDocument> all = draftDocumentRepository.findByClientIdOrderByCreatedAtDesc(clientId);
        List<DraftDocument> visible = new ArrayList<>();
        for (DraftDocument d : all) {
            if ("SENT_FOR_SIGNATURE".equals(d.getStatus()) || "SIGNED".equals(d.getStatus())) {
                visible.add(d);
            }
        }
        return ResponseEntity.ok(visible);
    }

    @PostMapping("/clients/draft-documents/{docId}/sign")
    public ResponseEntity<?> signDraftDocument(@PathVariable String docId, @RequestBody Map<String, Object> body) {
        Optional<DraftDocument> opt = draftDocumentRepository.findById(docId);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();
        DraftDocument doc = opt.get();

        String signatureDataUrl = body.get("signatureDataUrl") != null ? String.valueOf(body.get("signatureDataUrl")) : "";
        String typedSignature = body.get("typedSignature") != null ? String.valueOf(body.get("typedSignature")) : "";
        String signedBy = body.get("signedBy") != null ? String.valueOf(body.get("signedBy")) : "Client";

        if (signatureDataUrl.isEmpty() && typedSignature.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Please provide a drawn or typed signature."));
        }

        long now = System.currentTimeMillis();
        doc.setSignatureDataUrl(signatureDataUrl);
        doc.setTypedSignature(typedSignature);
        doc.setSignedBy(signedBy);
        doc.setSignedAt(now);
        doc.setStatus("SIGNED");
        doc.setUpdatedAt(now);

        String sigImg = !signatureDataUrl.isEmpty()
                ? "<img src=\"" + signatureDataUrl + "\" alt=\"Signature\" style=\"max-height:56px;display:block;\"/>"
                : "<div style=\"font-family:cursive;font-size:22px;color:#0f172a;\">" + esc(typedSignature) + "</div>";
        String sigStamp = "<div style=\"margin-top:20px;padding:12px 16px;border:1px solid #bbf7d0;background:#f0fdf4;border-radius:8px;\">"
                + "<div style=\"font-size:11px;font-weight:700;color:#166534;text-transform:uppercase;\">Digitally Signed</div>"
                + sigImg
                + "<div style=\"font-size:11px;color:#334155;margin-top:4px;\">Signed by <strong>" + esc(signedBy) + "</strong> on " + LocalDate.now() + "</div>"
                + "</div>";
        doc.setHtmlContent((doc.getHtmlContent() != null ? doc.getHtmlContent() : "") + sigStamp);

        DraftDocument saved = draftDocumentRepository.save(doc);
        return ResponseEntity.ok(saved);
    }

    private DraftDocument buildDoc(Requirement req, String appRef, String companyName, String templateKey,
                                   String title, String signerName, String signerRole, String createdBy, String html) {
        DraftDocument d = new DraftDocument();
        d.setRequirementId(req.getId());
        d.setClientId(req.getUserId());
        d.setTenantId(req.getTenantId() != null ? req.getTenantId() : "globalisor");
        d.setApplicationRef(appRef);
        d.setCompanyName(companyName);
        d.setTemplateKey(templateKey);
        d.setTitle(title);
        d.setSignerName(signerName);
        d.setSignerRole(signerRole);
        d.setHtmlContent(html);
        d.setStatus("DRAFT");
        d.setCreatedBy(createdBy);
        return d;
    }

    private String extractCompanyName(Map<String, Object> data) {
        if (data.get("names") instanceof List && !((List<?>) data.get("names")).isEmpty()) {
            return String.valueOf(((List<?>) data.get("names")).get(0)).toUpperCase();
        }
        return "PROPOSED COMPANY PTE. LTD.";
    }

    private String extractRegisteredAddress(Map<String, Object> data) {
        String custom = str(data, "registeredAddress", "");
        if (!custom.isEmpty()) return custom;
        return "10 Anson Road, #16-04 International Plaza, Singapore 079903";
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractDirectors(Map<String, Object> data, Onboarding ob) {
        if (data.get("directors") instanceof List && !((List<?>) data.get("directors")).isEmpty()) {
            return (List<Map<String, Object>>) data.get("directors");
        }
        if (ob != null && ob.getStep2DirectorDetails() != null && ob.getStep2DirectorDetails().getData().get("list") instanceof List) {
            return (List<Map<String, Object>>) ob.getStep2DirectorDetails().getData().get("list");
        }
        return Collections.singletonList(Map.of("fullName", "PROPOSED DIRECTOR", "idNumber", "—", "nationality", "SINGAPOREAN"));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractShareholders(Map<String, Object> data, Onboarding ob) {
        if (data.get("shareholders") instanceof List && !((List<?>) data.get("shareholders")).isEmpty()) {
            return (List<Map<String, Object>>) data.get("shareholders");
        }
        List<Map<String, Object>> list = new ArrayList<>();
        if (ob != null && ob.getStep3IndividualShareholder() != null && ob.getStep3IndividualShareholder().getData().get("list") instanceof List) {
            list.addAll((List<Map<String, Object>>) ob.getStep3IndividualShareholder().getData().get("list"));
        }
        if (ob != null && ob.getStep4CorporateShareholder() != null && ob.getStep4CorporateShareholder().getData().get("list") instanceof List) {
            for (Map<String, Object> c : (List<Map<String, Object>>) ob.getStep4CorporateShareholder().getData().get("list")) {
                Map<String, Object> copy = new HashMap<>(c);
                copy.put("type", "corporate");
                list.add(copy);
            }
        }
        if (list.isEmpty()) list.add(Map.of("fullName", "PROPOSED SHAREHOLDER", "type", "Individual", "shares", 1000, "sharePercent", 100));
        return list;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractShareCapital(Map<String, Object> data, Onboarding ob) {
        if (data.get("shareCapital") instanceof Map) return (Map<String, Object>) data.get("shareCapital");
        if (data.get("capital") instanceof Map) return (Map<String, Object>) data.get("capital");
        return Map.of("currency", "SGD", "ordinaryShares", 1000, "ordinaryAmount", 1000);
    }

    private String extractFye(Map<String, Object> data, Onboarding ob) {
        String fye = str(data, "fye", str(data, "fyeDate", ""));
        return fye.isEmpty() ? "31 Dec 2027" : fye;
    }

    private String extractFyeDayMonth(Map<String, Object> data, Onboarding ob) {
        String dm = str(data, "fyeDayMonth", "");
        return dm.isEmpty() ? "31 December" : dm;
    }

    private String str(Map<String, Object> m, String key, String def) {
        if (m == null || m.get(key) == null) return def;
        String v = String.valueOf(m.get(key)).trim();
        return v.isEmpty() ? def : v;
    }

    private String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private String renderForm45AndDeclarationHtml(String companyName, Map<String, Object> dir, String today) {
        String name = esc(str(dir, "fullName", str(dir, "name", "")));
        String addr = esc(str(dir, "residentialAddress", str(dir, "addr", "")));
        String idNum = esc(str(dir, "idNumber", str(dir, "idNum", "")));
        String nationality = esc(str(dir, "nationality", str(dir, "nation", "")));
        String contact = esc(str(dir, "mobile", str(dir, "phone", "")));
        boolean isNom = Boolean.TRUE.equals(dir.get("isNominee")) || "globalisor".equalsIgnoreCase(str(dir, "source", ""));

        return "<div style=\"font-family:Georgia,serif;color:#0f172a;line-height:1.55;font-size:13px;\">"
                + "<div style=\"display:flex;justify-content:space-between;align-items:flex-start;border-bottom:2px solid #0f172a;padding-bottom:10px;margin-bottom:14px;\">"
                + "<div><strong>THE COMPANIES ACT 1967 — SECTION 173C(a)</strong><br/>CONSENT TO ACT AS DIRECTOR AND STATEMENT OF NON DISQUALIFICATION TO ACT AS DIRECTOR</div>"
                + "<div style=\"border:1.5px solid #0f172a;padding:6px 14px;text-align:center;\"><div style=\"font-size:10px;\">FORM</div><div style=\"font-size:20px;font-weight:bold;\">45</div></div>"
                + "</div>"
                + "<p><strong>Name of Company:</strong> " + esc(companyName) + " &nbsp;&nbsp;&nbsp; <strong>Company No:</strong> Pending Incorporation</p>"
                + "<p>I, the undermentioned person, hereby consent to act as a director of the abovenamed company with effect from the date of incorporation and declare that I am not disqualified from acting as a director under sections 148, 149, 149A, 154, 155, 155A, 155B, 157, or 339 of the Companies Act 1967, and undertake to abide by my statutory and common law duties and use this company only for legitimate business purposes.</p>"
                + "<table style=\"width:100%;border-collapse:collapse;margin:14px 0;\">"
                + "<tr><td style=\"padding:6px;border:1px solid #cbd5e1;width:32%;\"><strong>Name</strong></td><td style=\"padding:6px;border:1px solid #cbd5e1;\">" + name + "</td></tr>"
                + "<tr><td style=\"padding:6px;border:1px solid #cbd5e1;\"><strong>Residential Address</strong></td><td style=\"padding:6px;border:1px solid #cbd5e1;\">" + addr + "</td></tr>"
                + "<tr><td style=\"padding:6px;border:1px solid #cbd5e1;\"><strong>NRIC / Passport / FIN</strong></td><td style=\"padding:6px;border:1px solid #cbd5e1;\">" + idNum + " &nbsp;&nbsp; <strong>Nationality:</strong> " + nationality + "</td></tr>"
                + "<tr><td style=\"padding:6px;border:1px solid #cbd5e1;\"><strong>Contact Number</strong></td><td style=\"padding:6px;border:1px solid #cbd5e1;\">" + contact + " &nbsp;&nbsp; <strong>Date:</strong> " + today + "</td></tr>"
                + "</table>"
                + "<hr style=\"margin:18px 0;border:none;border-top:1px dashed #94a3b8;\"/>"
                + "<h4 style=\"margin:0 0 8px;\">Director Declaration Form — " + esc(companyName) + "</h4>"
                + "<p>I, <strong>" + name + "</strong>, proposed to be appointed as a Director of the Company, solemnly and sincerely declare that: (1) I am not a Politically Exposed Person; (2) I am not a relative or associate of any Politically Exposed Person; (3) I have not been convicted of any financial crime in any jurisdiction; (4) I am not under trial for any financial crime.</p>"
                + "<p>" + (isNom ? "☑ I am a Nominee Director" : "☑ I am not holding this directorship in any nominee capacity") + "</p>"
                + "<p style=\"margin-top:18px;\">Signature: X ___________________________ &nbsp;&nbsp;&nbsp; Date: " + today + "</p>"
                + "</div>";
    }

    private String renderForm24Html(String companyName, Map<String, Object> cap, List<Map<String, Object>> shareholders, String today) {
        String currency = esc(str(cap, "currency", "SGD"));
        String ordShares = esc(str(cap, "ordinaryShares", str(cap, "shares", "1000")));
        String ordAmt = esc(str(cap, "ordinaryAmount", str(cap, "amount", "1000")));

        StringBuilder shRows = new StringBuilder();
        for (int i = 0; i < shareholders.size(); i++) {
            Map<String, Object> s = shareholders.get(i);
            String sName = esc(str(s, "fullName", str(s, "companyName", str(s, "name", "Shareholder " + (i + 1)))));
            String sAddr = esc(str(s, "residentialAddress", str(s, "registeredAddress", str(s, "addr", "—"))));
            String sId = esc(str(s, "idNumber", str(s, "uen", str(s, "idNum", "—"))));
            String sNat = esc(str(s, "nationality", str(s, "countryOfIncorporation", "Singapore")));
            String sShares = esc(str(s, "shares", str(s, "numberOfShares", ordShares)));
            shRows.append("<tr>")
                    .append("<td style=\"padding:6px;border:1px solid #cbd5e1;\">").append(i + 1).append(". ").append(sName).append("<br/>").append(sAddr).append("<br/>ID/UEN: ").append(sId).append(" (").append(sNat).append(")</td>")
                    .append("<td style=\"padding:6px;border:1px solid #cbd5e1;\">").append(sShares).append(" Ordinary shares<br/>Date: On the date of Incorporation</td>")
                    .append("</tr>");
        }

        return "<div style=\"font-family:Georgia,serif;color:#0f172a;line-height:1.55;font-size:13px;\">"
                + "<div style=\"text-align:center;border-bottom:2px solid #0f172a;padding-bottom:8px;margin-bottom:12px;\">"
                + "<strong>FORM 24 — THE COMPANIES ACT 1967, SECTION 63(1)</strong><br/>RETURN OF ALLOTMENT OF SHARES"
                + "</div>"
                + "<p><strong>Name of Company:</strong> " + esc(companyName) + " &nbsp;&nbsp; <strong>Company No:</strong> Pending</p>"
                + "<p><strong>1. Payable in cash</strong></p>"
                + "<table style=\"width:100%;border-collapse:collapse;margin-bottom:14px;\">"
                + "<tr style=\"background:#f8fafc;\"><th style=\"padding:6px;border:1px solid #cbd5e1;\">Class</th><th style=\"padding:6px;border:1px solid #cbd5e1;\">Number of Shares</th><th style=\"padding:6px;border:1px solid #cbd5e1;\">Currency</th><th style=\"padding:6px;border:1px solid #cbd5e1;\">Issued &amp; Due</th></tr>"
                + "<tr><td style=\"padding:6px;border:1px solid #cbd5e1;\">Ordinary</td><td style=\"padding:6px;border:1px solid #cbd5e1;\">" + ordShares + "</td><td style=\"padding:6px;border:1px solid #cbd5e1;\">" + currency + "</td><td style=\"padding:6px;border:1px solid #cbd5e1;\">" + currency + " " + ordAmt + "</td></tr>"
                + "</table>"
                + "<p><strong>3. List of Allottees</strong></p>"
                + "<table style=\"width:100%;border-collapse:collapse;margin-bottom:14px;\">"
                + "<tr style=\"background:#f8fafc;\"><th style=\"padding:6px;border:1px solid #cbd5e1;\">(a)-(d) Name, Address, ID/UEN, Nationality</th><th style=\"padding:6px;border:1px solid #cbd5e1;\">(e)-(f) Shares Allotted &amp; Date</th></tr>"
                + shRows
                + "</table>"
                + "<p><strong>Dated:</strong> " + today + " &nbsp;&nbsp;&nbsp; Signature: x_________________________ (Director)</p>"
                + "</div>";
    }

    private String renderForm44Html(String companyName, String regAddress, String dirName, String today) {
        return "<div style=\"font-family:Georgia,serif;color:#0f172a;line-height:1.55;font-size:13px;\">"
                + "<div style=\"text-align:center;border-bottom:2px solid #0f172a;padding-bottom:8px;margin-bottom:12px;\">"
                + "<strong>FORM 44 — THE COMPANIES ACT 1967, SECTION 143(1)</strong><br/>NOTICE OF SITUATION OF REGISTERED OFFICE AND OF OFFICE HOURS AT TIME OF REGISTRATION"
                + "</div>"
                + "<p><strong>Name of Company:</strong> " + esc(companyName) + " &nbsp;&nbsp; <strong>Company No:</strong> Pending UEN</p>"
                + "<p>To: The Registrar of Companies &amp; Businesses, Singapore</p>"
                + "<p>The above-named Company hereby gives notice that at the time of incorporation:</p>"
                + "<p>(a) its registered office will be situated at: <strong>" + esc(regAddress) + "</strong></p>"
                + "<p>(b) the days and hours during which the office will be open and accessible to the public will be: <strong>10:00 AM to 5:00 PM</strong></p>"
                + "<p style=\"margin-top:20px;\">Dated this: " + today + "</p>"
                + "<p>Signature: x_________________________ (" + esc(dirName) + ", Director)</p>"
                + "</div>";
    }

    private String renderRegisterOfNomineeDirectorHtml(String companyName, String regAddress, List<Map<String, Object>> directors, boolean hasNomineeDir) {
        return "<div style=\"font-family:Georgia,serif;color:#0f172a;line-height:1.55;font-size:13px;\">"
                + "<h3 style=\"text-align:center;border-bottom:2px solid #0f172a;padding-bottom:8px;\">REGISTER OF NOMINEE DIRECTOR</h3>"
                + "<table style=\"width:100%;border-collapse:collapse;margin:12px 0;\">"
                + "<tr><td style=\"padding:6px;border:1px solid #cbd5e1;width:35%;\"><strong>Name of the Company</strong></td><td style=\"padding:6px;border:1px solid #cbd5e1;\">" + esc(companyName) + "</td></tr>"
                + "<tr><td style=\"padding:6px;border:1px solid #cbd5e1;\"><strong>Registered Office Address</strong></td><td style=\"padding:6px;border:1px solid #cbd5e1;\">" + esc(regAddress) + "</td></tr>"
                + "</table>"
                + (hasNomineeDir
                ? "<p>A Nominee Director arrangement is in effect as of the date of incorporation and particulars of the nominator are recorded in this register.</p>"
                : "<p>The Company confirms that no director of the Company is acting as a nominee director, and the Company has not received any information or notice of any nominee director arrangement as at the date of this declaration.</p>")
                + "<p style=\"margin-top:24px;\">_________________________<br/>Director</p>"
                + "</div>";
    }

    private String renderLetterOfIndemnityHtml(String companyName, String dirName) {
        return "<div style=\"font-family:Georgia,serif;color:#0f172a;line-height:1.55;font-size:13px;\">"
                + "<div style=\"text-align:center;\"><strong>" + esc(companyName) + "</strong><br/>(Incorporated in the Republic of Singapore)<br/><u>LETTER OF INDEMNITY</u></div>"
                + "<p><strong>GLOBALISOR PTE. LTD.</strong> (UEN: 201615179G)</p>"
                + "<p><strong>INDEMNITY AS NOMINEE DIRECTOR OF " + esc(companyName) + " (THE \"COMPANY\")</strong></p>"
                + "<p>We have requested that you or any of your assignees act as nominee resident director (Nominee Director) of the Company and in consideration of your agreeing at our request to act as a Nominee Director of the Company, we hereby irrevocably and unconditionally undertake to indemnify and keep indemnified in full you and all Indemnified Parties in accordance with clauses 1 to 10 under the laws of the Republic of Singapore.</p>"
                + "<p style=\"margin-top:24px;\">Yours faithfully,<br/>For and on behalf of <strong>" + esc(companyName) + "</strong><br/><br/>_________________________<br/>" + esc(dirName) + "</p>"
                + "</div>";
    }

    private String renderCorpRepCertHtml(String companyName, Map<String, Object> sh, String today) {
        String corpName = esc(str(sh, "companyName", str(sh, "name", "HOLDING COMPANY")));
        String uen = esc(str(sh, "uen", str(sh, "idNum", "")));
        return "<div style=\"font-family:Georgia,serif;color:#0f172a;line-height:1.55;font-size:13px;\">"
                + "<div style=\"text-align:center;\"><strong>" + corpName + "</strong>" + (uen.isEmpty() ? "" : "<br/>(UEN: " + uen + ")") + "</div>"
                + "<h3 style=\"text-align:center;\">CERTIFICATE OF APPOINTMENT OF CORPORATE REPRESENTATIVE</h3>"
                + "<p>The Board of Directors of <strong>" + corpName + "</strong> hereby certifies that its authorized representative is appointed as the Corporate Representative to represent the Company at all general meetings of <strong>" + esc(companyName) + "</strong> and to exercise all rights and powers on behalf of <strong>" + corpName + "</strong>.</p>"
                + "<p>Dated this: " + today + "</p>"
                + "<p style=\"margin-top:24px;\">__________________________________<br/>Director / Authorised Representative of " + corpName + "</p>"
                + "</div>";
    }

    private String renderDpoConsentHtml(String companyName, Map<String, Object> dpo, String today) {
        String name = esc(str(dpo, "fullName", str(dpo, "name", "")));
        String idNum = esc(str(dpo, "idNumber", str(dpo, "idNum", "")));
        String addr = esc(str(dpo, "residentialAddress", str(dpo, "addr", "")));
        String email = esc(str(dpo, "email", ""));
        String phone = esc(str(dpo, "mobile", str(dpo, "phone", "")));

        return "<div style=\"font-family:Georgia,serif;color:#0f172a;line-height:1.55;font-size:13px;\">"
                + "<p>Date: " + today + "</p>"
                + "<p>To: The Company Secretary, Globalisor Pte. Ltd., 10 Anson Road, #16-04, International Plaza, Singapore 079903</p>"
                + "<p><strong>Subject: Consent to Act as Data Protection Officer (\"DPO\")</strong></p>"
                + "<p>I, <strong>" + name + "</strong>, NRIC/Passport No. <strong>" + idNum + "</strong>, residing at <strong>" + addr + "</strong>, hereby consent to act as the Data Protection Officer (\"DPO\") of <strong>" + esc(companyName) + "</strong> with effect from the date of incorporation.</p>"
                + "<p>Email: " + email + "<br/>Contact Number: " + phone + "</p>"
                + "<p style=\"margin-top:24px;\">Yours faithfully,<br/><br/>_________________________<br/>" + name + " (Director / DPO)</p>"
                + "</div>";
    }

    private String renderDirectorsResolutionHtml(String companyName, String regAddress, List<Map<String, Object>> directors,
                                                 List<Map<String, Object>> shareholders, Map<String, Object> cap,
                                                 String fyeDayMonth, String fyeDate, String dpoName, String today) {
        String currency = esc(str(cap, "currency", "SGD"));
        StringBuilder dirRows = new StringBuilder();
        for (Map<String, Object> d : directors) {
            dirRows.append("<tr><td style=\"padding:6px;border:1px solid #cbd5e1;\">")
                    .append(esc(str(d, "fullName", str(d, "name", ""))))
                    .append(" (").append(esc(str(d, "idNumber", str(d, "idNum", "")))).append(")</td>")
                    .append("<td style=\"padding:6px;border:1px solid #cbd5e1;\">On the Date of Incorporation</td></tr>");
        }
        StringBuilder allotRows = new StringBuilder();
        for (Map<String, Object> s : shareholders) {
            allotRows.append("<div><strong>").append(esc(str(s, "fullName", str(s, "companyName", str(s, "name", "")))))
                    .append("</strong> — ").append(esc(str(s, "shares", str(s, "numberOfShares", "1000")))).append(" Ordinary Shares</div>");
        }

        return "<div style=\"font-family:Georgia,serif;color:#0f172a;line-height:1.55;font-size:13px;\">"
                + "<h3 style=\"text-align:center;border-bottom:2px solid #0f172a;padding-bottom:8px;\">DIRECTORS' RESOLUTION IN WRITING PASSED PURSUANT TO THE COMPANY'S CONSTITUTION<br/>" + esc(companyName) + "</h3>"
                + "<p><strong>1. INCORPORATION OF COMPANY:</strong> Noted that the Company has been incorporated.</p>"
                + "<p><strong>2. FIRST DIRECTORS:</strong></p>"
                + "<table style=\"width:100%;border-collapse:collapse;margin-bottom:10px;\">" + dirRows + "</table>"
                + "<p><strong>3. SECRETARY &amp; 4. CONSTITUTION:</strong> Resolved that Globalisor Pte. Ltd. be appointed as Secretary and the Constitution filed with ACRA be adopted.</p>"
                + "<p><strong>5. ALLOTMENT OF SHARES (" + currency + "):</strong></p>" + allotRows
                + "<p><strong>7. REGISTERED OFFICE:</strong> " + esc(regAddress) + "</p>"
                + "<p><strong>9. FINANCIAL YEAR END:</strong> Fixed as <strong>" + esc(fyeDayMonth) + "</strong> each year, with the first financial year ending on <strong>" + esc(fyeDate) + "</strong>.</p>"
                + "<p><strong>11. DATA PROTECTION OFFICER:</strong> Resolved that <strong>" + esc(dpoName) + "</strong> be appointed as DPO.</p>"
                + "<p style=\"margin-top:20px;\">Date: " + today + " &nbsp;&nbsp;&nbsp; Directors' Signatures: _________________________</p>"
                + "</div>";
    }

    private String renderRonsNoticeHtml(String companyName, String regAddress, Map<String, Object> sh, String today) {
        String sName = esc(str(sh, "fullName", str(sh, "companyName", str(sh, "name", "Shareholder"))));
        String role = "corporate".equalsIgnoreCase(str(sh, "type", "")) ? "Authorised Signatory, " + sName + " (Corporate Shareholder)" : sName + " (Shareholder)";
        return "<div style=\"font-family:Georgia,serif;color:#0f172a;line-height:1.55;font-size:13px;\">"
                + "<p>Date: " + today + "</p>"
                + "<p>To: The Board of Directors, <strong>" + esc(companyName) + "</strong>, " + esc(regAddress) + "<br/>To: The Company Secretary, Globalisor Pte. Ltd., Singapore</p>"
                + "<p><strong>Notification and Confirmation for Updating the Register of Nominee Shareholders (RONS)</strong></p>"
                + "<p>I/We confirm receipt of the Singapore Companies Act 1967 (Sections 386ALA &amp; 386ALB) requirements regarding the Register of Nominee Shareholders (RONS).</p>"
                + "<p><strong>Are you holding your shares in " + esc(companyName) + " as a nominee for another person or entity?</strong><br/>Reply: ☐ YES &nbsp;&nbsp; ☒ NO</p>"
                + "<p>Declaration: I/We hereby confirm that the information provided in this letter is true, accurate and complete.</p>"
                + "<p style=\"margin-top:22px;\">________________________________________________<br/>" + role + "</p>"
                + "</div>";
    }
}
