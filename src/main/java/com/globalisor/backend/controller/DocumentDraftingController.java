package com.globalisor.backend.controller;

import com.globalisor.backend.model.DraftDocument;
import com.globalisor.backend.model.Onboarding;
import com.globalisor.backend.model.Requirement;
import com.globalisor.backend.model.User;
import com.globalisor.backend.repository.DraftDocumentRepository;
import com.globalisor.backend.repository.OnboardingRepository;
import com.globalisor.backend.repository.RequirementRepository;
import com.globalisor.backend.repository.UserRepository;
import com.globalisor.backend.service.EmailService;
import com.globalisor.backend.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

@CrossOrigin(origins = "*", maxAge = 3600)
@RestController
@RequestMapping("/api")
public class DocumentDraftingController {

    private static final String W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    @Autowired private DraftDocumentRepository draftDocumentRepository;
    @Autowired private RequirementRepository requirementRepository;
    @Autowired private OnboardingRepository onboardingRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private NotificationService notificationService;
    @Autowired private EmailService emailService;

    @GetMapping({"/admin/applications/{id}/draft-documents", "/applications/{id}/draft-documents"})
    public ResponseEntity<List<DraftDocument>> listApplicationDrafts(@PathVariable String id) {
        return ResponseEntity.ok(draftDocumentRepository.findByRequirementIdOrderByCreatedAtAsc(id));
    }

    @DeleteMapping("/admin/draft-documents/clear-all")
    public ResponseEntity<?> clearAllDraftDocuments() {
        long count = draftDocumentRepository.count();
        draftDocumentRepository.deleteAll();
        return ResponseEntity.ok(Map.of("deleted", count));
    }

    @PostMapping({"/admin/applications/{id}/draft-documents", "/applications/{id}/draft-documents"})
    public ResponseEntity<?> generateDraftPack(@PathVariable String id,
                                             @RequestBody(required = false) Map<String, Object> body) {
        Optional<Requirement> reqOpt = requirementRepository.findById(id);
        if (reqOpt.isEmpty()) return ResponseEntity.notFound().build();
        Requirement req = reqOpt.get();

        String createdBy = (body != null && body.get("createdBy") != null) ? String.valueOf(body.get("createdBy")) : "Admin";
        Map<String, Object> data = req.getData() != null ? req.getData() : Collections.emptyMap();

        List<DraftDocument> existing = draftDocumentRepository.findByRequirementIdOrderByCreatedAtAsc(req.getId());
        if (!existing.isEmpty()) {
            draftDocumentRepository.deleteAll(existing);
        }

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

        String currency = str(cap, "currency", "SGD");
        String ordShares = str(cap, "ordinaryShares", str(cap, "shares", "1000"));
        String ordAmt = str(cap, "ordinaryAmount", str(cap, "amount", "1000"));

        Map<String, Object> firstDir = !directors.isEmpty() ? directors.get(0) : Collections.emptyMap();
        String firstDirName = str(firstDir, "fullName", str(firstDir, "name", "Director"));
        String firstDirId = str(firstDir, "idNumber", str(firstDir, "idNum", str(firstDir, "nric", "")));
        String firstDirAddr = str(firstDir, "residentialAddress", str(firstDir, "addr", str(firstDir, "address", regAddress)));
        String firstDirEmail = str(firstDir, "email", "");
        String firstDirPhone = str(firstDir, "mobile", str(firstDir, "phone", str(firstDir, "phoneRaw", "")));

        boolean hasNomineeDir = Boolean.TRUE.equals(data.get("needNomineeDirector"))
                || Boolean.TRUE.equals(data.get("appointNomineeDirector"))
                || directors.stream().anyMatch(d -> Boolean.TRUE.equals(d.get("isNominee"))
                || "globalisor".equalsIgnoreCase(str(d, "source", ""))
                || "corporate_secretary".equalsIgnoreCase(str(d, "source", "")));

        List<DraftDocument> generated = new ArrayList<>();

        // 1. Form 45 — Consent to Act as a Director (per director)
        for (int i = 0; i < directors.size(); i++) {
            Map<String, Object> dir = directors.get(i);
            String dName = str(dir, "fullName", str(dir, "name", "Director " + (i + 1)));
            String dAddr = str(dir, "residentialAddress", str(dir, "addr", str(dir, "address", "")));
            String dId = str(dir, "idNumber", str(dir, "idNum", str(dir, "nric", "")));
            String dNat = str(dir, "nationality", str(dir, "nation", ""));
            String dPhone = str(dir, "mobile", str(dir, "phone", str(dir, "phoneRaw", "")));
            boolean isNom = Boolean.TRUE.equals(dir.get("isNominee")) || "globalisor".equalsIgnoreCase(str(dir, "source", ""));

            Map<String, String> r = new LinkedHashMap<>();
            r.put("*** PTE. LTD.", companyName);
            r.put("*** Pte.. Ltd.", dName.isEmpty() ? companyName : dName);
            r.put("*** Pte. Ltd.", dName.isEmpty() ? companyName : dName);
            r.put("XXX PTE. LTD.", companyName);
            r.put("2020202020", "Pending Incorporation");
            r.put("Tangaturu Subramanian Annapoorana", dName);
            r.put("234 #02-494, Compassvale Walk, Sengkang, Singapore 540234", dAddr);
            r.put("S8061258C", dId);
            r.put("INDIAN", dNat);
            r.put("+65 81753514", dPhone);
            r.put("Date:", "Date: " + today);
            if (!isNom) {
                r.put("√  I am a Nominee Director and my nominator is", "☐  I am a Nominee Director and my nominator is");
                r.put("I am not holding this directorship in any nominee capacity", "√  I am not holding this directorship in any nominee capacity");
            }

            generated.add(createFromDocxTemplate(req, appRef, companyName, "FORM_45",
                    "1. Form 45 — Consent to Act as Director (" + dName + ")",
                    dName, "Director", createdBy,
                    "templates/1.Form 45 -Consent to Act as a Director (revised).docx",
                    "Form_45_" + safeFile(dName) + ".docx", r, true));
        }

        // 2. Form 24 — Return of Allotment of Shares
        Map<String, Object> firstSh = !shareholders.isEmpty() ? shareholders.get(0) : Collections.emptyMap();
        String sh1Name = str(firstSh, "fullName", str(firstSh, "companyName", str(firstSh, "name", firstDirName)));
        String sh1Addr = str(firstSh, "residentialAddress", str(firstSh, "registeredAddress", str(firstSh, "addr", regAddress)));
        String sh1Id = str(firstSh, "idNumber", str(firstSh, "uen", str(firstSh, "idNum", firstDirId)));
        String sh1Nat = str(firstSh, "nationality", str(firstSh, "countryOfIncorporation", "Singapore"));
        Map<String, String> r24 = new LinkedHashMap<>();
        r24.put("*** PTE. LTD.", companyName);
        r24.put("*** Pte. Ltd.", companyName);
        r24.put("5,000", ordShares);
        r24.put("SGD 5,000", currency + " " + ordAmt);
        r24.put("SGD", currency);
        r24.put("BETTAMAX PTE. LTD.", sh1Name);
        r24.put("10 Anson Road , #16-04, International Plaza,Singapore 079903", sh1Addr);
        r24.put("202519745Z", sh1Id);
        r24.put("Singapore", sh1Nat);
        r24.put("#16-04 International Plaza, 10 Anson Road, Singapore – 079903.", regAddress);
        r24.put("<Director Name>", firstDirName);
        r24.put("Dated:", "Dated: " + today);
        generated.add(createFromDocxTemplate(req, appRef, companyName, "FORM_24",
                "2. Form 24 — Return of Allotment of Shares",
                firstDirName, "Director", createdBy,
                "templates/2.Form 24- share holder details (not mandatory).docx",
                "Form_24_" + safeFile(companyName) + ".docx", r24, false));

        // 3. Form 44 — Notice of Situation of Registered Office
        Map<String, String> r44 = new LinkedHashMap<>();
        r44.put("*** PTE. LTD.", companyName);
        r44.put("<UEN>", "Pending Incorporation");
        r44.put("#16-04, International Plaza, 10 Anson Road, Singapore – 079903.", regAddress);
        r44.put("<Director Name>", firstDirName);
        r44.put("Dated this:", "Dated this: " + today);
        generated.add(createFromDocxTemplate(req, appRef, companyName, "FORM_44",
                "3. Form 44 — Registered Office Address",
                firstDirName, "Director", createdBy,
                "templates/3.Form 44-Registered Office address (not mandatory).docx",
                "Form_44_" + safeFile(companyName) + ".docx", r44, false));

        // 4a / 4b + 5 + ND Agreement depending on Nominee Director
        if (hasNomineeDir) {
            Map<String, String> r4a = new LinkedHashMap<>();
            r4a.put("<Nominee Director Name>", firstDirName);
            r4a.put("<Address >", regAddress);
            r4a.put("<Company Name >", companyName);
            r4a.put("<Company Name>", companyName);
            r4a.put("Nominee Director Name", firstDirName);
            r4a.put("Nominator Name", sh1Name);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "NOMINEE_DIRECTOR_LETTER",
                    "4a. Nominee Director Letter",
                    firstDirName, "Nominee Director", createdBy,
                    "templates/4a.Nominee Director Letter (revised).docx",
                    "Nominee_Director_Letter_" + safeFile(companyName) + ".docx", r4a, false));

            Map<String, String> r5 = new LinkedHashMap<>();
            r5.put("*** PTE. LTD.", companyName);
            r5.put("BANZOTA PTE. LTD.", companyName);
            r5.put("Director name", firstDirName);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "LETTER_OF_INDEMNITY",
                    "5. Indemnity for Nominee Director",
                    firstDirName, "Director / Client", createdBy,
                    "templates/5.Indemnity for Director-if we have ND.docx",
                    "Indemnity_Nominee_Director_" + safeFile(companyName) + ".docx", r5, false));

            Map<String, String> rNdAgr = new LinkedHashMap<>();
            rNdAgr.put("STAR ENERGY GLOBAL PTE. LTD.", companyName);
            rNdAgr.put("Dear Piyush", "Dear " + firstDirName);
            rNdAgr.put("Date", "Date: " + today);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "NOMINEE_DIRECTOR_AGREEMENT",
                    "Nominee Director Agreement",
                    firstDirName, "Director / Client", createdBy,
                    "templates/Star Energy Global - Nominee Director Agreement - changes highlighted.docx",
                    "Nominee_Director_Agreement_" + safeFile(companyName) + ".docx", rNdAgr, false));
        } else {
            Map<String, String> r4b = new LinkedHashMap<>();
            r4b.put("<Company Name>", companyName);
            r4b.put("<Company address>", regAddress);
            r4b.put("<Director Name >", firstDirName);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "REGISTER_NOMINEE_DIRECTOR",
                    "4b. Register of Nominee Director (No ND)",
                    firstDirName, "Director", createdBy,
                    "templates/4b.Register of Nominee Director-No Nominee Director.docx",
                    "Register_Nominee_Director_" + safeFile(companyName) + ".docx", r4b, false));
        }

        // 6. Certificate of Corporate Representative (per Corporate Shareholder)
        for (Map<String, Object> sh : shareholders) {
            if ("corporate".equalsIgnoreCase(str(sh, "type", ""))) {
                String corpName = str(sh, "companyName", str(sh, "name", "Corporate Shareholder"));
                String corpUen = str(sh, "uen", str(sh, "idNum", str(sh, "regNum", "")));
                String repName = str(sh, "repName", str(sh, "representativeName", firstDirName));
                Map<String, String> r6 = new LinkedHashMap<>();
                r6.put("BETTAMAX PTE. LTD.", corpName);
                r6.put("202519745Z", corpUen);
                r6.put("NAME OF HOLDING COMPANY", corpName);
                r6.put("NAME OF REPRESENTATIVE", repName);
                r6.put("NAME OF SINGAPORE COMPANY", companyName);
                r6.put("Dated this:", "Dated this: " + today);
                generated.add(createFromDocxTemplate(req, appRef, companyName, "CORP_REP_CERT",
                        "6. Certificate of Corporate Representative (" + corpName + ")",
                        corpName, "Corporate Shareholder", createdBy,
                        "templates/6.Certificate of Corporate Representative-corparate share holder revised).docx",
                        "Corp_Rep_Cert_" + safeFile(corpName) + ".docx", r6, false));
            }
        }

        // 7. Consent to Act as DPO
        Map<String, String> r7 = new LinkedHashMap<>();
        r7.put("NAME OF DPO", firstDirName);
        r7.put("<Number>", firstDirId);
        r7.put("<Address>", firstDirAddr);
        r7.put("SG COMPANY NAME Pte. Ltd.", companyName);
        r7.put("<UEN>", "Pending Incorporation");
        r7.put("<Effective Date>", "Date of Incorporation");
        r7.put("<Email Address>", firstDirEmail);
        r7.put("<Contact Number>", firstDirPhone);
        r7.put("<Director name >", firstDirName);
        r7.put("Date :<add the date >", "Date : " + today);
        generated.add(createFromDocxTemplate(req, appRef, companyName, "DPO_CONSENT",
                "7. Consent to Act as DPO",
                firstDirName, "DPO / Director", createdBy,
                "templates/7.Consent to Act as DPO (not required).docx",
                "Consent_DPO_" + safeFile(companyName) + ".docx", r7, false));

        // 8. First Board Meeting Resolution
        Map<String, String> r8 = new LinkedHashMap<>();
        r8.put("<Director Name >", firstDirName);
        r8.put("<Director Name>", firstDirName);
        r8.put("Secretary Name", "Piyush Kumar Chaplot");
        r8.put("BETTAMAX PTE. LTD.", sh1Name);
        r8.put("5,000", ordShares);
        r8.put("#16-04 International Plaza, 10 Anson Road, Singapore – 079903.", regAddress);
        r8.put("<DD Month>", fyeDayMonth);
        r8.put("<date>", fyeDate);
        r8.put("<Name>", firstDirName);
        r8.put("United States Dollars (USD)", currency);
        r8.put("Date:", "Date: " + today);
        generated.add(createFromDocxTemplate(req, appRef, companyName, "DIRECTORS_RESOLUTION",
                "8. First Board Meeting Resolution",
                firstDirName, "Board of Directors", createdBy,
                "templates/8.First Board Meeting Resolution.docx",
                "First_Board_Resolution_" + safeFile(companyName) + ".docx", r8, false));

        // 9 / 9b. RONS (per Shareholder) & 10 / 10b. RORC (per >=25% Shareholder)
        for (int i = 0; i < shareholders.size(); i++) {
            Map<String, Object> sh = shareholders.get(i);
            boolean isCorp = "corporate".equalsIgnoreCase(str(sh, "type", ""));
            String sName = str(sh, "fullName", str(sh, "companyName", str(sh, "name", "Shareholder " + (i + 1))));
            String sAddr = str(sh, "residentialAddress", str(sh, "registeredAddress", str(sh, "addr", regAddress)));
            String sId = str(sh, "idNumber", str(sh, "uen", str(sh, "idNum", "")));
            String sNat = str(sh, "nationality", str(sh, "countryOfIncorporation", "Singapore"));
            String sDob = str(sh, "dateOfBirth", str(sh, "dob", ""));

            if (isCorp) {
                Map<String, String> r9 = new LinkedHashMap<>();
                r9.put("*** PTE. LTD.", companyName);
                r9.put("#16-04, International Plaza,", regAddress);
                r9.put("<Corporate Share holder Name >", sName);
                r9.put("Date:", "Date: " + today);
                generated.add(createFromDocxTemplate(req, appRef, companyName, "RONS_CORPORATE",
                        "9. RONS Declaration — " + sName,
                        sName, "Corporate Shareholder", createdBy,
                        "templates/9.RONS-Corporate.docx",
                        "RONS_Corporate_" + safeFile(sName) + ".docx", r9, false));

                Map<String, String> r10 = new LinkedHashMap<>();
                r10.put("<Corporare Share holder -company Name>", sName);
                r10.put("*** PTE. LTD.", companyName);
                r10.put("Date of notice:", "Date of notice: " + today);
                generated.add(createFromDocxTemplate(req, appRef, companyName, "RORC_CORPORATE",
                        "10. RORC Notice — " + sName,
                        sName, "Corporate Controller", createdBy,
                        "templates/10.RORC-Corporate.docx",
                        "RORC_Corporate_" + safeFile(sName) + ".docx", r10, false));
            } else {
                Map<String, String> r9b = new LinkedHashMap<>();
                r9b.put("*** PTE. LTD.", companyName);
                r9b.put("<address>", sAddr);
                r9b.put("<Individual Name >", sName);
                r9b.put("Date:", "Date: " + today);
                generated.add(createFromDocxTemplate(req, appRef, companyName, "RONS_INDIVIDUAL",
                        "9b. RONS Declaration — " + sName,
                        sName, "Individual Shareholder", createdBy,
                        "templates/9b.RONS - Individual.docx",
                        "RONS_Individual_" + safeFile(sName) + ".docx", r9b, false));

                Map<String, String> r10b = new LinkedHashMap<>();
                r10b.put("<Share holder Name >", sName);
                r10b.put("*** PTE. LTD.", companyName);
                r10b.put("***  PTE. LTD.", companyName);
                r10b.put("JAIN SUMIT", sName);
                r10b.put("193 MEYER ROAD #10-08 SINGAPORE 437981.", sAddr);
                r10b.put("Indian", sNat);
                r10b.put("M4223968W", sId);
                r10b.put("02/02/1974", sDob);
                r10b.put("Date of notice:", "Date of notice: " + today);
                generated.add(createFromDocxTemplate(req, appRef, companyName, "RORC_INDIVIDUAL",
                        "10b. RORC Notice — " + sName,
                        sName, "Individual Controller", createdBy,
                        "templates/10b.RORC -Individual.docx",
                        "RORC_Individual_" + safeFile(sName) + ".docx", r10b, false));
            }
        }

        // 12. Form 45B — Consent to Act as Secretary (internal records)
        Map<String, String> r12 = new LinkedHashMap<>();
        r12.put("Name of company:", "Name of company: " + companyName);
        r12.put("with effect from.", "with effect from " + today + ".");
        generated.add(createFromDocxTemplate(req, appRef, companyName, "FORM_45B",
                "12. Form 45B — Consent to Act as Secretary",
                "Piyush Kumar Chaplot", "Company Secretary", createdBy,
                "templates/12-Form 45B_Piyush-internal records.docx",
                "Form_45B_" + safeFile(companyName) + ".docx", r12, false));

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
        doc.setEdited(true);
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

        Set<String> selectedIds = null;
        if (body != null && body.containsKey("documentIds")) {
            Object rawIds = body.get("documentIds");
            selectedIds = new HashSet<>();
            if (rawIds instanceof Collection<?> col) {
                for (Object item : col) {
                    if (item != null) selectedIds.add(String.valueOf(item));
                }
            }
            if (selectedIds.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Please select at least one document to send."));
            }
        }

        long now = System.currentTimeMillis();
        List<DraftDocument> sentDocs = new ArrayList<>();
        for (DraftDocument doc : docs) {
            if (!"DRAFT".equals(doc.getStatus())) continue;
            if (selectedIds != null && !selectedIds.contains(doc.getId())) continue;
            doc.setStatus("SENT_FOR_SIGNATURE");
            doc.setSentAt(now);
            doc.setUpdatedAt(now);
            draftDocumentRepository.save(doc);
            sentDocs.add(doc);
        }

        if (sentDocs.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "No eligible draft documents matched your selection."));
        }

        Map<String, Object> emailResult = notifyAndEmailClientForDrafts(req, sentDocs, false);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("sentCount", sentDocs.size());
        response.put("emailDispatched", emailResult.get("emailDispatched"));
        response.put("recipientEmail", emailResult.get("recipientEmail"));
        response.put("documents", draftDocumentRepository.findByRequirementIdOrderByCreatedAtAsc(id));
        return ResponseEntity.ok(response);
    }

    @PostMapping({"/admin/applications/{id}/draft-documents/retrigger-email", "/applications/{id}/draft-documents/retrigger-email"})
    public ResponseEntity<?> retriggerDraftEmail(@PathVariable String id) {
        Optional<Requirement> reqOpt = requirementRepository.findById(id);
        if (reqOpt.isEmpty()) return ResponseEntity.notFound().build();
        Requirement req = reqOpt.get();

        List<DraftDocument> docs = draftDocumentRepository.findByRequirementIdOrderByCreatedAtAsc(id);
        List<DraftDocument> awaitingDocs = new ArrayList<>();
        for (DraftDocument d : docs) {
            if ("SENT_FOR_SIGNATURE".equals(d.getStatus())) {
                awaitingDocs.add(d);
            }
        }
        if (awaitingDocs.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "No documents are currently awaiting client signature. Send at least one document first."));
        }

        Map<String, Object> emailResult = notifyAndEmailClientForDrafts(req, awaitingDocs, true);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("documentCount", awaitingDocs.size());
        response.put("emailDispatched", emailResult.get("emailDispatched"));
        response.put("recipientEmail", emailResult.get("recipientEmail"));
        return ResponseEntity.ok(response);
    }

    private Map<String, Object> notifyAndEmailClientForDrafts(Requirement req, List<DraftDocument> targetDocs, boolean isReminder) {
        int count = targetDocs.size();
        if (req.getUserId() != null) {
            try {
                notificationService.sendNotification(
                        req.getUserId(),
                        isReminder ? "Reminder: Incorporation Documents Ready for Signature" : "Incorporation Documents Ready for Signature",
                        count + " statutory incorporation document(s) are awaiting your review and e-signature in the Client Portal.",
                        "documents",
                        req.getId(),
                        "Action Required"
                );
            } catch (Exception ignored) {}
        }

        String recipientEmail = "";
        String clientName = "";
        Map<String, Object> data = req.getData();
        if (data != null) {
            Object contactObj = data.get("contact") instanceof Map ? data.get("contact") : data.get("applicant");
            if (contactObj instanceof Map<?, ?> cm) {
                Object em = cm.get("email");
                Object fn = cm.get("firstName");
                Object ln = cm.get("lastName");
                Object nm = cm.get("name");
                if (em != null) recipientEmail = String.valueOf(em).trim();
                clientName = ((fn != null ? String.valueOf(fn) : "") + " " + (ln != null ? String.valueOf(ln) : "")).trim();
                if (clientName.isEmpty() && nm != null) clientName = String.valueOf(nm).trim();
            }
            if (recipientEmail.isEmpty() && data.get("email") != null) {
                recipientEmail = String.valueOf(data.get("email")).trim();
            }
        }
        if ((recipientEmail.isEmpty() || clientName.isEmpty()) && req.getUserId() != null) {
            Optional<User> uOpt = userRepository.findById(req.getUserId());
            if (uOpt.isPresent()) {
                User u = uOpt.get();
                if (recipientEmail.isEmpty() && u.getEmail() != null) recipientEmail = u.getEmail();
                if (clientName.isEmpty()) {
                    clientName = ((u.getFirstName() != null ? u.getFirstName() : "") + " " + (u.getLastName() != null ? u.getLastName() : "")).trim();
                }
            }
        }

        String companyName = targetDocs.get(0).getCompanyName();
        String appRef = req.getApplicationReferenceNo() != null ? req.getApplicationReferenceNo() : targetDocs.get(0).getApplicationRef();
        List<String> titles = new ArrayList<>();
        for (DraftDocument d : targetDocs) titles.add(d.getTitle());

        boolean emailDispatched = false;
        if (!recipientEmail.isEmpty()) {
            try {
                emailDispatched = emailService.sendDraftDocumentsSignatureEmail(
                        recipientEmail,
                        clientName,
                        companyName,
                        appRef,
                        titles,
                        req.getTenantId()
                );
            } catch (Exception ignored) {}
        }
        return Map.of("emailDispatched", emailDispatched, "recipientEmail", recipientEmail);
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

    @GetMapping("/draft-documents/{docId}/download")
    public ResponseEntity<byte[]> downloadDraftDocx(@PathVariable String docId) {
        Optional<DraftDocument> opt = draftDocumentRepository.findById(docId);
        if (opt.isEmpty() || opt.get().getDocxBase64() == null || opt.get().getDocxBase64().isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        DraftDocument doc = opt.get();
        byte[] bytes = Base64.getDecoder().decode(doc.getDocxBase64());
        String fname = doc.getFileName() != null ? doc.getFileName() : "document.docx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fname + "\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                .body(bytes);
    }

    private DraftDocument createFromDocxTemplate(
            Requirement req, String appRef, String companyName, String templateKey,
            String title, String signerName, String signerRole, String createdBy,
            String resourcePath, String outputFileName, Map<String, String> replacements, boolean isForm45Header
    ) {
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
        d.setFileName(outputFileName);
        d.setStatus("DRAFT");
        d.setCreatedBy(createdBy);

        try {
            ClassPathResource res = new ClassPathResource(resourcePath);
            if (res.exists()) {
                ByteArrayOutputStream outBaos = new ByteArrayOutputStream();
                byte[] filledDocXml = null;
                try (InputStream is = res.getInputStream();
                     ZipInputStream zis = new ZipInputStream(is);
                     ZipOutputStream zos = new ZipOutputStream(outBaos)) {
                    ZipEntry entry;
                    while ((entry = zis.getNextEntry()) != null) {
                        byte[] entryBytes = zis.readAllBytes();
                        if ("word/document.xml".equals(entry.getName())) {
                            entryBytes = replacePlaceholdersInDocumentXml(entryBytes, replacements);
                            filledDocXml = entryBytes;
                        }
                        zos.putNextEntry(new ZipEntry(entry.getName()));
                        zos.write(entryBytes);
                        zos.closeEntry();
                        zis.closeEntry();
                    }
                }
                d.setDocxBase64(Base64.getEncoder().encodeToString(outBaos.toByteArray()));
                if (filledDocXml != null) {
                    d.setHtmlContent(renderDocumentXmlToHtml(filledDocXml, isForm45Header));
                }
            }
        } catch (Exception e) {
            System.err.println("[DOCX Template] Error processing " + resourcePath + ": " + e.getMessage());
        }
        return d;
    }

    private byte[] replacePlaceholdersInDocumentXml(byte[] xmlBytes, Map<String, String> replacements) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document doc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes));

        NodeList paragraphs = doc.getElementsByTagNameNS(W_NS, "p");
        for (int i = 0; i < paragraphs.getLength(); i++) {
            Element p = (Element) paragraphs.item(i);
            NodeList tNodes = p.getElementsByTagNameNS(W_NS, "t");
            if (tNodes.getLength() == 0) continue;

            StringBuilder full = new StringBuilder();
            for (int j = 0; j < tNodes.getLength(); j++) {
                full.append(tNodes.item(j).getTextContent());
            }
            String original = full.toString();
            String updated = original;
            for (Map.Entry<String, String> e : replacements.entrySet()) {
                if (updated.contains(e.getKey())) {
                    updated = updated.replace(e.getKey(), e.getValue() != null ? e.getValue() : "");
                }
            }
            if (!updated.equals(original)) {
                Element firstT = (Element) tNodes.item(0);
                firstT.setAttribute("xml:space", "preserve");
                firstT.setTextContent(updated);
                for (int j = 1; j < tNodes.getLength(); j++) {
                    tNodes.item(j).setTextContent("");
                }
            }
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        TransformerFactory.newInstance().newTransformer().transform(new DOMSource(doc), new StreamResult(baos));
        return baos.toByteArray();
    }

    private String renderDocumentXmlToHtml(byte[] xmlBytes, boolean isForm45Header) {
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            Document doc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes));

            NodeList bodyList = doc.getElementsByTagNameNS(W_NS, "body");
            if (bodyList.getLength() == 0) return "";
            Element body = (Element) bodyList.item(0);

            StringBuilder html = new StringBuilder();
            html.append("<div style=\"font-family:'Times New Roman',Georgia,serif;color:#0f172a;line-height:1.55;font-size:13px;\">");

            if (isForm45Header) {
                html.append("<div style=\"display:flex;justify-content:center;align-items:stretch;gap:24px;margin-bottom:18px;\">")
                        .append("<div style=\"border:1px solid #0f172a;padding:12px 26px;text-align:center;flex:1;max-width:440px;\">")
                        .append("<div style=\"font-weight:bold;\">THE COMPANIES ACT<br/>(CHAPTER 50)<br/>SECTION 173C(<em>a</em>)</div>")
                        .append("<div style=\"font-weight:bold;margin-top:10px;\">CONSENT TO ACT AS DIRECTOR<br/>AND STATEMENT OF NON<br/>DISQUALIFICATION TO ACT AS<br/>DIRECTOR</div>")
                        .append("</div>")
                        .append("<div style=\"border:1px solid #0f172a;padding:16px 24px;text-align:center;display:flex;flex-direction:column;justify-content:center;min-width:105px;\">")
                        .append("<div style=\"font-size:13px;\">FORM</div><div style=\"font-size:24px;font-weight:bold;margin-top:4px;\">45</div>")
                        .append("</div></div>");
            }

            NodeList children = body.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node node = children.item(i);
                if (node.getNodeType() != Node.ELEMENT_NODE) continue;
                Element el = (Element) node;
                String local = el.getLocalName();
                if ("p".equals(local)) {
                    String pHtml = renderParagraphHtml(el);
                    if (isForm45Header && i < 3 && pHtml.contains("CONSENT TO ACT AS DIRECTOR")) continue;
                    if (!pHtml.isEmpty()) html.append(pHtml);
                } else if ("tbl".equals(local)) {
                    html.append(renderTableHtml(el));
                }
            }

            html.append("</div>");
            return html.toString();
        } catch (Exception e) {
            return "<p>Preview unavailable.</p>";
        }
    }

    private String renderParagraphHtml(Element p) {
        NodeList tNodes = p.getElementsByTagNameNS(W_NS, "t");
        StringBuilder text = new StringBuilder();
        for (int j = 0; j < tNodes.getLength(); j++) {
            text.append(tNodes.item(j).getTextContent());
        }
        String raw = text.toString().trim();
        if (raw.isEmpty()) return "";

        String align = "left";
        NodeList jcNodes = p.getElementsByTagNameNS(W_NS, "jc");
        if (jcNodes.getLength() > 0) {
            String val = ((Element) jcNodes.item(0)).getAttributeNS(W_NS, "val");
            if ("center".equals(val) || "right".equals(val)) align = val;
        }
        boolean isBold = p.getElementsByTagNameNS(W_NS, "b").getLength() > 0;
        String style = "margin:6px 0;text-align:" + align + ";" + (isBold ? "font-weight:bold;" : "");
        return "<p style=\"" + style + "\">" + esc(raw) + "</p>";
    }

    private String renderTableHtml(Element tbl) {
        StringBuilder sb = new StringBuilder("<table style=\"width:100%;border-collapse:collapse;margin:12px 0;font-size:12.5px;\">");
        NodeList rows = tbl.getElementsByTagNameNS(W_NS, "tr");
        for (int r = 0; r < rows.getLength(); r++) {
            Element tr = (Element) rows.item(r);
            sb.append("<tr>");
            NodeList cells = tr.getElementsByTagNameNS(W_NS, "tc");
            for (int c = 0; c < cells.getLength(); c++) {
                Element tc = (Element) cells.item(c);
                NodeList ps = tc.getElementsByTagNameNS(W_NS, "p");
                StringBuilder cellHtml = new StringBuilder();
                for (int pi = 0; pi < ps.getLength(); pi++) {
                    String ph = renderParagraphHtml((Element) ps.item(pi));
                    if (!ph.isEmpty()) cellHtml.append(ph);
                }
                sb.append("<td style=\"border:1px solid #cbd5e1;padding:6px 8px;vertical-align:top;\">")
                  .append(cellHtml.length() > 0 ? cellHtml : "&nbsp;")
                  .append("</td>");
            }
            sb.append("</tr>");
        }
        sb.append("</table>");
        return sb.toString();
    }

    private String safeFile(String s) {
        return (s == null ? "doc" : s).replaceAll("[^a-zA-Z0-9_-]+", "_");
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
}
