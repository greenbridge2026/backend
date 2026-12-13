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
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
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

    @GetMapping({"/admin/applications/{id}/nominee-director", "/applications/{id}/nominee-director"})
    public ResponseEntity<?> getApplicationNomineeDirector(@PathVariable String id) {
        Optional<Requirement> reqOpt = requirementRepository.findById(id);
        if (reqOpt.isEmpty()) return ResponseEntity.notFound().build();
        Map<String, Object> data = reqOpt.get().getData();
        Object nd = data != null ? data.get("nomineeDirector") : null;
        return ResponseEntity.ok(nd instanceof Map ? nd : Collections.emptyMap());
    }

    @PostMapping({"/admin/applications/{id}/nominee-director", "/applications/{id}/nominee-director"})
    public ResponseEntity<?> saveApplicationNomineeDirector(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Optional<Requirement> reqOpt = requirementRepository.findById(id);
        if (reqOpt.isEmpty()) return ResponseEntity.notFound().build();
        Requirement req = reqOpt.get();
        Map<String, Object> data = req.getData() != null ? new HashMap<>(req.getData()) : new HashMap<>();
        Map<String, Object> nd = new LinkedHashMap<>();
        nd.put("staffId", str(body, "staffId", ""));
        nd.put("name", str(body, "name", ""));
        nd.put("idNumber", str(body, "idNumber", ""));
        nd.put("nationality", str(body, "nationality", "SINGAPOREAN"));
        nd.put("residentialAddress", str(body, "residentialAddress", ""));
        nd.put("email", str(body, "email", ""));
        nd.put("phone", str(body, "phone", ""));
        data.put("nomineeDirector", nd);
        req.setData(data);
        requirementRepository.save(req);
        return ResponseEntity.ok(Map.of("success", true, "nomineeDirector", nd));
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
                || (data.get("nomineeDirector") instanceof Map<?, ?> ndMap && !str((Map<String, Object>) ndMap, "name", "").isEmpty())
                || directors.stream().anyMatch(d -> Boolean.TRUE.equals(d.get("isNominee"))
                || "globalisor".equalsIgnoreCase(str(d, "source", ""))
                || "corporate_secretary".equalsIgnoreCase(str(d, "source", "")));

        // Resolve Globalisor Nominee Director (from saved nomineeDirector, or ND in directors list, or default)
        Map<String, Object> ndData = data.get("nomineeDirector") instanceof Map ? (Map<String, Object>) data.get("nomineeDirector") : null;
        Map<String, Object> ndFromDirs = directors.stream()
                .filter(d -> Boolean.TRUE.equals(d.get("isNominee")) || "globalisor".equalsIgnoreCase(str(d, "source", "")) || "corporate_secretary".equalsIgnoreCase(str(d, "source", "")))
                .findFirst().orElse(null);
        String ndName = (ndData != null && !str(ndData, "name", "").isEmpty())
                ? str(ndData, "name", "")
                : (ndFromDirs != null ? str(ndFromDirs, "fullName", str(ndFromDirs, "name", "")) : "Piyush Kumar Chaplot");
        String ndId = (ndData != null && !str(ndData, "idNumber", "").isEmpty())
                ? str(ndData, "idNumber", "")
                : (ndFromDirs != null ? str(ndFromDirs, "idNumber", str(ndFromDirs, "idNum", "")) : "S7980739G");
        String ndAddr = (ndData != null && !str(ndData, "residentialAddress", "").isEmpty())
                ? str(ndData, "residentialAddress", "")
                : (ndFromDirs != null ? str(ndFromDirs, "residentialAddress", str(ndFromDirs, "addr", "")) : regAddress);
        String ndNat = (ndData != null && !str(ndData, "nationality", "").isEmpty())
                ? str(ndData, "nationality", "")
                : (ndFromDirs != null ? str(ndFromDirs, "nationality", "SINGAPOREAN") : "SINGAPOREAN");
        String ndEmail = (ndData != null && !str(ndData, "email", "").isEmpty())
                ? str(ndData, "email", "")
                : (ndFromDirs != null ? str(ndFromDirs, "email", "") : "info@smartcosec.com");
        String ndPhone = (ndData != null && !str(ndData, "phone", "").isEmpty())
                ? str(ndData, "phone", "")
                : (ndFromDirs != null ? str(ndFromDirs, "mobile", str(ndFromDirs, "phone", "")) : "");

        List<DraftDocument> generated = new ArrayList<>();

        String secondDirName = directors.size() > 1
                ? str(directors.get(1), "fullName", str(directors.get(1), "name", ""))
                : (hasNomineeDir && !ndName.equalsIgnoreCase(firstDirName) ? ndName : "");
        String secondDirId = directors.size() > 1
                ? str(directors.get(1), "idNumber", str(directors.get(1), "idNum", ""))
                : (hasNomineeDir && !ndName.equalsIgnoreCase(firstDirName) ? ndId : "");

        Map<String, Object> firstShGlobal = !shareholders.isEmpty() ? shareholders.get(0) : Collections.emptyMap();
        String sh1NameGlobal = str(firstShGlobal, "fullName", str(firstShGlobal, "companyName", str(firstShGlobal, "name", firstDirName)));

        List<String> allShNameList = new ArrayList<>();
        List<String> allShAddrList = new ArrayList<>();
        StringBuilder allShSummaryBuilder = new StringBuilder();
        double totalSharesCalc = 0;
        for (Map<String, Object> sh : shareholders) {
            try { totalSharesCalc += Double.parseDouble(str(sh, "shares", str(sh, "numberOfShares", "0")).replaceAll("[^0-9.]", "")); } catch (Exception ignored) {}
        }
        if (totalSharesCalc <= 0) {
            try { totalSharesCalc = Double.parseDouble(ordShares.replaceAll("[^0-9.]", "")); } catch (Exception ignored) { totalSharesCalc = 1000; }
        }
        for (Map<String, Object> sh : shareholders) {
            String sn = str(sh, "fullName", str(sh, "companyName", str(sh, "name", "")));
            String sa = str(sh, "residentialAddress", str(sh, "registeredAddress", str(sh, "addr", regAddress)));
            String sShares = str(sh, "shares", str(sh, "numberOfShares", ordShares));
            if (!sn.isEmpty()) allShNameList.add(sn);
            if (!sa.isEmpty()) allShAddrList.add(sa);
            if (!sn.isEmpty()) {
                if (allShSummaryBuilder.length() > 0) allShSummaryBuilder.append(" | ");
                allShSummaryBuilder.append(sn).append(" (").append(sShares).append(" ").append(currency).append(" shares)");
            }
        }
        String allShNames = !allShNameList.isEmpty() ? String.join(", ", allShNameList) : sh1NameGlobal;
        String allShAddrs = !allShAddrList.isEmpty() ? String.join("; ", allShAddrList) : regAddress;

        // 1. Form 45 — Consent to Act as a Director (per director: Standard / ND / EP holder)
        List<Map<String, Object>> form45Dirs = new ArrayList<>(directors);
        if (hasNomineeDir && ndFromDirs == null && !ndName.isEmpty()) {
            Map<String, Object> ndEntry = new LinkedHashMap<>();
            ndEntry.put("fullName", ndName);
            ndEntry.put("idNumber", ndId);
            ndEntry.put("residentialAddress", ndAddr);
            ndEntry.put("nationality", ndNat);
            ndEntry.put("email", ndEmail);
            ndEntry.put("mobile", ndPhone);
            ndEntry.put("isNominee", true);
            form45Dirs.add(ndEntry);
        }
        for (int i = 0; i < form45Dirs.size(); i++) {
            Map<String, Object> dir = form45Dirs.get(i);
            String dName = str(dir, "fullName", str(dir, "name", "Director " + (i + 1)));
            String dAddr = str(dir, "residentialAddress", str(dir, "addr", str(dir, "address", "")));
            String dId = str(dir, "idNumber", str(dir, "idNum", str(dir, "nric", "")));
            String dNat = str(dir, "nationality", str(dir, "nation", "SINGAPOREAN"));
            String dPhone = str(dir, "mobile", str(dir, "phone", str(dir, "phoneRaw", "")));
            String dIdType = str(dir, "idType", str(dir, "passType", "")).toLowerCase();
            boolean isNom = Boolean.TRUE.equals(dir.get("isNominee")) || "globalisor".equalsIgnoreCase(str(dir, "source", ""));
            boolean isEp = !isNom && (dIdType.contains("ep") || dIdType.contains("employment pass"));
            boolean isPassport = dIdType.contains("passport") || (!dIdType.contains("nric") && !dIdType.contains("fin") && dId.length() > 0 && !dId.matches("^[STFGMstfgm]\\d{7}[A-Za-z]$"));

            String form45Template = isNom
                    ? "templates/1b.Form 45 -Consent to Act as a Director - ND.docx"
                    : (isEp ? "templates/1c.Form 45 -Consent to Act as a Director- EP holder.docx"
                            : "templates/1a.Form 45 -Consent to Act as a Director.docx");

            Map<String, String> r = new LinkedHashMap<>();
            r.put("Name of Company  :", "Name of Company  : " + companyName);
            r.put("Name of Company :", "Name of Company : " + companyName);
            r.put("Name of Company:", "Name of Company: " + companyName);
            r.put("Company No  :", "Company No  : Pending Incorporation");
            r.put("Company No            :", "Company No            : Pending Incorporation");
            r.put("Company No:", "Company No: Pending Incorporation");
            r.put("Director Declaration Form XXX PTE. LTD.", "Director Declaration Form " + companyName);
            r.put("Director Declaration Form  PTE. LTD.", "Director Declaration Form " + companyName);
            r.put("XXX PTE. LTD.", companyName);
            r.put("name of director", dName);
            r.put("Name of director", dName);
            r.put("name of nominator", isNom ? allShNames : sh1NameGlobal);
            r.put("NRIC NO: ……………………………………….", "NRIC / Passport NO: " + dId);
            r.put("Name: ", "Name: " + dName);
            r.put("Name:", "Name: " + dName);
            r.put("Residential Address:", "Residential Address: " + dAddr);
            r.put("Contact Address:", "Contact Address: " + regAddress);
            if (isPassport) {
                r.put("*NRIC No / Passport No", "Passport No: " + dId);
                r.put("/ FIN", "");
            } else {
                r.put("*NRIC No / Passport No", "NRIC / FIN No: " + dId);
                r.put("/ FIN", "");
            }
            r.put(":Nationality:", "Nationality: " + dNat);
            r.put("Nationality:", "Nationality: " + dNat);
            r.put("Contact number:", "Contact number: " + dPhone);
            r.put("Contact No:", "Contact No: " + dPhone);
            r.put("*(ii) the above statements were interpreted to me in", "*(ii) [Struck off — Not Applicable]");
            r.put("☒ I am not holding this directorship in any nominee capacity", isNom ? "☐ I am not holding this directorship in any nominee capacity" : "☒ I am not holding this directorship in any nominee capacity");
            r.put("☐ I am a Nominee Director and my nominator is __________________", isNom ? ("☒ I am a Nominee Director and my nominator is " + allShNames) : "☐ [Struck off] I am a Nominee Director and my nominator is N/A");
            r.put("Date:", "Date: " + today);

            generated.add(createFromDocxTemplate(req, appRef, companyName, "FORM_45",
                    "1. Form 45 — Consent to Act as Director (" + dName + ")",
                    dName, isNom ? "Nominee Director" : "Director", createdBy,
                    form45Template,
                    "Form_45_" + safeFile(dName) + ".docx", r, true));
        }

        // 2. Constitution
        Map<String, Object> firstSh = !shareholders.isEmpty() ? shareholders.get(0) : Collections.emptyMap();
        String sh1Name = str(firstSh, "fullName", str(firstSh, "companyName", str(firstSh, "name", firstDirName)));
        String sh1Addr = str(firstSh, "residentialAddress", str(firstSh, "registeredAddress", str(firstSh, "addr", regAddress)));
        String sh1Id = str(firstSh, "idNumber", str(firstSh, "uen", str(firstSh, "idNum", firstDirId)));
        String sh1Email = str(firstSh, "email", firstDirEmail);
        String sh1Phone = str(firstSh, "mobile", str(firstSh, "phone", firstDirPhone));
        Map<String, String> rConst = new LinkedHashMap<>();
        rConst.put("Company name", companyName);
        rConst.put("The name of the company is .", "The name of the company is " + companyName + ".");
        rConst.put("is situated at .", "is situated at " + regAddress + ".");
        rConst.put("The share capital of the company is .", "The share capital of the company is " + currency + " " + ordAmt + " divided into " + ordShares + " ordinary shares.");
        rConst.put("Dated this", "Dated this " + today);
        rConst.put("[name(s)]", allShNames);
        rConst.put("[name]", allShNames);
        rConst.put("[address(es)]", allShAddrs);
        rConst.put("[address]", allShAddrs);
        rConst.put("[date]", today);
        rConst.put("Name of Shareholder", allShSummaryBuilder.length() > 0 ? allShSummaryBuilder.toString() : sh1Name);
        rConst.put("Number of Shares Allotted", ordShares + " Ordinary Shares (" + currency + " " + ordAmt + ")");
        generated.add(createFromDocxTemplate(req, appRef, companyName, "CONSTITUTION",
                "2. Constitution",
                allShNames, "Shareholders", createdBy,
                "templates/Constitution.docx",
                "Constitution_" + safeFile(companyName) + ".docx", rConst, false));

        // 3. Nominee Director Letters, Register, Agreement, Indemnity & Power of Attorney
        if (hasNomineeDir) {
            Map<String, String> rNdLet = new LinkedHashMap<>();
            rNdLet.put("Name of director", ndName);
            rNdLet.put("Res  address of director", ndAddr);
            rNdLet.put("Res address of director", ndAddr);
            rNdLet.put("Name of company", companyName);
            rNdLet.put("Reg ofc address of company", regAddress);
            rNdLet.put("Identification no:______", "Identification no: " + ndId);
            rNdLet.put("Full Name:", "Full Name: " + sh1Name);
            rNdLet.put("Residential Address:", "Residential Address: " + sh1Addr);
            rNdLet.put("Passport:", "Passport: " + sh1Id);
            rNdLet.put("Email:", "Email: " + sh1Email);
            rNdLet.put("Phone No:", "Phone No: " + sh1Phone);
            rNdLet.put("Date:", "Date: " + today);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "NOMINEE_DIRECTOR_LETTER",
                    "3a. Nominee Director Letter (ND)",
                    ndName, "Nominee Director", createdBy,
                    "templates/Nominee Director Letter (director is ND).docx",
                    "Nominee_Director_Letter_" + safeFile(companyName) + ".docx", rNdLet, false));

            Map<String, String> rRegNd = new LinkedHashMap<>();
            rRegNd.put("Name of Nominee director", ndName);
            rRegNd.put("Name of director", ndName);
            rRegNd.put("Full Name:", "Full Name: " + sh1Name);
            rRegNd.put("Residential Address:", "Residential Address: " + sh1Addr);
            rRegNd.put("Passport:", "Passport: " + sh1Id);
            rRegNd.put("Email:", "Email: " + sh1Email);
            rRegNd.put("Phone No:", "Phone No: " + sh1Phone);
            DraftDocument regNdDoc = createFromDocxTemplate(req, appRef, companyName, "REGISTER_NOMINEE_DIRECTOR",
                    "3b. Register of Nominee Director",
                    ndName, "Nominee Director", createdBy,
                    "templates/Register of Nominee Director.docx",
                    "Register_Nominee_Director_" + safeFile(companyName) + ".docx", rRegNd, false);
            regNdDoc.setHtmlContent("<div style=\"font-weight:bold;text-align:center;margin-bottom:10px;\">" + esc(companyName) + "<br/><span style=\"font-weight:normal;font-size:12px;\">UEN: Pending Incorporation</span></div>" + (regNdDoc.getHtmlContent() != null ? regNdDoc.getHtmlContent() : ""));
            generated.add(regNdDoc);

            Map<String, String> rNdAgr = new LinkedHashMap<>();
            rNdAgr.put("made on _____________", "made on " + today);
            rNdAgr.put("Name of company", companyName);
            rNdAgr.put("name of company", companyName);
            rNdAgr.put("reg ofc address of company", regAddress);
            rNdAgr.put("Name of director", ndName);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "NOMINEE_DIRECTOR_AGREEMENT",
                    "4. Nominee Director Agreement",
                    ndName, "Nominee Director / Client", createdBy,
                    "templates/Nominee Director Agreement.docx",
                    "Nominee_Director_Agreement_" + safeFile(companyName) + ".docx", rNdAgr, false));

            Map<String, String> rInd = new LinkedHashMap<>();
            rInd.put("Date: ______________", "Date: " + today);
            rInd.put("NAME OF THE COMPANY", companyName);
            rInd.put("Name of company", companyName);
            rInd.put("NAME OF COMPANY", companyName);
            rInd.put("Name: name of shareholderDesignation:", "Name: " + allShNames + "\nDesignation: Shareholder");
            rInd.put("name of shareholder", allShNames);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "LETTER_OF_INDEMNITY",
                    "5. Letter of Indemnity for ND",
                    allShNames, "Shareholder / Indemnifier", createdBy,
                    "templates/Letter of Indemnity for ND.docx",
                    "Letter_of_Indemnity_" + safeFile(companyName) + ".docx", rInd, false));
        } else {
            Map<String, String> rNonNd = new LinkedHashMap<>();
            rNonNd.put("Name of  the Local  director", firstDirName);
            rNonNd.put("Name of the Local director", firstDirName);
            rNonNd.put("address of  the Local  director", firstDirAddr);
            rNonNd.put("address of the Local director", firstDirAddr);
            rNonNd.put("Name of company", companyName);
            rNonNd.put("Reg istered office  address of company", regAddress);
            rNonNd.put("Registered office address of company", regAddress);
            rNonNd.put("Identification no:______", "Identification no: " + firstDirId);
            rNonNd.put("Date:", "Date: " + today);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "NOMINEE_DIRECTOR_LETTER",
                    "3a. Nominee Director Letter (Non-ND)",
                    firstDirName, "Director", createdBy,
                    "templates/Nominee Director Letter (director is NOT ND).docx",
                    "Director_Declaration_Non_ND_" + safeFile(companyName) + ".docx", rNonNd, false));

            Map<String, String> rNoNdReg = new LinkedHashMap<>();
            rNoNdReg.put("Name of director", firstDirName);
            DraftDocument noNdDoc = createFromDocxTemplate(req, appRef, companyName, "REGISTER_NOMINEE_DIRECTOR",
                    "3b. Register of Nominee Director (No ND)",
                    firstDirName, "Director", createdBy,
                    "templates/Register of Nominee Director - No ND.docx",
                    "Register_Nominee_Director_No_ND_" + safeFile(companyName) + ".docx", rNoNdReg, false);
            noNdDoc.setHtmlContent("<div style=\"font-weight:bold;text-align:center;margin-bottom:10px;\">" + esc(companyName) + "<br/><span style=\"font-weight:normal;font-size:12px;\">UEN: Pending Incorporation</span></div>" + (noNdDoc.getHtmlContent() != null ? noNdDoc.getHtmlContent() : ""));
            generated.add(noNdDoc);
        }

        // Power of Attorney
        Map<String, String> rPoa = new LinkedHashMap<>();
        rPoa.put("Name of company", companyName);
        rPoa.put("Name of director", firstDirName);
        rPoa.put("Date:", "Date: " + today);
        rPoa.put("Date: __________________________", "Date: " + today);
        DraftDocument poaDoc = createFromDocxTemplate(req, appRef, companyName, "POWER_OF_ATTORNEY",
                "6. Power of Attorney",
                allShNames, "Shareholders / Grantors", createdBy,
                "templates/Power of attorney.docx",
                "Power_of_Attorney_" + safeFile(companyName) + ".docx", rPoa, false);
        StringBuilder poaShRows = new StringBuilder();
        for (Map<String, Object> sh : shareholders) {
            String sn = str(sh, "fullName", str(sh, "companyName", str(sh, "name", "")));
            String sid = str(sh, "idNumber", str(sh, "uen", str(sh, "idNum", "")));
            poaShRows.append("<tr><td style=\"border:1px solid #cbd5e1;padding:6px 8px;\">").append(esc(sn))
                    .append("</td><td style=\"border:1px solid #cbd5e1;padding:6px 8px;\">").append(esc(sid))
                    .append("</td><td style=\"border:1px solid #cbd5e1;padding:6px 8px;\">___________________</td><td style=\"border:1px solid #cbd5e1;padding:6px 8px;\">").append(esc(today)).append("</td></tr>");
        }
        if (poaShRows.length() > 0 && poaDoc.getHtmlContent() != null) {
            poaDoc.setHtmlContent(poaDoc.getHtmlContent()
                    + "<div style=\"margin-top:14px;\"><div style=\"font-weight:bold;font-size:12px;\">Schedule A — Shareholders Execution</div>"
                    + "<table style=\"width:100%;border-collapse:collapse;margin-top:6px;font-size:12px;\"><tr><th style=\"border:1px solid #cbd5e1;padding:6px 8px;text-align:left;\">Shareholder Name</th><th style=\"border:1px solid #cbd5e1;padding:6px 8px;text-align:left;\">ID / Passport / UEN</th><th style=\"border:1px solid #cbd5e1;padding:6px 8px;text-align:left;\">Signature</th><th style=\"border:1px solid #cbd5e1;padding:6px 8px;text-align:left;\">Date</th></tr>"
                    + poaShRows + "</table></div>");
        }
        generated.add(poaDoc);

        // 7. Consent to Act as DPO
        Map<String, String> r7 = new LinkedHashMap<>();
        r7.put("Dear Sirs,Subject:", "Dear Sirs,\nSubject:");
        r7.put("NAME OF DPO", firstDirName);
        r7.put("NAME OF  DPO", firstDirName);
        r7.put("COMPANY NAME", companyName);
        r7.put("<Number>", firstDirId);
        r7.put("<Address>", firstDirAddr);
        r7.put("<Director name >", "Signature: ___________________________\n" + firstDirName);
        r7.put("Email:", "Email: " + firstDirEmail);
        r7.put("Contact Number:", "Contact Number: " + firstDirPhone);
        r7.put("Date :", "Date : " + today);
        generated.add(createFromDocxTemplate(req, appRef, companyName, "DPO_CONSENT",
                "7. Consent to Act as DPO",
                firstDirName, "DPO / Director", createdBy,
                "templates/Consent to Act as DPO.docx",
                "Consent_DPO_" + safeFile(companyName) + ".docx", r7, false));

        // 8. First Board Meeting Resolution
        Map<String, String> r8 = new LinkedHashMap<>();
        r8.put("Name of company", companyName);
        r8.put("Name of director", firstDirName);
        r8.put("Id of director", firstDirId);
        r8.put("Name of share holder", allShSummaryBuilder.length() > 0 ? allShSummaryBuilder.toString() : sh1Name);
        r8.put("No of Shares", ordShares + " (100%)");
        r8.put("denominated in ", "denominated in " + currency + " ");
        r8.put("THAT any two officers", "RESOLVED THAT any two officers");
        r8.put("Name of Director 1", firstDirName);
        r8.put("Name of Director 2", !secondDirName.isEmpty() ? secondDirName : "Piyush Kumar Chaplot (Company Secretary)");
        r8.put("RESOLVED THAT the registered office of the Company be at .", "RESOLVED THAT the registered office of the Company be at " + regAddress + ".");
        r8.put("Financial Year End of the Company be fixed as  in each year, with the first financial year ending on .", "Financial Year End of the Company be fixed as " + fyeDayMonth + " in each year, with the first financial year ending on " + fyeDate + ".");
        r8.put("Financial Year End of the Company be fixed as  in each year", "Financial Year End of the Company be fixed as " + fyeDayMonth + " in each year");
        r8.put("Date:", "Date: " + today);
        DraftDocument driwDoc = createFromDocxTemplate(req, appRef, companyName, "DIRECTORS_RESOLUTION",
                "8. First Board Meeting Resolution",
                firstDirName, "Board of Directors", createdBy,
                "templates/DRIW First Board Meeting.docx",
                "First_Board_Resolution_" + safeFile(companyName) + ".docx", r8, false);
        String driwHeader = "<div style=\"text-align:center;border-bottom:2px solid #0f172a;padding-bottom:8px;margin-bottom:14px;\">"
                + "<div style=\"font-size:16px;font-weight:bold;\">" + esc(companyName) + "</div>"
                + "<div style=\"font-size:11px;color:#475569;\">Reg. No.: Pending Incorporation • " + esc(regAddress) + "</div>"
                + "<div style=\"font-size:13px;font-weight:bold;margin-top:8px;text-transform:uppercase;\">Directors' Resolution in Writing (DRIW) — First Board Meeting</div>"
                + "</div>";
        String csSignFooter = "<div style=\"margin-top:18px;padding-top:10px;border-top:1px dashed #cbd5e1;font-size:12px;\">"
                + "<strong>Company Secretary:</strong> ___________________________ &nbsp;&nbsp; Piyush Kumar Chaplot (S7980739G)</div>";
        driwDoc.setHtmlContent(driwHeader + (driwDoc.getHtmlContent() != null ? driwDoc.getHtmlContent() : "") + csSignFooter);
        generated.add(driwDoc);

        // 9. RONS Notice (No) & 10. RORC Notice (Yes) per Shareholder
        for (int i = 0; i < shareholders.size(); i++) {
            Map<String, Object> sh = shareholders.get(i);
            String sName = str(sh, "fullName", str(sh, "companyName", str(sh, "name", "Shareholder " + (i + 1))));
            String sAddr = str(sh, "residentialAddress", str(sh, "registeredAddress", str(sh, "addr", regAddress)));
            String sId = str(sh, "idNumber", str(sh, "uen", str(sh, "idNum", "")));
            String sNat = str(sh, "nationality", str(sh, "countryOfIncorporation", "Singapore"));
            String sDob = str(sh, "dateOfBirth", str(sh, "dob", ""));

            Map<String, String> rRons = new LinkedHashMap<>();
            rRons.put("Name of company", companyName);
            rRons.put("name of company", companyName);
            rRons.put("Registered  office  address of company", regAddress);
            rRons.put("Registered office address of company", regAddress);
            rRons.put("Name of shareholder", sName);
            rRons.put("Date:", "Date: " + today);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "RONS_NOTICE",
                    "9. RONS Notice — " + sName,
                    sName, "Shareholder", createdBy,
                    "templates/RONS notice (no).docx",
                    "RONS_Notice_" + safeFile(sName) + ".docx", rRons, false));

            Map<String, String> rRorc = new LinkedHashMap<>();
            rRorc.put("NAME OF COMPANY", companyName);
            rRorc.put("Company Registration Number:", "Company Registration Number: Pending Incorporation");
            rRorc.put("I,                             , member", "I, " + sName + ", member");
            rRorc.put("Name of Controller: name of shareholder", "Name of Controller: " + sName);
            rRorc.put("Name of Controller:", "Name of Controller: " + sName);
            rRorc.put("Date of notice:", "Date of notice: " + today);
            rRorc.put("Date:", "Date: " + today);
            rRorc.put("Full name:", "Full name: " + sName);
            rRorc.put("Residential address:", "Residential address: " + sAddr);
            rRorc.put("Nationality:", "Nationality: " + sNat);
            rRorc.put("IC/Passport number/FIN:", "IC/Passport number/FIN: " + sId);
            rRorc.put("Passport:", "Passport: " + sId);
            rRorc.put("Date of birth:", "Date of birth: " + sDob);
            rRorc.put("Date of becoming a controller:", "Date of becoming a controller: Date of Incorporation");
            generated.add(createFromDocxTemplate(req, appRef, companyName, "RORC_NOTICE",
                    "10. RORC Notice — " + sName,
                    sName, "Controller", createdBy,
                    "templates/RORC notice (yes).docx",
                    "RORC_Notice_" + safeFile(sName) + ".docx", rRorc, false));
        }

        // 12. Form 45B — Consent to Act as CS (Piyush)
        Map<String, String> r12 = new LinkedHashMap<>();
        r12.put("Name of company:Company No: ---", "Name of company: " + companyName + "\nCompany No: Pending Incorporation");
        r12.put("Name of company:", "Name of company: " + companyName);
        r12.put("Company No: ---", "Company No: Pending Incorporation");
        r12.put("†2. I am a qualified person under section 171 (1AA) of the Companies Act by virtue of my being—", "[Struck off] †2. I am a qualified person under section 171 (1AA) of the Companies Act by virtue of my being—");
        r12.put("Dated this .", "Dated this " + today + ".");
        generated.add(createFromDocxTemplate(req, appRef, companyName, "FORM_45B",
                "12. Form 45B — Consent to Act as CS (Piyush)",
                "Piyush Kumar Chaplot", "Company Secretary", createdBy,
                "templates/Form 45B - Consent to Act as CS (Piyush).docx",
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

    @GetMapping("/draft-documents/{docId}/download-pdf")
    public ResponseEntity<byte[]> downloadDraftPdf(@PathVariable String docId) {
        Optional<DraftDocument> opt = draftDocumentRepository.findById(docId);
        if (opt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        DraftDocument doc = opt.get();
        String bodyHtml = doc.getHtmlContent() != null && !doc.getHtmlContent().isBlank()
                ? doc.getHtmlContent()
                : "<p>" + esc(doc.getTitle()) + "</p>";
        String xhtml = "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Strict//EN\" \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd\">\n"
                + "<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><meta charset=\"UTF-8\"/><style>"
                + "@page { size: A4; margin: 18mm 18mm; }"
                + "body { font-family: 'Times New Roman', Georgia, serif; font-size: 11pt; line-height: 1.45; color: #0f172a; }"
                + "table { width: 100%; border-collapse: collapse; margin: 10px 0; }"
                + "td, th { border: 1px solid #cbd5e1; padding: 6px 8px; vertical-align: top; }"
                + "p { margin: 4px 0; }"
                + "</style></head><body>"
                + sanitizeHtmlForXhtml(bodyHtml)
                + "</body></html>";
        try (ByteArrayOutputStream pdfOut = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.withHtmlContent(xhtml, null);
            builder.toStream(pdfOut);
            builder.run();
            String baseName = (doc.getFileName() != null ? doc.getFileName() : "document").replaceAll("\\.docx$", "");
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + baseName + ".pdf\"")
                    .contentType(MediaType.APPLICATION_PDF)
                    .body(pdfOut.toByteArray());
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    private String sanitizeHtmlForXhtml(String html) {
        if (html == null) return "";
        return html
                .replaceAll("<br\\s*(?<!/)>", "<br/>")
                .replaceAll("<hr\\s*(?<!/)>", "<hr/>")
                .replaceAll("<(img\\b[^>]*?)(?<!/)>", "<$1/>")
                .replaceAll("&(?!(amp|lt|gt|quot|apos|#\\d+|#x[0-9a-fA-F]+);)", "&amp;");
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

            // Pass 1: Replace within individual <w:t> runs first to preserve run styling, bold/tabs, and alignment
            for (int j = 0; j < tNodes.getLength(); j++) {
                Element tNode = (Element) tNodes.item(j);
                String tOrig = tNode.getTextContent();
                if (tOrig == null || tOrig.isEmpty()) continue;
                String tUpd = tOrig;
                for (Map.Entry<String, String> e : replacements.entrySet()) {
                    if (tUpd.contains(e.getKey())) {
                        tUpd = tUpd.replace(e.getKey(), e.getValue() != null ? e.getValue() : "");
                    }
                }
                if (!tUpd.equals(tOrig)) {
                    tNode.setAttribute("xml:space", "preserve");
                    tNode.setTextContent(tUpd);
                }
            }

            // Pass 2: Only if a placeholder was split across multiple <w:t> runs, replace on concatenated text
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
                        .append("<div style=\"font-weight:bold;\">THE COMPANIES ACT<br/>(1967)<br/>SECTION 173C(<em>a</em>)</div>")
                        .append("<div style=\"font-weight:bold;margin-top:10px;\">CONSENT TO ACT AS DIRECTOR<br/>AND STATEMENT OF NON<br/>DISQUALIFICATION TO ACT AS<br/>DIRECTOR</div>")
                        .append("</div>")
                        .append("<div style=\"border:1px solid #0f172a;padding:16px 24px;text-align:center;display:flex;flex-direction:column;justify-content:center;min-width:105px;\">")
                        .append("<div style=\"font-size:13px;\">FORM</div><div style=\"font-size:24px;font-weight:bold;margin-top:4px;\">45</div>")
                        .append("</div></div>");
            }

            NodeList children = body.getChildNodes();
            Map<String, Integer> listCounters = new HashMap<>();
            for (int i = 0; i < children.getLength(); i++) {
                Node node = children.item(i);
                if (node.getNodeType() != Node.ELEMENT_NODE) continue;
                Element el = (Element) node;
                String local = el.getLocalName();
                if ("p".equals(local)) {
                    String pHtml = renderParagraphHtml(el, listCounters);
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
        return renderParagraphHtml(p, null);
    }

    private String renderParagraphHtml(Element p, Map<String, Integer> listCounters) {
        NodeList tNodes = p.getElementsByTagNameNS(W_NS, "t");
        StringBuilder text = new StringBuilder();
        for (int j = 0; j < tNodes.getLength(); j++) {
            text.append(tNodes.item(j).getTextContent());
        }
        String raw = text.toString().trim();
        if (raw.isEmpty()) return "";

        String prefix = "";
        if (listCounters != null) {
            NodeList numPrs = p.getElementsByTagNameNS(W_NS, "numPr");
            if (numPrs.getLength() > 0) {
                Element numPr = (Element) numPrs.item(0);
                NodeList ilvls = numPr.getElementsByTagNameNS(W_NS, "ilvl");
                NodeList numIds = numPr.getElementsByTagNameNS(W_NS, "numId");
                String lvl = ilvls.getLength() > 0 ? ((Element) ilvls.item(0)).getAttributeNS(W_NS, "val") : "0";
                String nid = numIds.getLength() > 0 ? ((Element) numIds.item(0)).getAttributeNS(W_NS, "val") : "1";
                if (!"0".equals(nid)) {
                    String key = nid + ":" + lvl;
                    int next = listCounters.getOrDefault(key, 0) + 1;
                    listCounters.put(key, next);
                    if ("0".equals(lvl)) {
                        prefix = next + ". ";
                    } else {
                        char letter = (char) ('a' + ((next - 1) % 26));
                        prefix = "(" + letter + ") ";
                    }
                }
            }
        }

        String align = "left";
        NodeList jcNodes = p.getElementsByTagNameNS(W_NS, "jc");
        if (jcNodes.getLength() > 0) {
            String val = ((Element) jcNodes.item(0)).getAttributeNS(W_NS, "val");
            if ("center".equals(val) || "right".equals(val)) align = val;
        }
        boolean isBold = p.getElementsByTagNameNS(W_NS, "b").getLength() > 0;
        boolean isStrike = raw.startsWith("[Struck off]");
        String style = "margin:6px 0;text-align:" + align + ";"
                + (isBold ? "font-weight:bold;" : "")
                + (isStrike ? "text-decoration:line-through;color:#64748b;" : "");
        String content = esc(prefix + raw).replace("\n", "<br/>");
        return "<p style=\"" + style + "\">" + content + "</p>";
    }

    private String renderTableHtml(Element tbl) {
        StringBuilder sb = new StringBuilder("<table style=\"width:100%;border-collapse:collapse;margin:12px 0;font-size:12.5px;\">");
        NodeList tblChildren = tbl.getChildNodes();
        for (int r = 0; r < tblChildren.getLength(); r++) {
            Node rNode = tblChildren.item(r);
            if (rNode.getNodeType() != Node.ELEMENT_NODE || !"tr".equals(rNode.getLocalName())) continue;
            Element tr = (Element) rNode;
            sb.append("<tr>");
            NodeList trChildren = tr.getChildNodes();
            for (int c = 0; c < trChildren.getLength(); c++) {
                Node cNode = trChildren.item(c);
                if (cNode.getNodeType() != Node.ELEMENT_NODE || !"tc".equals(cNode.getLocalName())) continue;
                Element tc = (Element) cNode;
                NodeList tcChildren = tc.getChildNodes();
                StringBuilder cellHtml = new StringBuilder();
                for (int pi = 0; pi < tcChildren.getLength(); pi++) {
                    Node child = tcChildren.item(pi);
                    if (child.getNodeType() != Node.ELEMENT_NODE) continue;
                    String local = child.getLocalName();
                    if ("p".equals(local)) {
                        String ph = renderParagraphHtml((Element) child);
                        if (!ph.isEmpty()) cellHtml.append(ph);
                    } else if ("tbl".equals(local)) {
                        cellHtml.append(renderTableHtml((Element) child));
                    }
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
        String raw = "";
        if (data.get("companyName") != null && !String.valueOf(data.get("companyName")).trim().isEmpty()) {
            raw = String.valueOf(data.get("companyName")).trim();
        } else if (data.get("proposedCompanyName") != null && !String.valueOf(data.get("proposedCompanyName")).trim().isEmpty()) {
            raw = String.valueOf(data.get("proposedCompanyName")).trim();
        } else if (data.get("names") instanceof List && !((List<?>) data.get("names")).isEmpty()) {
            raw = String.valueOf(((List<?>) data.get("names")).get(0)).trim();
        }
        if (raw.isEmpty()) return "PROPOSED COMPANY PTE. LTD.";
        String upper = raw.toUpperCase();
        if (!upper.endsWith("PTE. LTD.") && !upper.endsWith("PTE LTD") && !upper.endsWith("PRIVATE LIMITED") && !upper.endsWith("LTD.")) {
            upper = upper + " PTE. LTD.";
        }
        return upper;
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
        String fye = "";
        if (data.get("declaration") instanceof Map<?, ?> decl) {
            Object v = decl.get("fyeDate") != null ? decl.get("fyeDate") : decl.get("fye");
            if (v != null) fye = String.valueOf(v).trim();
        }
        if (fye.isEmpty()) fye = str(data, "fyeDate", str(data, "fye", str(data, "financialYearEnd", "")));
        return fye.isEmpty() ? "31 December" : fye;
    }

    private String extractFyeDayMonth(Map<String, Object> data, Onboarding ob) {
        String dm = str(data, "fyeDayMonth", "");
        if (dm.isEmpty() && data.get("declaration") instanceof Map<?, ?> decl) {
            Object v = decl.get("fye");
            if (v != null) dm = String.valueOf(v).trim();
        }
        if (dm.isEmpty()) dm = str(data, "fye", str(data, "financialYearEnd", ""));
        if (dm.matches("^\\d{4}-\\d{2}-\\d{2}$")) {
            try {
                LocalDate ld = LocalDate.parse(dm);
                String monthName = ld.getMonth().name().charAt(0) + ld.getMonth().name().substring(1).toLowerCase();
                return ld.getDayOfMonth() + " " + monthName;
            } catch (Exception ignored) {}
        }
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
