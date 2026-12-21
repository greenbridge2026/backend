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
    @Autowired private jakarta.servlet.http.HttpServletRequest httpServletRequest;

    @GetMapping({"/admin/applications/{id}/draft-documents", "/applications/{id}/draft-documents"})
    public ResponseEntity<List<DraftDocument>> listApplicationDrafts(@PathVariable String id) {
        String activeTenant = com.globalisor.backend.security.TenantContext.resolveTenantId(httpServletRequest);
        List<DraftDocument> docs = draftDocumentRepository.findByRequirementIdOrderByCreatedAtAsc(id).stream()
                .filter(d -> com.globalisor.backend.security.TenantContext.matchesTenant(d.getTenantId(), activeTenant))
                .toList();
        return ResponseEntity.ok(docs);
    }

    @DeleteMapping("/admin/draft-documents/clear-all")
    public ResponseEntity<?> clearAllDraftDocuments() {
        String activeTenant = com.globalisor.backend.security.TenantContext.resolveTenantId(httpServletRequest);
        List<DraftDocument> tenantDocs = draftDocumentRepository.findAll().stream()
                .filter(d -> com.globalisor.backend.security.TenantContext.matchesTenant(d.getTenantId(), activeTenant))
                .toList();
        draftDocumentRepository.deleteAll(tenantDocs);
        return ResponseEntity.ok(Map.of("deleted", tenantDocs.size()));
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
        String firstDirPhone = resolvePhone(firstDir, "");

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
            String dPhone = resolvePhone(dir, "");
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
            r.put("☐ I am a Nominee Director and my nominator is __________________", isNom ? ("☒ I am a Nominee Director and my nominator is " + allShNames) : "☐ I am a Nominee Director and my nominator is __________________");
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
        String sh1Phone = resolvePhone(firstSh, firstDirPhone);
        String sh1Nat = str(firstSh, "nationality", str(firstSh, "countryOfIncorporation", str(firstSh, "nation", str(firstDir, "nationality", "SINGAPOREAN"))));
        String sh1Dob = str(firstSh, "dateOfBirth", str(firstSh, "dateOfIncorporation", str(firstSh, "dob", str(firstDir, "dateOfBirth", str(firstDir, "dob", "")))));
        String sh1Alias = str(firstSh, "alias", "N/A");
        Map<String, String> rConst = new LinkedHashMap<>();
        rConst.put("CONSTITUTION OF Company nameA PRIVATE", "CONSTITUTION OF " + companyName + "\nA PRIVATE");
        rConst.put("Company name", companyName);
        rConst.put("The name of the company is .", "The name of the company is " + (companyName.endsWith(".") ? companyName : companyName + "."));
        rConst.put("is situated at .", "is situated at " + regAddress + ".");
        rConst.put("The share capital of the company is .", "The share capital of the company is " + currency + " " + formatFigureWithCommas(ordAmt) + " divided into " + formatFigureWithCommas(ordShares) + " ordinary shares.");
        rConst.put("Dated this", "Dated this " + today);
        rConst.put("[name(s)]", allShNames);
        rConst.put("[name]", allShNames);
        rConst.put("[address(es)]", allShAddrs);
        rConst.put("[address]", allShAddrs);
        rConst.put("[date]", today);
        rConst.put("Number of Shares Allotted", "Number of Ordinary Shares");
        List<List<String>> constSubRows = new ArrayList<>();
        double totalOrdAmtNum = 1000.0;
        try { totalOrdAmtNum = Double.parseDouble(ordAmt.replaceAll("[^0-9.]", "")); } catch (Exception ignored) {}
        double totalOrdSharesNum = 1000.0;
        try { totalOrdSharesNum = Double.parseDouble(ordShares.replaceAll("[^0-9.]", "")); } catch (Exception ignored) {}
        for (int i = 0; i < shareholders.size(); i++) {
            Map<String, Object> sh = shareholders.get(i);
            String sn = str(sh, "fullName", str(sh, "companyName", str(sh, "name", firstDirName)));
            String sClass = str(sh, "shareClass", "Ordinary");
            double valNum = 0;
            String rawAmt = str(sh, "ordinaryAmount", str(sh, "shareCapitalAmount", str(sh, "amount", "")));
            if (!rawAmt.isEmpty()) {
                try { valNum = Double.parseDouble(rawAmt.replaceAll("[^0-9.]", "")); } catch (Exception ignored) {}
            }
            if (valNum <= 0) {
                String pctStr = str(sh, "sharePercentage", str(sh, "sharePercent", ""));
                if (!pctStr.isEmpty()) {
                    try {
                        double pct = Double.parseDouble(pctStr.replaceAll("[^0-9.]", ""));
                        valNum = totalOrdAmtNum * (pct / 100.0);
                    } catch (Exception ignored) {}
                }
            }
            if (valNum <= 0) {
                String shSharesStr = str(sh, "shares", str(sh, "numberOfShares", ""));
                if (!shSharesStr.isEmpty() && totalOrdSharesNum > 0) {
                    try {
                        double shCnt = Double.parseDouble(shSharesStr.replaceAll("[^0-9.]", ""));
                        valNum = (shCnt / totalOrdSharesNum) * totalOrdAmtNum;
                    } catch (Exception ignored) {}
                }
            }
            if (valNum <= 0 && shareholders.size() == 1) {
                valNum = totalOrdAmtNum;
            }
            String formattedVal = formatFigureWithCommas(valNum);
            constSubRows.add(Arrays.asList(sn, formattedVal, sClass, currency, ""));
        }
        generated.add(createFromDocxTemplate(req, appRef, companyName, "CONSTITUTION",
                "2. Constitution",
                allShNames, "Shareholders", createdBy,
                "templates/Constitution.docx",
                "Constitution_" + safeFile(companyName) + ".docx", rConst, false, constSubRows));

        // 3. Nominee Director Letters, Register, Agreement, Indemnity & Power of Attorney
        if (hasNomineeDir) {
            Map<String, String> rNdLet = new LinkedHashMap<>();
            rNdLet.put("Name of director", ndName);
            rNdLet.put("Res  address of director", ndAddr);
            rNdLet.put("Res address of director", ndAddr);
            rNdLet.put("Name of company", companyName);
            rNdLet.put("Reg ofc address of company", regAddress);
            rNdLet.put("Identification no:______", "Identification no: " + ndId);
            rNdLet.put("Full Name:", "Full Name: " + sh1Name + " ");
            rNdLet.put("Alias:", "Alias: " + sh1Alias + " ");
            rNdLet.put("Residential Address:", "Residential Address: " + sh1Addr + " ");
            rNdLet.put("Nationality:", "Nationality: " + sh1Nat + " ");
            rNdLet.put("Passport:", "Passport: " + sh1Id + " ");
            rNdLet.put("Date of birth:", "Date of birth: " + sh1Dob);
            rNdLet.put("Email:", "Email: " + sh1Email + " ");
            rNdLet.put("Phone No:", "Phone No: " + sh1Phone + " ");
            rNdLet.put("Date:", "Date: " + today);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "NOMINEE_DIRECTOR_LETTER",
                    "3a. Nominee Director Letter (ND)",
                    ndName, "Nominee Director", createdBy,
                    "templates/Nominee Director Letter (director is ND).docx",
                    "Nominee_Director_Letter_" + safeFile(companyName) + ".docx", rNdLet, false));

            Map<String, String> rRegNd = new LinkedHashMap<>();
            rRegNd.put("Name of Nominee director", ndName);
            rRegNd.put("Name of director", ndName);
            rRegNd.put("Full Name:", "Full Name: " + sh1Name + " ");
            rRegNd.put("Alias:", "Alias: " + sh1Alias + " ");
            rRegNd.put("Residential Address:", "Residential Address: " + sh1Addr + " ");
            rRegNd.put("Nationality:", "Nationality: " + sh1Nat + " ");
            rRegNd.put("Passport:", "Passport: " + sh1Id + " ");
            rRegNd.put("Date of birth:", "Date of birth: " + sh1Dob);
            rRegNd.put("Email:", "Email: " + sh1Email + " ");
            rRegNd.put("Phone No:", "Phone No: " + sh1Phone + " ");
            DraftDocument regNdDoc = createFromDocxTemplate(req, appRef, companyName, "REGISTER_NOMINEE_DIRECTOR",
                    "3b. Register of Nominee Director",
                    ndName, "Nominee Director", createdBy,
                    "templates/Register of Nominee Director.docx",
                    "Register_Nominee_Director_" + safeFile(companyName) + ".docx", rRegNd, false);
            regNdDoc.setHtmlContent("<div style=\"font-weight:bold;text-align:center;margin-bottom:10px;\">" + esc(companyName) + "<br/><span style=\"font-weight:normal;font-size:12px;\">UEN: Pending Incorporation</span></div>" + (regNdDoc.getHtmlContent() != null ? regNdDoc.getHtmlContent() : ""));
            generated.add(regNdDoc);

            Map<String, Object> clientDirObj = directors.stream()
                    .filter(d -> !Boolean.TRUE.equals(d.get("isNominee"))
                            && !"globalisor".equalsIgnoreCase(str(d, "source", ""))
                            && !"corporate_secretary".equalsIgnoreCase(str(d, "source", "")))
                    .findFirst().orElse(null);
            String clientSignatoryName = clientDirObj != null
                    ? str(clientDirObj, "fullName", str(clientDirObj, "name", sh1Name))
                    : (!sh1Name.isEmpty() ? sh1Name : firstDirName);

            Map<String, String> rNdAgr = new LinkedHashMap<>();
            rNdAgr.put("made on _____________", "made on " + today);
            rNdAgr.put("Name of company", companyName);
            rNdAgr.put("name of company", companyName);
            rNdAgr.put("reg ofc address of company", regAddress);
            rNdAgr.put("Name of director", clientSignatoryName);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "NOMINEE_DIRECTOR_AGREEMENT",
                    "4. Nominee Director Agreement",
                    clientSignatoryName, "Client Director / Signatory", createdBy,
                    "templates/Nominee Director Agreement.docx",
                    "Nominee_Director_Agreement_" + safeFile(companyName) + ".docx", rNdAgr, false));

            List<String> indSigDirs = new ArrayList<>();
            for (Map<String, Object> d : directors) {
                if (Boolean.TRUE.equals(d.get("isNominee"))
                        || "globalisor".equalsIgnoreCase(str(d, "source", ""))
                        || "corporate_secretary".equalsIgnoreCase(str(d, "source", ""))) {
                    continue;
                }
                String dn = str(d, "fullName", str(d, "name", ""));
                if (!dn.isEmpty() && indSigDirs.stream().noneMatch(x -> x.equalsIgnoreCase(dn))) {
                    indSigDirs.add(dn);
                }
            }
            for (String sn : allShNameList) {
                if (indSigDirs.size() >= 2) break;
                if (!sn.isEmpty() && indSigDirs.stream().noneMatch(x -> x.equalsIgnoreCase(sn))) {
                    indSigDirs.add(sn);
                }
            }
            String indSig1 = !indSigDirs.isEmpty() ? indSigDirs.get(0) : sh1Name;
            String indSig2 = indSigDirs.size() > 1 ? indSigDirs.get(1) : "";
            Map<String, List<List<String>>> indExtraTables = Map.of(
                    "INDEMNITY_SIGNATORIES", Collections.singletonList(Arrays.asList(indSig1, indSig2))
            );

            Map<String, String> rInd = new LinkedHashMap<>();
            rInd.put("Date: ______________", "Date: " + today);
            rInd.put("NAME OF THE COMPANY.;", "• " + companyName + ";");
            rInd.put("NAME OF THE COMPANY", companyName);
            rInd.put("Name of company", companyName);
            rInd.put("NAME OF COMPANY", companyName);
            rInd.put("the shareholders of the Company;", "• the shareholders of the Company;");
            rInd.put("the ultimate beneficial owners of the Company; and", "• the ultimate beneficial owners of the Company; and");
            rInd.put("any person exercising ultimate control over the Company,", "• any person exercising ultimate control over the Company,");
            rInd.put("Name: name of shareholder", "Name: " + indSig1);
            rInd.put("Designation:", "");
            rInd.put("SHAREHOLDER", "Designation: Shareholder");
            rInd.put("name of shareholder", indSig1);
            generated.add(createFromDocxTemplate(req, appRef, companyName, "LETTER_OF_INDEMNITY",
                    "5. Letter of Indemnity for ND",
                    indSigDirs.isEmpty() ? allShNames : String.join(", ", indSigDirs), "Shareholder / Indemnifier", createdBy,
                    "templates/Letter of Indemnity for ND.docx",
                    "Letter_of_Indemnity_" + safeFile(companyName) + ".docx", rInd, false, null, indExtraTables));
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
        rPoa.put("Date:PARTIES", "Date: " + today + "\n\nPARTIES");
        rPoa.put("Date:", "Date: " + today);
        rPoa.put("Date: __________________________", "Date: " + today);
        List<List<String>> poaRows = new ArrayList<>();
        for (Map<String, Object> sh : shareholders) {
            String sn = str(sh, "fullName", str(sh, "companyName", str(sh, "name", "")));
            String sid = str(sh, "idNumber", str(sh, "uen", str(sh, "idNum", "")));
            if (sn.isEmpty() && sid.isEmpty()) continue;
            poaRows.add(Arrays.asList(sn, sid, "", today));
        }
        DraftDocument poaDoc = createFromDocxTemplate(req, appRef, companyName, "POWER_OF_ATTORNEY",
                "6. Power of Attorney",
                allShNames, "Shareholders / Grantors", createdBy,
                "templates/Power of attorney.docx",
                "Power_of_Attorney_" + safeFile(companyName) + ".docx", rPoa, false, poaRows);
        generated.add(poaDoc);

        // 7. Consent to Act as DPO
        Map<String, String> r7 = new LinkedHashMap<>();
        r7.put("Dear Sirs,Subject:", "Dear Sirs,\nSubject:");
        r7.put("NAME OF DPO", firstDirName);
        r7.put("NAME OF  DPO", firstDirName);
        r7.put("Name of DPO", firstDirName);
        r7.put("COMPANY NAME", companyName);
        r7.put("<Number>", firstDirId);
        r7.put("<Address>", formatTitleCaseAddress(firstDirAddr));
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
        List<Map<String, Object>> uniqueDriwDirs = new ArrayList<>();
        Set<String> seenDriwKeys = new HashSet<>();
        for (Map<String, Object> dir : form45Dirs) {
            String dName = str(dir, "fullName", str(dir, "name", ""));
            String dId = str(dir, "idNumber", str(dir, "idNum", str(dir, "nric", "")));
            if (dName.isEmpty()) continue;
            String dedupKey = dName.trim().toUpperCase() + "|" + dId.trim().toUpperCase();
            if (seenDriwKeys.add(dedupKey)) {
                uniqueDriwDirs.add(dir);
            }
        }
        List<List<String>> driwDirRows = new ArrayList<>();
        List<List<String>> driwSigRows = new ArrayList<>();
        for (Map<String, Object> dir : uniqueDriwDirs) {
            String dName = str(dir, "fullName", str(dir, "name", ""));
            String dId = str(dir, "idNumber", str(dir, "idNum", str(dir, "nric", "")));
            driwDirRows.add(Arrays.asList(dId.isEmpty() ? dName : (dName + "\n" + dId), "On the Date of Incorporation"));
            driwSigRows.add(Arrays.asList(dName, ""));
        }
        List<List<String>> driwAllotRows = new ArrayList<>();
        for (Map<String, Object> sh : shareholders) {
            String sn = str(sh, "fullName", str(sh, "companyName", str(sh, "name", "")));
            String sShares = formatFigureWithCommas(str(sh, "shares", str(sh, "numberOfShares", ordShares)).replaceAll("\\s*\\(\\s*100%\\s*\\)", "").trim());
            if (sn.isEmpty()) continue;
            driwAllotRows.add(Arrays.asList(sn, sShares));
        }
        Map<String, List<List<String>>> driwExtraTables = new LinkedHashMap<>();
        driwExtraTables.put("DRIW_DIRECTORS", driwDirRows);
        driwExtraTables.put("DRIW_ALLOTMENT", driwAllotRows);
        driwExtraTables.put("DRIW_SIGNATURES", driwSigRows);

        Map<String, String> r8 = new LinkedHashMap<>();
        r8.put("Name of company", companyName);
        r8.put("Name of director", firstDirName);
        r8.put("denominated in ", "denominated in " + currency + " ");
        r8.put("THAT any two officers", "RESOLVED THAT any two officers");
        r8.put("RESOLVED THAT the registered office of the Company be at .", "RESOLVED THAT the registered office of the Company be at " + regAddress + ".");
        r8.put("Financial Year End of the Company be fixed as  in each year, with the first financial year ending on .", "Financial Year End of the Company be fixed as " + fyeDayMonth + " in each year, with the first financial year ending on " + fyeDate + ".");
        r8.put("Financial Year End of the Company be fixed as  in each year", "Financial Year End of the Company be fixed as " + fyeDayMonth + " in each year");
        r8.put("Date:", "Date: " + today);
        DraftDocument driwDoc = createFromDocxTemplate(req, appRef, companyName, "DIRECTORS_RESOLUTION",
                "8. First Board Meeting Resolution",
                firstDirName, "Board of Directors", createdBy,
                "templates/DRIW First Board Meeting.docx",
                "First_Board_Resolution_" + safeFile(companyName) + ".docx", r8, false, null, driwExtraTables);
        String driwHeader = "<div style=\"text-align:center;border-bottom:2px solid #0f172a;padding-bottom:8px;margin-bottom:14px;\">"
                + "<div style=\"font-size:16px;font-weight:bold;\">" + esc(companyName) + "</div>"
                + "<div style=\"font-size:11px;color:#475569;margin-top:2px;\">Reg. No.: _____________________</div>"
                + "<div style=\"font-size:11px;color:#475569;margin-top:2px;\">" + esc(regAddress) + "</div>"
                + "<div style=\"font-size:13px;font-weight:bold;margin-top:8px;text-transform:uppercase;\">Directors' Resolution in Writing (DRIW) — First Board Meeting</div>"
                + "</div>";
        driwDoc.setHtmlContent(driwHeader + (driwDoc.getHtmlContent() != null ? driwDoc.getHtmlContent() : ""));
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
            rRons.put("name of company.", companyName);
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
            rRorc.put("Name of Controller: name of shareholders", "Name of Controller: " + sName);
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
            rRorc.put("date of Incorporation", "Date of Incorporation");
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
        String activeTenant = com.globalisor.backend.security.TenantContext.resolveTenantId(httpServletRequest);
        if (!com.globalisor.backend.security.TenantContext.matchesTenant(doc.getTenantId(), activeTenant)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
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
    public ResponseEntity<?> downloadDraftDocx(@PathVariable String docId) {
        com.globalisor.backend.security.UserDetailsImpl user = com.globalisor.backend.security.DocumentAccessGuard.getCurrentUser();
        if (user == null) {
            return ResponseEntity.status(401)
                    .body(Map.of("success", false, "error", "Unauthorized: Authentication required"));
        }
        Optional<DraftDocument> opt = draftDocumentRepository.findById(docId);
        if (opt.isEmpty() || opt.get().getDocxBase64() == null || opt.get().getDocxBase64().isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        DraftDocument doc = opt.get();
        if (!com.globalisor.backend.security.DocumentAccessGuard.canAccessRecord(user, doc.getTenantId(), doc.getClientId(), null)) {
            return ResponseEntity.status(403)
                    .body(Map.of("success", false, "error", "Forbidden: You do not have access to this document"));
        }
        byte[] bytes = Base64.getDecoder().decode(doc.getDocxBase64());
        String fname = doc.getFileName() != null ? doc.getFileName() : "document.docx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fname + "\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                .body(bytes);
    }

    @GetMapping("/draft-documents/{docId}/download-pdf")
    public ResponseEntity<?> downloadDraftPdf(@PathVariable String docId) {
        com.globalisor.backend.security.UserDetailsImpl user = com.globalisor.backend.security.DocumentAccessGuard.getCurrentUser();
        if (user == null) {
            return ResponseEntity.status(401)
                    .body(Map.of("success", false, "error", "Unauthorized: Authentication required"));
        }
        Optional<DraftDocument> opt = draftDocumentRepository.findById(docId);
        if (opt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        DraftDocument doc = opt.get();
        if (!com.globalisor.backend.security.DocumentAccessGuard.canAccessRecord(user, doc.getTenantId(), doc.getClientId(), null)) {
            return ResponseEntity.status(403)
                    .body(Map.of("success", false, "error", "Forbidden: You do not have access to this document"));
        }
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
        return createFromDocxTemplate(req, appRef, companyName, templateKey, title, signerName, signerRole, createdBy, resourcePath, outputFileName, replacements, isForm45Header, null);
    }

    private DraftDocument createFromDocxTemplate(
            Requirement req, String appRef, String companyName, String templateKey,
            String title, String signerName, String signerRole, String createdBy,
            String resourcePath, String outputFileName, Map<String, String> replacements, boolean isForm45Header,
            List<List<String>> tableDataRows
    ) {
        return createFromDocxTemplate(req, appRef, companyName, templateKey, title, signerName, signerRole, createdBy, resourcePath, outputFileName, replacements, isForm45Header, tableDataRows, null);
    }

    private DraftDocument createFromDocxTemplate(
            Requirement req, String appRef, String companyName, String templateKey,
            String title, String signerName, String signerRole, String createdBy,
            String resourcePath, String outputFileName, Map<String, String> replacements, boolean isForm45Header,
            List<List<String>> tableDataRows, Map<String, List<List<String>>> extraTables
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
                            entryBytes = replacePlaceholdersInDocumentXml(entryBytes, replacements, isForm45Header, templateKey, tableDataRows, extraTables);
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
                    boolean flattenTables = "CONSTITUTION".equals(templateKey);
                    d.setHtmlContent(renderDocumentXmlToHtml(filledDocXml, isForm45Header, flattenTables));
                }
            }
        } catch (Exception e) {
            System.err.println("[DOCX Template] Error processing " + resourcePath + ": " + e.getMessage());
        }
        return d;
    }

    private boolean isStruckParagraphText(String raw) {
        if (raw == null) return false;
        String s = raw.trim();
        if (s.isEmpty()) return false;
        return s.startsWith("[Struck off]")
                || s.contains("[Struck off — Not Applicable]")
                || s.contains("(state language/dialect)")
                || s.startsWith("by…")
                || s.startsWith("by...")
                || "(state name)".equals(s)
                || s.startsWith("NRIC / Passport NO:")
                || s.startsWith("NRIC NO: …");
    }

    private void applyBoldToParagraphXml(Document doc, Element p) {
        NodeList children = p.getChildNodes();
        for (int k = 0; k < children.getLength(); k++) {
            Node child = children.item(k);
            if (child.getNodeType() != Node.ELEMENT_NODE || !"r".equals(child.getLocalName())) continue;
            Element rEl = (Element) child;
            Element rPr = null;
            NodeList rChildren = rEl.getChildNodes();
            for (int c = 0; c < rChildren.getLength(); c++) {
                Node rc = rChildren.item(c);
                if (rc.getNodeType() == Node.ELEMENT_NODE && "rPr".equals(rc.getLocalName())) {
                    rPr = (Element) rc;
                    break;
                }
            }
            if (rPr == null) {
                rPr = doc.createElementNS(W_NS, "w:rPr");
                if (rEl.getFirstChild() != null) {
                    rEl.insertBefore(rPr, rEl.getFirstChild());
                } else {
                    rEl.appendChild(rPr);
                }
            }
            if (rPr.getElementsByTagNameNS(W_NS, "b").getLength() == 0) {
                rPr.appendChild(doc.createElementNS(W_NS, "w:b"));
            }
        }
    }

    private void setParagraphTextSplittingNewlinesXml(Document doc, Element tNode, String value) {
        if (value == null || !value.contains("\n") || !(tNode.getParentNode() instanceof Element parentRun)) {
            tNode.setAttribute("xml:space", "preserve");
            tNode.setTextContent(value != null ? value : "");
            return;
        }
        String[] parts = value.split("\n", -1);
        tNode.setAttribute("xml:space", "preserve");
        tNode.setTextContent(parts[0]);
        Node insertAfter = tNode;
        for (int pi = 1; pi < parts.length; pi++) {
            Element br = doc.createElementNS(W_NS, "w:br");
            parentRun.insertBefore(br, insertAfter.getNextSibling());
            insertAfter = br;
            if (!parts[pi].isEmpty()) {
                Element nextT = doc.createElementNS(W_NS, "w:t");
                nextT.setAttribute("xml:space", "preserve");
                nextT.setTextContent(parts[pi]);
                parentRun.insertBefore(nextT, insertAfter.getNextSibling());
                insertAfter = nextT;
            }
        }
    }

    private void removeElementsByLocalNameNs(Element parent, String localName) {
        NodeList list = parent.getElementsByTagNameNS(W_NS, localName);
        for (int i = list.getLength() - 1; i >= 0; i--) {
            Node node = list.item(i);
            if (node != null && node.getParentNode() != null) {
                node.getParentNode().removeChild(node);
            }
        }
    }

    private void formatLabelPrefixBoldXml(Document doc, Element p, String boldPrefix, String restText) {
        NodeList children = p.getChildNodes();
        for (int i = children.getLength() - 1; i >= 0; i--) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE && !"pPr".equals(child.getLocalName())) {
                p.removeChild(child);
            }
        }
        Element boldRun = doc.createElementNS(W_NS, "w:r");
        Element rPr = doc.createElementNS(W_NS, "w:rPr");
        rPr.appendChild(doc.createElementNS(W_NS, "w:b"));
        boldRun.appendChild(rPr);
        Element boldT = doc.createElementNS(W_NS, "w:t");
        boldT.setAttribute("xml:space", "preserve");
        boldT.setTextContent(boldPrefix);
        boldRun.appendChild(boldT);
        p.appendChild(boldRun);

        Element restRun = doc.createElementNS(W_NS, "w:r");
        Element restT = doc.createElementNS(W_NS, "w:t");
        restT.setAttribute("xml:space", "preserve");
        restT.setTextContent(restText);
        restRun.appendChild(restT);
        p.appendChild(restRun);
    }

    private void mergeConstitutionSubClauseLabelsXml(Document doc) {
        NodeList pNodes = doc.getElementsByTagNameNS(W_NS, "p");
        List<Element> pList = new ArrayList<>(pNodes.getLength());
        for (int i = 0; i < pNodes.getLength(); i++) {
            pList.add((Element) pNodes.item(i));
        }
        for (int i = 0; i < pList.size() - 1; i++) {
            Element cur = pList.get(i);
            StringBuilder curBuf = new StringBuilder();
            collectParagraphText(cur, curBuf);
            String label = curBuf.toString().trim();
            if (!label.matches("^\\([a-z0-9]+\\)$")) continue;

            Element nxt = pList.get(i + 1);
            StringBuilder nxtBuf = new StringBuilder();
            collectParagraphText(nxt, nxtBuf);
            String nxtTrim = nxtBuf.toString().trim();
            if (nxtTrim.isEmpty() || nxtTrim.matches("^\\([a-z0-9]+\\)$")) continue;

            Element prefixRun = doc.createElementNS(W_NS, "w:r");
            Element prefixT = doc.createElementNS(W_NS, "w:t");
            prefixT.setAttribute("xml:space", "preserve");
            prefixT.setTextContent(label + " ");
            prefixRun.appendChild(prefixT);

            Node insertBefore = nxt.getFirstChild();
            while (insertBefore != null && insertBefore.getNodeType() == Node.ELEMENT_NODE && "pPr".equals(insertBefore.getLocalName())) {
                insertBefore = insertBefore.getNextSibling();
            }
            if (insertBefore != null) {
                nxt.insertBefore(prefixRun, insertBefore);
            } else {
                nxt.appendChild(prefixRun);
            }

            NodeList curTs = cur.getElementsByTagNameNS(W_NS, "t");
            for (int k = 0; k < curTs.getLength(); k++) {
                curTs.item(k).setTextContent("");
            }
        }
    }

    private void prependParagraphPrefixAndClearNumXml(Document doc, Element p, String prefixText) {
        Element pPr = null;
        NodeList children = p.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node ch = children.item(i);
            if (ch.getNodeType() == Node.ELEMENT_NODE && "pPr".equals(ch.getLocalName())) {
                pPr = (Element) ch;
                break;
            }
        }
        Element firstRPr = null;
        Element firstR = null;
        for (int i = 0; i < children.getLength(); i++) {
            Node ch = children.item(i);
            if (ch.getNodeType() == Node.ELEMENT_NODE && "r".equals(ch.getLocalName())) {
                firstR = (Element) ch;
                NodeList rc = firstR.getChildNodes();
                for (int c = 0; c < rc.getLength(); c++) {
                    if (rc.item(c).getNodeType() == Node.ELEMENT_NODE && "rPr".equals(rc.item(c).getLocalName())) {
                        firstRPr = (Element) rc.item(c);
                        break;
                    }
                }
                break;
            }
        }
        if (pPr != null) {
            removeElementsByLocalNameNs(pPr, "numPr");
        }
        Element prefixRun = doc.createElementNS(W_NS, "w:r");
        if (firstRPr != null) {
            prefixRun.appendChild(firstRPr.cloneNode(true));
        }
        Element prefixT = doc.createElementNS(W_NS, "w:t");
        prefixT.setAttribute("xml:space", "preserve");
        prefixT.setTextContent(prefixText);
        prefixRun.appendChild(prefixT);
        if (firstR != null) {
            p.insertBefore(prefixRun, firstR);
        } else {
            p.appendChild(prefixRun);
        }
    }

    private void formatRonsNoticeXml(Document doc) {
        NodeList pNodes = doc.getElementsByTagNameNS(W_NS, "p");
        List<Element> pList = new ArrayList<>(pNodes.getLength());
        for (int i = 0; i < pNodes.getLength(); i++) {
            pList.add((Element) pNodes.item(i));
        }
        int indIdx = 1;
        int entIdx = 1;
        for (Element p : pList) {
            StringBuilder buf = new StringBuilder();
            collectParagraphText(p, buf);
            String trim = buf.toString().trim();

            String numId = "";
            String ilvl = "";
            NodeList numPrs = p.getElementsByTagNameNS(W_NS, "numPr");
            if (numPrs.getLength() > 0) {
                Element numPr = (Element) numPrs.item(0);
                NodeList nids = numPr.getElementsByTagNameNS(W_NS, "numId");
                NodeList lvls = numPr.getElementsByTagNameNS(W_NS, "ilvl");
                if (nids.getLength() > 0) numId = ((Element) nids.item(0)).getAttributeNS(W_NS, "val");
                if (lvls.getLength() > 0) ilvl = ((Element) lvls.item(0)).getAttributeNS(W_NS, "val");
            }

            if (trim.startsWith("If your reply is") && trim.contains("individual")) {
                prependParagraphPrefixAndClearNumXml(doc, p, "(a) ");
                applyBoldToParagraphXml(doc, p);
            } else if (trim.startsWith("If your reply is") && trim.contains("legal entity")) {
                prependParagraphPrefixAndClearNumXml(doc, p, "(b) ");
                applyBoldToParagraphXml(doc, p);
            } else if ("4".equals(numId)) {
                prependParagraphPrefixAndClearNumXml(doc, p, (indIdx++) + ". ");
                removeElementsByLocalNameNs(p, "b");
                removeElementsByLocalNameNs(p, "bCs");
            } else if ("2".equals(numId) && "2".equals(ilvl)) {
                prependParagraphPrefixAndClearNumXml(doc, p, (entIdx++) + ". ");
                removeElementsByLocalNameNs(p, "b");
                removeElementsByLocalNameNs(p, "bCs");
            } else if ("Declaration:".equals(trim) || trim.startsWith("Reply:") || trim.startsWith("Are you holding your shares")) {
                removeElementsByLocalNameNs(p, "b");
                removeElementsByLocalNameNs(p, "bCs");
            } else if (trim.contains("hereby declare that the above information provided")) {
                removeElementsByLocalNameNs(p, "strike");
                removeElementsByLocalNameNs(p, "dstrike");
            }
        }
    }

    private void setParagraphPreservingPPrTextXml(Document doc, Element p, String text) {
        NodeList children = p.getChildNodes();
        for (int i = children.getLength() - 1; i >= 0; i--) {
            Node ch = children.item(i);
            if (ch.getNodeType() == Node.ELEMENT_NODE && !"pPr".equals(ch.getLocalName())) {
                p.removeChild(ch);
            }
        }
        Element run = doc.createElementNS(W_NS, "w:r");
        Element t = doc.createElementNS(W_NS, "w:t");
        t.setAttribute("xml:space", "preserve");
        t.setTextContent(text);
        run.appendChild(t);
        p.appendChild(run);
    }

    private void formatRorcNoticeXml(Document doc) {
        NodeList pNodes = doc.getElementsByTagNameNS(W_NS, "p");
        List<Element> pList = new ArrayList<>(pNodes.getLength());
        for (int i = 0; i < pNodes.getLength(); i++) {
            pList.add((Element) pNodes.item(i));
        }
        String fallbackController = "";
        for (Element p : pList) {
            StringBuilder buf = new StringBuilder();
            collectParagraphText(p, buf);
            String trim = buf.toString().trim();

            String numId = "";
            NodeList numPrs = p.getElementsByTagNameNS(W_NS, "numPr");
            if (numPrs.getLength() > 0) {
                Element numPr = (Element) numPrs.item(0);
                NodeList nids = numPr.getElementsByTagNameNS(W_NS, "numId");
                if (nids.getLength() > 0) numId = ((Element) nids.item(0)).getAttributeNS(W_NS, "val");
            }

            if (trim.startsWith("If your reply is") && trim.contains("individual")) {
                prependParagraphPrefixAndClearNumXml(doc, p, "(a) ");
                applyBoldToParagraphXml(doc, p);
            } else if (trim.startsWith("If your reply is") && trim.contains("legal entity")) {
                prependParagraphPrefixAndClearNumXml(doc, p, "(b) ");
                applyBoldToParagraphXml(doc, p);
            } else if ("5".equals(numId) || "18".equals(numId)) {
                removeElementsByLocalNameNs(p, "b");
                removeElementsByLocalNameNs(p, "bCs");
                if (trim.contains("IC/Passport number")) {
                    removeElementsByLocalNameNs(p, "strike");
                    removeElementsByLocalNameNs(p, "dstrike");
                }
            } else if ("21".equals(numId) || "22".equals(numId)) {
                removeElementsByLocalNameNs(p, "b");
                removeElementsByLocalNameNs(p, "bCs");
                int colonIdx = trim.indexOf(':');
                if (colonIdx > 0 && colonIdx + 1 < trim.length()) {
                    setParagraphPreservingPPrTextXml(doc, p, trim.substring(0, colonIdx + 1) + " ");
                }
            } else if (trim.startsWith("Reply:") || trim.startsWith("Are you a registrable controller") || trim.startsWith("Do you have reasonable grounds")) {
                removeElementsByLocalNameNs(p, "b");
                removeElementsByLocalNameNs(p, "bCs");
            } else if (trim.startsWith("Name:") && trim.contains("Piyush Kumar Chaplot") && p.getParentNode() != null) {
                Element sigP = doc.createElementNS(W_NS, "w:p");
                Element sigRun = doc.createElementNS(W_NS, "w:r");
                Element sigT = doc.createElementNS(W_NS, "w:t");
                sigT.setAttribute("xml:space", "preserve");
                sigT.setTextContent("Signature: ______________________");
                sigRun.appendChild(sigT);
                sigP.appendChild(sigRun);
                p.getParentNode().insertBefore(sigP, p);
            } else if (trim.startsWith("Name of Controller:")) {
                String cleaned = trim.replaceAll("(?i)\\s*name of shareholders?\\b", "").trim();
                if (!cleaned.equals(trim)) {
                    setParagraphPreservingPPrTextXml(doc, p, cleaned);
                }
                if (fallbackController.isEmpty() && cleaned.length() > "Name of Controller:".length()) {
                    fallbackController = cleaned.substring("Name of Controller:".length()).trim();
                }
            }
        }

        NodeList tbls = doc.getElementsByTagNameNS(W_NS, "tbl");
        for (int i = 0; i < tbls.getLength(); i++) {
            Element tbl = (Element) tbls.item(i);
            List<Element> rows = getDirectChildElements(tbl, "tr");
            if (rows.size() < 2) continue;
            List<Element> headerCells = getDirectChildElements(rows.get(0), "tc");
            StringBuilder hdrBuf = new StringBuilder();
            for (Element hc : headerCells) collectParagraphText(hc, hdrBuf);
            String hdr = hdrBuf.toString();
            if (!hdr.contains("Name of controller") || !hdr.contains("Particulars")) continue;

            for (int r = 1; r < rows.size(); r++) {
                List<Element> cells = getDirectChildElements(rows.get(r), "tc");
                if (cells.size() < 3) continue;
                String ctrlName = fallbackController;
                for (Element partP : getDirectChildElements(cells.get(2), "p")) {
                    StringBuilder partBuf = new StringBuilder();
                    collectParagraphText(partP, partBuf);
                    for (String line : partBuf.toString().split("\\r?\\n")) {
                        String lTrim = line.trim();
                        if (lTrim.startsWith("Full name:")) {
                            String candidate = lTrim.substring("Full name:".length()).trim();
                            if (!candidate.isEmpty()) {
                                ctrlName = candidate;
                            }
                            break;
                        }
                    }
                    if (!ctrlName.isEmpty() && !ctrlName.equals(fallbackController)) {
                        break;
                    }
                }
                if (!ctrlName.isEmpty()) {
                    setCellPlainText(doc, cells.get(1), ctrlName, false);
                }
            }
        }
    }

    private Element buildIndemnitySignatureCell(Document doc, String signerName) {
        Element tc = doc.createElementNS(W_NS, "w:tc");
        Element tcPr = doc.createElementNS(W_NS, "w:tcPr");
        Element tcW = doc.createElementNS(W_NS, "w:tcW");
        tcW.setAttributeNS(W_NS, "w:w", "4500");
        tcW.setAttributeNS(W_NS, "w:type", "dxa");
        tcPr.appendChild(tcW);
        tc.appendChild(tcPr);

        Element sigP = doc.createElementNS(W_NS, "w:p");
        Element sigR = doc.createElementNS(W_NS, "w:r");
        Element sigT = doc.createElementNS(W_NS, "w:t");
        sigT.setAttribute("xml:space", "preserve");
        sigT.setTextContent("Signature: ___________________________");
        sigR.appendChild(sigT);
        sigP.appendChild(sigR);
        tc.appendChild(sigP);

        Element nameP = doc.createElementNS(W_NS, "w:p");
        Element nameR = doc.createElementNS(W_NS, "w:r");
        Element nameT = doc.createElementNS(W_NS, "w:t");
        nameT.setAttribute("xml:space", "preserve");
        String displayName = (signerName != null && !signerName.isBlank()) ? signerName.trim() : "___________________________";
        nameT.setTextContent("Name: " + displayName);
        nameR.appendChild(nameT);
        nameP.appendChild(nameR);
        tc.appendChild(nameP);

        Element desP = doc.createElementNS(W_NS, "w:p");
        formatLabelPrefixBoldXml(doc, desP, "Designation", ": Shareholder");
        tc.appendChild(desP);
        return tc;
    }

    private void formatLetterOfIndemnitySignatureXml(Document doc, String sig1Name, String sig2Name) {
        NodeList pNodes = doc.getElementsByTagNameNS(W_NS, "p");
        Element anchorP = null;
        for (int i = 0; i < pNodes.getLength(); i++) {
            Element p = (Element) pNodes.item(i);
            StringBuilder buf = new StringBuilder();
            collectParagraphText(p, buf);
            String trim = buf.toString().trim();
            if (trim.startsWith("Name:") && anchorP == null) {
                anchorP = p;
                NodeList ts = p.getElementsByTagNameNS(W_NS, "t");
                for (int k = 0; k < ts.getLength(); k++) ts.item(k).setTextContent("");
            } else if (trim.startsWith("Designation: Shareholder")) {
                NodeList ts = p.getElementsByTagNameNS(W_NS, "t");
                for (int k = 0; k < ts.getLength(); k++) ts.item(k).setTextContent("");
            }
        }
        if (anchorP == null || anchorP.getParentNode() == null) return;

        Element tbl = doc.createElementNS(W_NS, "w:tbl");
        Element tblPr = doc.createElementNS(W_NS, "w:tblPr");
        Element tblCap = doc.createElementNS(W_NS, "w:tblCaption");
        tblCap.setAttributeNS(W_NS, "w:val", "SIGNATURES_2COL");
        tblPr.appendChild(tblCap);
        Element tblW = doc.createElementNS(W_NS, "w:tblW");
        tblW.setAttributeNS(W_NS, "w:w", "9000");
        tblW.setAttributeNS(W_NS, "w:type", "dxa");
        tblPr.appendChild(tblW);
        Element tblBorders = doc.createElementNS(W_NS, "w:tblBorders");
        for (String edge : List.of("top", "left", "bottom", "right", "insideH", "insideV")) {
            Element b = doc.createElementNS(W_NS, "w:" + edge);
            b.setAttributeNS(W_NS, "w:val", "none");
            b.setAttributeNS(W_NS, "w:sz", "0");
            b.setAttributeNS(W_NS, "w:space", "0");
            b.setAttributeNS(W_NS, "w:color", "auto");
            tblBorders.appendChild(b);
        }
        tblPr.appendChild(tblBorders);
        tbl.appendChild(tblPr);

        Element tr = doc.createElementNS(W_NS, "w:tr");
        tr.appendChild(buildIndemnitySignatureCell(doc, sig1Name));
        tr.appendChild(buildIndemnitySignatureCell(doc, sig2Name));
        tbl.appendChild(tr);

        anchorP.getParentNode().insertBefore(tbl, anchorP);
    }

    private void formatForm45bXml(Document doc) {
        NodeList pNodes = doc.getElementsByTagNameNS(W_NS, "p");
        for (int i = 0; i < pNodes.getLength(); i++) {
            Element p = (Element) pNodes.item(i);
            StringBuilder buf = new StringBuilder();
            collectParagraphText(p, buf);
            String trim = buf.toString().trim();
            if (trim.startsWith("†2.")
                    || trim.startsWith("*(i)")
                    || trim.startsWith("*(ii)")
                    || trim.startsWith("*(iii)")
                    || trim.startsWith("*(iv)")
                    || trim.startsWith("*(v)")
                    || trim.startsWith("*(vi)")) {
                applyStrikeToParagraphXml(doc, p);
            } else if (trim.contains("NRIC/Passport") || (trim.contains("NRIC") && trim.contains("Nationality:"))) {
                removeElementsByLocalNameNs(p, "strike");
                removeElementsByLocalNameNs(p, "dstrike");
            }
        }
    }

    private void applyStrikeToParagraphXml(Document doc, Element p) {
        NodeList children = p.getChildNodes();
        for (int k = 0; k < children.getLength(); k++) {
            Node child = children.item(k);
            if (child.getNodeType() != Node.ELEMENT_NODE || !"r".equals(child.getLocalName())) continue;
            Element rEl = (Element) child;
            Element rPr = null;
            NodeList rChildren = rEl.getChildNodes();
            for (int c = 0; c < rChildren.getLength(); c++) {
                Node rc = rChildren.item(c);
                if (rc.getNodeType() == Node.ELEMENT_NODE && "rPr".equals(rc.getLocalName())) {
                    rPr = (Element) rc;
                    break;
                }
            }
            if (rPr == null) {
                rPr = doc.createElementNS(W_NS, "w:rPr");
                if (rEl.getFirstChild() != null) {
                    rEl.insertBefore(rPr, rEl.getFirstChild());
                } else {
                    rEl.appendChild(rPr);
                }
            }
            if (rPr.getElementsByTagNameNS(W_NS, "strike").getLength() == 0) {
                rPr.appendChild(doc.createElementNS(W_NS, "w:strike"));
            }
        }
    }

    private void setParagraphRightAlignedXml(Document doc, Element p) {
        setParagraphAlignedXml(doc, p, "right");
    }

    private void setParagraphAlignedXml(Document doc, Element p, String align) {
        Element pPr = null;
        NodeList children = p.getChildNodes();
        for (int k = 0; k < children.getLength(); k++) {
            Node child = children.item(k);
            if (child.getNodeType() == Node.ELEMENT_NODE && "pPr".equals(child.getLocalName())) {
                pPr = (Element) child;
                break;
            }
        }
        if (pPr == null) {
            pPr = doc.createElementNS(W_NS, "w:pPr");
            if (p.getFirstChild() != null) {
                p.insertBefore(pPr, p.getFirstChild());
            } else {
                p.appendChild(pPr);
            }
        }
        Element jc = null;
        NodeList jcNodes = pPr.getElementsByTagNameNS(W_NS, "jc");
        if (jcNodes.getLength() > 0) {
            jc = (Element) jcNodes.item(0);
        } else {
            jc = doc.createElementNS(W_NS, "w:jc");
            pPr.appendChild(jc);
        }
        jc.setAttributeNS(W_NS, "w:val", align);
    }

    private void collectParagraphText(Node node, StringBuilder out) {
        if (node == null) return;
        if (node.getNodeType() == Node.ELEMENT_NODE && W_NS.equals(node.getNamespaceURI())) {
            String local = node.getLocalName();
            if ("t".equals(local)) {
                out.append(node.getTextContent());
                return;
            } else if ("br".equals(local)) {
                out.append('\n');
                return;
            }
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            collectParagraphText(children.item(i), out);
        }
    }

    private byte[] replacePlaceholdersInDocumentXml(byte[] xmlBytes, Map<String, String> replacements) throws Exception {
        return replacePlaceholdersInDocumentXml(xmlBytes, replacements, false);
    }

    private byte[] replacePlaceholdersInDocumentXml(byte[] xmlBytes, Map<String, String> replacements, boolean isForm45Header) throws Exception {
        return replacePlaceholdersInDocumentXml(xmlBytes, replacements, isForm45Header, null, null);
    }

    private byte[] replacePlaceholdersInDocumentXml(byte[] xmlBytes, Map<String, String> replacements, boolean isForm45Header, String templateKey, List<List<String>> tableDataRows) throws Exception {
        return replacePlaceholdersInDocumentXml(xmlBytes, replacements, isForm45Header, templateKey, tableDataRows, null);
    }

    private void setCellPlainText(Document doc, Element tc, String text) {
        setCellPlainText(doc, tc, text, false);
    }

    private void setCellPlainText(Document doc, Element tc, String text, boolean bold) {
        List<Element> cellPs = getDirectChildElements(tc, "p");
        Element p = !cellPs.isEmpty() ? cellPs.get(0) : null;
        if (p == null) {
            p = doc.createElementNS(W_NS, "w:p");
            tc.appendChild(p);
        }
        for (int i = 1; i < cellPs.size(); i++) {
            tc.removeChild(cellPs.get(i));
        }
        removeElementsByLocalNameNs(p, "b");
        removeElementsByLocalNameNs(p, "bCs");
        NodeList existingRuns = p.getElementsByTagNameNS(W_NS, "r");
        for (int i = existingRuns.getLength() - 1; i >= 0; i--) {
            Node r = existingRuns.item(i);
            if (r.getParentNode() == p) p.removeChild(r);
        }
        Element run = doc.createElementNS(W_NS, "w:r");
        if (bold) {
            Element rPr = doc.createElementNS(W_NS, "w:rPr");
            rPr.appendChild(doc.createElementNS(W_NS, "w:b"));
            run.appendChild(rPr);
        }
        Element t = doc.createElementNS(W_NS, "w:t");
        t.setAttribute("xml:space", "preserve");
        run.appendChild(t);
        p.appendChild(run);
        setParagraphTextSplittingNewlinesXml(doc, t, text != null ? text : "");
    }

    private List<Element> getDirectChildElements(Element parent, String localName) {
        List<Element> list = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n.getNodeType() == Node.ELEMENT_NODE && localName.equals(n.getLocalName())) {
                list.add((Element) n);
            }
        }
        return list;
    }

    private void replaceTableDataRows(Document doc, Element tbl, Element rowTemplate, int keepHeaderCount, List<List<String>> dataRows, boolean boldRows, String rowHeightDxa) {
        List<Element> existing = getDirectChildElements(tbl, "tr");
        for (int k = keepHeaderCount; k < existing.size(); k++) {
            tbl.removeChild(existing.get(k));
        }
        for (List<String> rowVals : dataRows) {
            Element newRow = (Element) rowTemplate.cloneNode(true);
            if (rowHeightDxa != null) {
                Element trPr = getDirectChildElements(newRow, "trPr").stream().findFirst().orElse(null);
                if (trPr == null) {
                    trPr = doc.createElementNS(W_NS, "w:trPr");
                    if (newRow.getFirstChild() != null) newRow.insertBefore(trPr, newRow.getFirstChild());
                    else newRow.appendChild(trPr);
                }
                removeElementsByLocalNameNs(trPr, "trHeight");
                Element trH = doc.createElementNS(W_NS, "w:trHeight");
                trH.setAttributeNS(W_NS, "w:val", rowHeightDxa);
                trPr.appendChild(trH);
            }
            List<Element> cells = getDirectChildElements(newRow, "tc");
            for (int col = 0; col < cells.size() && col < rowVals.size(); col++) {
                setCellPlainText(doc, cells.get(col), rowVals.get(col), boldRows);
            }
            tbl.appendChild(newRow);
        }
    }

    private void clearUnderscoreLinesInTableSignatureCellsXml(Document doc) {
        NodeList tbls = doc.getElementsByTagNameNS(W_NS, "tbl");
        for (int i = 0; i < tbls.getLength(); i++) {
            Element tbl = (Element) tbls.item(i);
            if (isBorderlessSigTable(tbl)) continue;
            List<Element> rows = getDirectChildElements(tbl, "tr");
            if (rows.size() < 2) continue;
            List<Element> hdrCells = getDirectChildElements(rows.get(0), "tc");
            Set<Integer> sigCols = new HashSet<>();
            for (int c = 0; c < hdrCells.size(); c++) {
                StringBuilder hb = new StringBuilder();
                collectParagraphText(hdrCells.get(c), hb);
                if (hb.toString().toLowerCase().contains("signature")) {
                    sigCols.add(c);
                }
            }
            if (sigCols.isEmpty()) continue;
            for (int r = 1; r < rows.size(); r++) {
                List<Element> cells = getDirectChildElements(rows.get(r), "tc");
                for (int colIdx : sigCols) {
                    if (colIdx >= cells.size()) continue;
                    StringBuilder cb = new StringBuilder();
                    collectParagraphText(cells.get(colIdx), cb);
                    if (cb.toString().trim().matches("^_+$")) {
                        setCellPlainText(doc, cells.get(colIdx), "", false);
                    }
                }
            }
        }
    }

    private void populateDriwTables(Document doc, Map<String, List<List<String>>> extraTables) {
        if (extraTables == null) return;
        NodeList pNodes = doc.getElementsByTagNameNS(W_NS, "p");
        for (int i = 0; i < pNodes.getLength(); i++) {
            Element p = (Element) pNodes.item(i);
            StringBuilder pb = new StringBuilder();
            collectParagraphText(p, pb);
            String pStr = pb.toString();
            if (pStr.contains("Name of Allottee") && pStr.contains("Number of Ordinary Shares")) {
                NodeList ts = p.getElementsByTagNameNS(W_NS, "t");
                for (int k = 0; k < ts.getLength(); k++) ts.item(k).setTextContent("");
            }
        }

        NodeList tbls = doc.getElementsByTagNameNS(W_NS, "tbl");
        for (int i = 0; i < tbls.getLength(); i++) {
            Element tbl = (Element) tbls.item(i);
            List<Element> rows = getDirectChildElements(tbl, "tr");
            if (rows.isEmpty()) continue;
            StringBuilder hdrBuf = new StringBuilder();
            for (Element c : getDirectChildElements(rows.get(0), "tc")) collectParagraphText(c, hdrBuf);
            String hdr = hdrBuf.toString();

            if (hdr.contains("Directors") && hdr.contains("Date of appointment") && rows.size() >= 2 && extraTables.containsKey("DRIW_DIRECTORS")) {
                replaceTableDataRows(doc, tbl, rows.get(1), 1, extraTables.get("DRIW_DIRECTORS"), false, null);
            } else if ((hdr.contains("Name of share holder") || hdr.contains("Name of Allottee")) && extraTables.containsKey("DRIW_ALLOTMENT")) {
                Element headerRow = rows.get(0);
                List<Element> hCells = getDirectChildElements(headerRow, "tc");
                if (hCells.size() >= 2) {
                    setCellPlainText(doc, hCells.get(0), "Name of Allottee", true);
                    setCellPlainText(doc, hCells.get(1), "Number of Ordinary Shares Issued and Allotted", true);
                }
                replaceTableDataRows(doc, tbl, headerRow, 1, extraTables.get("DRIW_ALLOTMENT"), false, null);
            } else if (hdr.contains("Directors") && hdr.contains("Signatures") && rows.size() >= 2 && extraTables.containsKey("DRIW_SIGNATURES")) {
                replaceTableDataRows(doc, tbl, rows.get(1), 1, extraTables.get("DRIW_SIGNATURES"), false, "680");
            }
        }
    }

    private String getTableHeaderRowText(Element tbl) {
        NodeList tblChildren = tbl.getChildNodes();
        for (int r = 0; r < tblChildren.getLength(); r++) {
            Node rNode = tblChildren.item(r);
            if (rNode.getNodeType() != Node.ELEMENT_NODE || !"tr".equals(rNode.getLocalName())) continue;
            Element firstTr = (Element) rNode;
            List<Element> cells = getDirectChildElements(firstTr, "tc");
            if (cells.size() < 4) return "";
            StringBuilder row0 = new StringBuilder();
            for (Element cell : cells) collectParagraphText(cell, row0);
            return row0.toString();
        }
        return "";
    }

    private boolean isConstitutionSubscriberTable(Element tbl) {
        String txt = getTableHeaderRowText(tbl);
        return txt.contains("Name of Shareholder") && (txt.contains("Number of Ordinary Shares") || txt.contains("Value of Ordinary Shares") || txt.contains("Number of Shares Allotted"));
    }

    private boolean isPoaShareholderTable(Element tbl) {
        String txt = getTableHeaderRowText(tbl);
        return txt.contains("Shareholder Name") && txt.contains("Identification No.");
    }

    private void populateDynamicDataTables(Document doc, String templateKey, List<List<String>> tableDataRows) {
        if (tableDataRows == null || tableDataRows.isEmpty()) return;
        NodeList tbls = doc.getElementsByTagNameNS(W_NS, "tbl");
        for (int i = 0; i < tbls.getLength(); i++) {
            Element tbl = (Element) tbls.item(i);
            boolean match = ("CONSTITUTION".equals(templateKey) && isConstitutionSubscriberTable(tbl))
                    || ("POWER_OF_ATTORNEY".equals(templateKey) && isPoaShareholderTable(tbl));
            if (!match) continue;

            List<Element> rows = getDirectChildElements(tbl, "tr");
            if (rows.size() < 2) continue;
            replaceTableDataRows(doc, tbl, rows.get(1), 1, tableDataRows, false, null);
        }
    }

    private byte[] replacePlaceholdersInDocumentXml(byte[] xmlBytes, Map<String, String> replacements, boolean isForm45Header, String templateKey, List<List<String>> tableDataRows, Map<String, List<List<String>>> extraTables) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document doc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes));

        List<String> sortedKeys = new ArrayList<>();
        if (replacements != null) {
            for (String k : replacements.keySet()) {
                if (k != null && !k.isEmpty()) sortedKeys.add(k);
            }
            // Match longest keys first so specific keys win over prefixes and replacements are non-overlapping
            sortedKeys.sort((a, b) -> Integer.compare(b.length(), a.length()));
        }

        NodeList paragraphs = doc.getElementsByTagNameNS(W_NS, "p");
        for (int i = 0; i < paragraphs.getLength(); i++) {
            Element p = (Element) paragraphs.item(i);
            NodeList tNodes = p.getElementsByTagNameNS(W_NS, "t");
            int n = tNodes.getLength();
            if (n == 0) continue;

            // Snapshot original <w:t> nodes and character spans before inserting line-break runs
            List<Element> origTNodes = new ArrayList<>(n);
            int[] runStarts = new int[n];
            int[] runEnds = new int[n];
            StringBuilder origFullBuf = new StringBuilder();
            for (int j = 0; j < n; j++) {
                Element tNode = (Element) tNodes.item(j);
                origTNodes.add(tNode);
                runStarts[j] = origFullBuf.length();
                String tTxt = tNode.getTextContent();
                if (tTxt != null) origFullBuf.append(tTxt);
                runEnds[j] = origFullBuf.length();
            }

            // Form 45 Director Declaration standalone signature block: place signature line above director name at right corner
            String origFull = origFullBuf.toString();
            if (isForm45Header && "Name of director".equals(origFull.trim())) {
                String dirName = replacements != null ? replacements.getOrDefault("Name of director", "Director") : "Director";
                Element firstT = origTNodes.get(0);
                firstT.setAttribute("xml:space", "preserve");
                firstT.setTextContent("Signature: ___________________________");
                for (int j = 1; j < n; j++) {
                    origTNodes.get(j).setTextContent("");
                }
                Node parentRun = firstT.getParentNode();
                if (parentRun != null) {
                    parentRun.appendChild(doc.createElementNS(W_NS, "w:br"));
                    Element nameT = doc.createElementNS(W_NS, "w:t");
                    nameT.setAttribute("xml:space", "preserve");
                    nameT.setTextContent(dirName != null ? dirName : "");
                    parentRun.appendChild(nameT);
                }
                setParagraphRightAlignedXml(doc, p);
                continue;
            }

            // Find all non-overlapping longest-key-first matches across the paragraph once so split placeholders are handled without re-scanning replacements
            if (!sortedKeys.isEmpty() && !origFull.isEmpty()) {
                List<int[]> matchRanges = new ArrayList<>();
                List<String> matchVals = new ArrayList<>();
                int idx = 0;
                int len = origFull.length();
                while (idx < len) {
                    String matched = null;
                    for (String key : sortedKeys) {
                        if (origFull.startsWith(key, idx)) {
                            matched = key;
                            break;
                        }
                    }
                    if (matched != null) {
                        matchRanges.add(new int[]{idx, idx + matched.length()});
                        String val = replacements.get(matched);
                        matchVals.add(val != null ? val : "");
                        idx += matched.length();
                    } else {
                        idx++;
                    }
                }
                if (!matchRanges.isEmpty()) {
                    for (int j = 0; j < n; j++) {
                        int rS = runStarts[j];
                        int rE = runEnds[j];
                        StringBuilder runBuf = new StringBuilder();
                        int pos = rS;
                        for (int m = 0; m < matchRanges.size(); m++) {
                            int mS = matchRanges.get(m)[0];
                            int mE = matchRanges.get(m)[1];
                            if (mE <= rS) continue;
                            if (mS >= rE) break;
                            if (mS > pos) {
                                runBuf.append(origFull, pos, mS);
                            }
                            if (mS >= rS && mS < rE) {
                                runBuf.append(matchVals.get(m));
                            }
                            pos = Math.min(rE, mE);
                        }
                        if (pos < rE) {
                            runBuf.append(origFull, pos, rE);
                        }
                        String updatedRun = runBuf.toString();
                        String prevRun = origTNodes.get(j).getTextContent();
                        if (!updatedRun.equals(prevRun)) {
                            setParagraphTextSplittingNewlinesXml(doc, origTNodes.get(j), updatedRun);
                        }
                    }
                }
            }

            StringBuilder finalBuf = new StringBuilder();
            collectParagraphText(p, finalBuf);
            String finalTrim = finalBuf.toString().trim();
            if (isForm45Header && (finalTrim.startsWith("(ba)") || finalTrim.startsWith("(bb)"))) {
                removeElementsByLocalNameNs(p, "strike");
                removeElementsByLocalNameNs(p, "dstrike");
            }
            if (isStruckParagraphText(finalTrim)) {
                applyStrikeToParagraphXml(doc, p);
            }
            if ("LETTER_OF_INDEMNITY".equals(templateKey) && finalTrim.startsWith("Designation: Shareholder")) {
                formatLabelPrefixBoldXml(doc, p, "Designation", finalTrim.substring("Designation".length()));
            }
            if ("IRREVOCABLE POWER OF ATTORNEY, AUTHORISATION AND UNDERTAKING".equalsIgnoreCase(finalTrim)) {
                applyBoldToParagraphXml(doc, p);
            }
        }

        if ("CONSTITUTION".equals(templateKey)) {
            mergeConstitutionSubClauseLabelsXml(doc);
        }
        if ("RONS_NOTICE".equals(templateKey)) {
            formatRonsNoticeXml(doc);
        }
        if ("RORC_NOTICE".equals(templateKey)) {
            formatRorcNoticeXml(doc);
        }
        if ("FORM_45B".equals(templateKey)) {
            formatForm45bXml(doc);
        }
        if ("LETTER_OF_INDEMNITY".equals(templateKey) && extraTables != null && extraTables.containsKey("INDEMNITY_SIGNATORIES")) {
            List<String> pair = extraTables.get("INDEMNITY_SIGNATORIES").get(0);
            formatLetterOfIndemnitySignatureXml(doc, pair.size() > 0 ? pair.get(0) : "", pair.size() > 1 ? pair.get(1) : "");
        }
        if ("DIRECTORS_RESOLUTION".equals(templateKey) && extraTables != null) {
            populateDriwTables(doc, extraTables);
        }

        if (tableDataRows != null && !tableDataRows.isEmpty()) {
            populateDynamicDataTables(doc, templateKey, tableDataRows);
        }

        // Remove underscore signature lines inside any bordered table boxes (leave blank space for signing)
        clearUnderscoreLinesInTableSignatureCellsXml(doc);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        TransformerFactory.newInstance().newTransformer().transform(new DOMSource(doc), new StreamResult(baos));
        return baos.toByteArray();
    }

    private String renderDocumentXmlToHtml(byte[] xmlBytes, boolean isForm45Header) {
        return renderDocumentXmlToHtml(xmlBytes, isForm45Header, false);
    }

    private String renderDocumentXmlToHtml(byte[] xmlBytes, boolean isForm45Header, boolean flattenTables) {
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
            boolean inBulletList = false;
            for (int i = 0; i < children.getLength(); i++) {
                Node node = children.item(i);
                if (node.getNodeType() != Node.ELEMENT_NODE) continue;
                Element el = (Element) node;
                String local = el.getLocalName();
                if ("p".equals(local)) {
                    StringBuilder rawBuf = new StringBuilder();
                    collectParagraphText(el, rawBuf);
                    String rawTrim = rawBuf.toString().trim();
                    if (rawTrim.startsWith("• ")) {
                        if (!inBulletList) {
                            html.append("<ul style=\"margin:6px 0 8px 22px;padding-left:0;list-style-type:disc;\">");
                            inBulletList = true;
                        }
                        String liText = rawTrim.substring(2).trim();
                        html.append("<li style=\"margin:4px 0;\">").append(esc(liText)).append("</li>");
                        continue;
                    }
                    if (inBulletList) {
                        html.append("</ul>");
                        inBulletList = false;
                    }
                    String pHtml = renderParagraphHtml(el, listCounters);
                    if (isForm45Header && i < 3 && pHtml.contains("CONSENT TO ACT AS DIRECTOR")) continue;
                    if (!pHtml.isEmpty()) html.append(pHtml);
                } else if ("tbl".equals(local)) {
                    if (inBulletList) {
                        html.append("</ul>");
                        inBulletList = false;
                    }
                    html.append(renderTableHtml(el, listCounters, flattenTables));
                }
            }
            if (inBulletList) {
                html.append("</ul>");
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
        StringBuilder text = new StringBuilder();
        collectParagraphText(p, text);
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
        boolean isBold = isParagraphAllBold(p);
        boolean hasStrikeXml = p.getElementsByTagNameNS(W_NS, "strike").getLength() > 0
                || p.getElementsByTagNameNS(W_NS, "dstrike").getLength() > 0;
        boolean isStrike = hasStrikeXml || isStruckParagraphText(raw);
        String style = "margin:6px 0;text-align:" + align + ";"
                + (isBold ? "font-weight:bold;" : "")
                + (isStrike ? "text-decoration:line-through;color:#64748b;" : "");
        String content;
        if (!isBold && raw.startsWith("Designation:") && p.getElementsByTagNameNS(W_NS, "b").getLength() > 0) {
            content = "<strong>" + esc(prefix + "Designation") + "</strong>" + esc(raw.substring("Designation".length())).replace("\n", "<br/>");
        } else {
            content = esc(prefix + raw).replace("\n", "<br/>");
        }
        if (isStrike) {
            content = "<span style=\"text-decoration:line-through;\">" + content + "</span>";
        }
        return "<p style=\"" + style + "\">" + content + "</p>";
    }

    private boolean isParagraphAllBold(Element p) {
        NodeList runs = p.getElementsByTagNameNS(W_NS, "r");
        boolean foundNonEmptyRun = false;
        for (int i = 0; i < runs.getLength(); i++) {
            Element run = (Element) runs.item(i);
            StringBuilder rTxt = new StringBuilder();
            NodeList ts = run.getElementsByTagNameNS(W_NS, "t");
            for (int j = 0; j < ts.getLength(); j++) {
                rTxt.append(ts.item(j).getTextContent());
            }
            if (rTxt.toString().trim().isEmpty()) continue;
            foundNonEmptyRun = true;
            NodeList bs = run.getElementsByTagNameNS(W_NS, "b");
            if (bs.getLength() == 0) return false;
            Element bEl = (Element) bs.item(0);
            String val = bEl.getAttributeNS(W_NS, "val");
            if ("0".equals(val) || "false".equalsIgnoreCase(val)) return false;
        }
        return foundNonEmptyRun;
    }

    private String renderTableHtml(Element tbl) {
        return renderTableHtml(tbl, null, false);
    }

    private boolean isBorderlessSigTable(Element tbl) {
        NodeList caps = tbl.getElementsByTagNameNS(W_NS, "tblCaption");
        for (int i = 0; i < caps.getLength(); i++) {
            String val = ((Element) caps.item(i)).getAttributeNS(W_NS, "val");
            if ("SIGNATURES_2COL".equals(val)) return true;
        }
        return false;
    }

    private String renderTableHtml(Element tbl, Map<String, Integer> listCounters, boolean flattenTables) {
        boolean isBorderlessSig = isBorderlessSigTable(tbl);
        boolean renderAsBorderedTable = !flattenTables || isConstitutionSubscriberTable(tbl);
        boolean isSubTable = flattenTables && renderAsBorderedTable;
        StringBuilder sb = new StringBuilder(isBorderlessSig
                ? "<table style=\"width:100%;border-collapse:collapse;margin:16px 0 8px 0;border:none;font-size:12.5px;\">"
                : (renderAsBorderedTable ? "<table style=\"width:100%;border-collapse:collapse;margin:14px 0;font-size:12.5px;\">" : ""));
        NodeList tblChildren = tbl.getChildNodes();
        int rowIdx = 0;
        for (int r = 0; r < tblChildren.getLength(); r++) {
            Node rNode = tblChildren.item(r);
            if (rNode.getNodeType() != Node.ELEMENT_NODE || !"tr".equals(rNode.getLocalName())) continue;
            Element tr = (Element) rNode;
            if (renderAsBorderedTable) sb.append("<tr>");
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
                        String ph = renderParagraphHtml((Element) child, flattenTables ? listCounters : null);
                        if (!ph.isEmpty()) cellHtml.append(ph);
                    } else if ("tbl".equals(local)) {
                        cellHtml.append(renderTableHtml((Element) child, listCounters, flattenTables));
                    }
                }
                if (!renderAsBorderedTable) {
                    sb.append(cellHtml);
                } else if (isBorderlessSig) {
                    sb.append("<td style=\"width:50%;border:none;padding:8px 16px 8px 0;vertical-align:top;\">")
                      .append(cellHtml.length() > 0 ? cellHtml : "&nbsp;")
                      .append("</td>");
                } else if (isSubTable && rowIdx == 0) {
                    sb.append("<th style=\"border:1px solid #cbd5e1;background:#f8fafc;padding:8px;vertical-align:middle;text-align:center;font-weight:bold;\">")
                      .append(cellHtml.length() > 0 ? cellHtml : "&nbsp;")
                      .append("</th>");
                } else if (isSubTable) {
                    sb.append("<td style=\"border:1px solid #cbd5e1;padding:10px 8px;vertical-align:middle;text-align:center;height:36px;\">")
                      .append(cellHtml.length() > 0 ? cellHtml : "&nbsp;")
                      .append("</td>");
                } else {
                    String emptyHeight = (cellHtml.length() == 0 && rowIdx > 0) ? "height:42px;padding:12px 8px;" : "padding:6px 8px;";
                    sb.append("<td style=\"border:1px solid #cbd5e1;").append(emptyHeight).append("vertical-align:top;\">")
                      .append(cellHtml.length() > 0 ? cellHtml : "&nbsp;")
                      .append("</td>");
                }
            }
            if (renderAsBorderedTable) sb.append("</tr>");
            rowIdx++;
        }
        if (renderAsBorderedTable) sb.append("</table>");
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

    private String formatFyeWithYear(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String s = raw.trim();
        if (s.matches("^\\d{4}-\\d{2}-\\d{2}$")) {
            try {
                LocalDate ld = LocalDate.parse(s);
                String monthName = ld.getMonth().name().charAt(0) + ld.getMonth().name().substring(1).toLowerCase();
                return ld.getDayOfMonth() + " " + monthName + " " + ld.getYear();
            } catch (Exception ignored) {}
        }
        return s;
    }

    private String extractFye(Map<String, Object> data, Onboarding ob) {
        List<String> candidates = new ArrayList<>();
        candidates.add(str(data, "financialYearEndLabel", ""));
        if (data.get("declaration") instanceof Map<?, ?> decl) {
            if (decl.get("fyeDate") != null) candidates.add(String.valueOf(decl.get("fyeDate")).trim());
            if (decl.get("financialYearEndLabel") != null) candidates.add(String.valueOf(decl.get("financialYearEndLabel")).trim());
            if (decl.get("fye") != null) candidates.add(String.valueOf(decl.get("fye")).trim());
        }
        if (ob != null && ob.getStep7FinalDeclaration() != null && ob.getStep7FinalDeclaration().getData() != null) {
            Map<String, Object> s7 = ob.getStep7FinalDeclaration().getData();
            candidates.add(str(s7, "financialYearEndLabel", ""));
            candidates.add(str(s7, "fyeDate", ""));
            candidates.add(str(s7, "financialYearEnd", ""));
        }
        candidates.add(str(data, "fyeDate", ""));
        candidates.add(str(data, "financialYearEnd", ""));
        candidates.add(str(data, "fye", ""));

        String dm = extractFyeDayMonth(data, ob);
        for (String c : candidates) {
            String formatted = formatFyeWithYear(c);
            if (formatted.isEmpty()) continue;
            if (formatted.matches(".*\\b\\d{4}\\b.*") && formatted.toLowerCase().startsWith(dm.toLowerCase())) {
                return formatted;
            }
        }
        int defaultYear = Math.max(2027, LocalDate.now().plusYears(1).getYear());
        return dm + " " + defaultYear;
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

    private String resolvePhone(Map<String, Object> m, String def) {
        if (m == null) return def;
        String p = str(m, "mobile", str(m, "phone", str(m, "phoneRaw", "")));
        if (!p.isEmpty()) return p;
        String cc = str(m, "phoneCountryCode", "");
        String num = str(m, "phoneNumber", "");
        String combined = (cc + " " + num).trim();
        return combined.isEmpty() ? def : combined;
    }

    private String formatTitleCaseAddress(String addr) {
        if (addr == null || addr.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(addr.length());
        boolean capNextLetter = true;
        for (int i = 0; i < addr.length(); i++) {
            char ch = addr.charAt(i);
            if (Character.isLetter(ch)) {
                if (capNextLetter) {
                    sb.append(Character.toUpperCase(ch));
                    capNextLetter = false;
                } else {
                    sb.append(Character.toLowerCase(ch));
                }
            } else {
                sb.append(ch);
                if (ch != '\'') {
                    capNextLetter = true;
                }
            }
        }
        return sb.toString();
    }

    private String formatFigureWithCommas(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String cleaned = raw.trim().replace(",", "");
        if (!cleaned.matches("^-?\\d+(?:\\.\\d+)?$")) return raw.trim();
        try {
            return formatFigureWithCommas(Double.parseDouble(cleaned));
        } catch (Exception e) {
            return raw.trim();
        }
    }

    private String formatFigureWithCommas(double val) {
        if (val == Math.floor(val) && !Double.isInfinite(val)) {
            return String.format(Locale.US, "%,d", (long) val);
        }
        return String.format(Locale.US, "%,.2f", val);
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
