package com.globalisor.backend.controller;

import com.globalisor.backend.model.DraftDocument;
import com.globalisor.backend.model.Requirement;
import com.globalisor.backend.repository.DraftDocumentRepository;
import com.globalisor.backend.repository.OnboardingRepository;
import com.globalisor.backend.repository.RequirementRepository;
import com.globalisor.backend.repository.UserRepository;
import com.globalisor.backend.service.EmailService;
import com.globalisor.backend.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

public class DocumentDraftingControllerTest {

    private String readDocxXml(String base64) throws Exception {
        byte[] bytes = Base64.getDecoder().decode(base64);
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if ("word/document.xml".equals(entry.getName())) {
                    return new String(zis.readAllBytes(), StandardCharsets.UTF_8);
                }
                zis.closeEntry();
            }
        }
        return "";
    }

    private void injectField(Object target, String name, Object val) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, val);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testForm45ConstitutionNdLetterAndNoDuplicateValues() throws Exception {
        String today = LocalDate.now().toString();
        Map<String, Object> dir = new LinkedHashMap<>();
        dir.put("fullName", "SAPNA BHATIA");
        dir.put("idType", "Passport");
        dir.put("idNumber", "RA6424760");
        dir.put("nationality", "SINGAPOREAN");
        dir.put("dateOfBirth", "1990-05-12");
        dir.put("residentialAddress", "11 Stonybrook Tce, NSW 2153");
        dir.put("mobile", "+61 876545678");
        dir.put("isNominee", false);

        Map<String, Object> sh = new LinkedHashMap<>();
        sh.put("fullName", "SAPNA BHATIA");
        sh.put("idNumber", "RA6424760");
        sh.put("nationality", "SINGAPOREAN");
        sh.put("dateOfBirth", "1990-05-12");
        sh.put("residentialAddress", "11 Stonybrook Tce, NSW 2153");
        sh.put("shares", 1000);
        sh.put("sharePercent", 100);

        Map<String, Object> reqData = new LinkedHashMap<>();
        reqData.put("companyName", "ACME TEST PTE. LTD.");
        reqData.put("directors", List.of(dir));
        reqData.put("shareholders", List.of(sh));
        reqData.put("needNomineeDirector", false);

        Requirement req = new Requirement();
        req.setId("req-test-1");
        req.setApplicationReferenceNo("SRV-9001");
        req.setData(reqData);

        RequirementRepository reqRepo = (RequirementRepository) Proxy.newProxyInstance(
                RequirementRepository.class.getClassLoader(),
                new Class<?>[]{RequirementRepository.class},
                (proxy, method, args) -> "findById".equals(method.getName()) ? Optional.of(req) : null
        );
        DraftDocumentRepository draftRepo = (DraftDocumentRepository) Proxy.newProxyInstance(
                DraftDocumentRepository.class.getClassLoader(),
                new Class<?>[]{DraftDocumentRepository.class},
                (proxy, method, args) -> {
                    if ("findByRequirementIdOrderByCreatedAtAsc".equals(method.getName())) return Collections.emptyList();
                    if ("saveAll".equals(method.getName())) return args[0];
                    return null;
                }
        );
        OnboardingRepository obRepo = (OnboardingRepository) Proxy.newProxyInstance(
                OnboardingRepository.class.getClassLoader(),
                new Class<?>[]{OnboardingRepository.class},
                (proxy, method, args) -> Optional.empty()
        );
        UserRepository userRepo = (UserRepository) Proxy.newProxyInstance(
                UserRepository.class.getClassLoader(),
                new Class<?>[]{UserRepository.class},
                (proxy, method, args) -> Optional.empty()
        );

        DocumentDraftingController controller = new DocumentDraftingController();
        injectField(controller, "requirementRepository", reqRepo);
        injectField(controller, "draftDocumentRepository", draftRepo);
        injectField(controller, "onboardingRepository", obRepo);
        injectField(controller, "userRepository", userRepo);
        injectField(controller, "notificationService", new NotificationService());
        injectField(controller, "emailService", new EmailService());

        // 1. Non-ND flow
        ResponseEntity<?> resNonNd = controller.generateDraftPack("req-test-1", Map.of("createdBy", "Admin"));
        assertEquals(200, resNonNd.getStatusCode().value());
        List<DraftDocument> nonNdDocs = (List<DraftDocument>) resNonNd.getBody();
        assertNotNull(nonNdDocs);

        DraftDocument form45 = nonNdDocs.stream().filter(d -> "FORM_45".equals(d.getTemplateKey())).findFirst().orElseThrow();
        String form45Html = form45.getHtmlContent();
        for (String marker : List.of("[Struck off — Not Applicable]", "(state language/dialect)", "by…………………………………………………", "(state name)", "NRIC / Passport NO: RA6424760")) {
            assertTrue(form45Html.contains(marker), "Missing struck marker: " + marker);
            int idx = form45Html.indexOf(marker);
            int pStart = form45Html.lastIndexOf("<p ", idx);
            assertTrue(pStart >= 0 && form45Html.substring(pStart, idx).contains("line-through"), "Expected strikethrough for: " + marker);
        }

        int baIdx = form45Html.indexOf("(ba)");
        int baPStart = form45Html.lastIndexOf("<p ", baIdx);
        assertTrue(baIdx > 0 && baPStart >= 0 && !form45Html.substring(baPStart, baIdx).contains("line-through"), "Form 45 clause (ba) must not have strikethrough");
        int bbIdx = form45Html.indexOf("(bb)");
        int bbPStart = form45Html.lastIndexOf("<p ", bbIdx);
        assertTrue(bbIdx > 0 && bbPStart >= 0 && !form45Html.substring(bbPStart, bbIdx).contains("line-through"), "Form 45 clause (bb) must not have strikethrough");

        assertFalse(form45Html.contains("[Struck off] I am a Nominee Director"));
        assertFalse(form45Html.contains("my nominator is N/A"));
        assertTrue(form45Html.contains("I am a Nominee Director and my nominator is __________________"));
        assertTrue(form45Html.contains("Signature: ___________________________<br/>SAPNA BHATIA"));
        int sigIdx = form45Html.indexOf("Signature: ___________________________<br/>SAPNA BHATIA");
        int sigPStart = form45Html.lastIndexOf("<p ", sigIdx);
        assertTrue(sigPStart >= 0 && form45Html.substring(sigPStart, sigIdx).contains("text-align:right"));

        String form45Xml = readDocxXml(form45.getDocxBase64());
        assertTrue(form45Xml.contains("<w:strike"));

        // Constitution checks
        DraftDocument constitution = nonNdDocs.stream().filter(d -> "CONSTITUTION".equals(d.getTemplateKey())).findFirst().orElseThrow();
        String constHtml = constitution.getHtmlContent();
        int firstTbl = constHtml.indexOf("<table");
        assertTrue(firstTbl >= 0, "Expected subscriber table in Constitution");
        assertEquals(-1, constHtml.indexOf("<table", firstTbl + 6), "Expected ONLY subscriber table, no clause layout tables");
        assertTrue(constHtml.contains("<th ") && constHtml.contains("Value of Ordinary Shares"));
        assertTrue(constHtml.contains("<td ") && constHtml.contains("SAPNA BHATIA") && constHtml.contains("1000") && constHtml.contains("Ordinary") && constHtml.contains("SGD"));
        assertFalse(constHtml.contains("ACME TEST PTE. LTD.."));
        assertFalse(constHtml.contains(">(a)</p>"), "Constitution sub-clause (a) should not stand alone on its own line");
        assertFalse(constHtml.contains(">(b)</p>"), "Constitution sub-clause (b) should not stand alone on its own line");
        assertTrue(constHtml.contains("text-align:left;\">(a) expressions referring to writing include"), "Constitution sub-clause (a) should appear inline at left of its sentence");
        assertTrue(constHtml.contains("text-align:left;\">(b) words or expressions contained in this Constitution"), "Constitution sub-clause (b) should appear inline at left of its sentence");

        // 2. ND flow (covers Nominee Director Letter + all other ND templates)
        reqData.put("needNomineeDirector", true);
        ResponseEntity<?> resNd = controller.generateDraftPack("req-test-1", Map.of("createdBy", "Admin"));
        List<DraftDocument> ndDocs = (List<DraftDocument>) resNd.getBody();
        assertNotNull(ndDocs);

        DraftDocument ndLetter = ndDocs.stream().filter(d -> "NOMINEE_DIRECTOR_LETTER".equals(d.getTemplateKey())).findFirst().orElseThrow();
        String ndHtml = ndLetter.getHtmlContent();
        int declIdx = ndHtml.indexOf("hereby declare and confirm");
        assertTrue(declIdx > 0);
        int declPStart = ndHtml.lastIndexOf("<p ", declIdx);
        assertFalse(ndHtml.substring(declPStart, declIdx).contains("font-weight:bold"), "Nominee Director declaration paragraph must not be bold");

        // Register of Nominee Director checks: Particulars of Nominator captured completely and only once
        DraftDocument regNd = ndDocs.stream().filter(d -> "REGISTER_NOMINEE_DIRECTOR".equals(d.getTemplateKey())).findFirst().orElseThrow();
        String regHtml = regNd.getHtmlContent();
        assertTrue(regHtml.contains("Nationality: SINGAPOREAN"));
        assertTrue(regHtml.contains("Date of birth: 1990-05-12"));
        assertTrue(regHtml.contains("Alias: N/A"));
        assertFalse(regHtml.contains("SAPNA BHATIA SAPNA BHATIA"));
        assertFalse(regHtml.contains("+61 876545678 +61 876545678"));

        // Letter of Indemnity for ND checks: 4 indemnifying-party lines must always appear as bullet points
        DraftDocument indemnity = ndDocs.stream().filter(d -> "LETTER_OF_INDEMNITY".equals(d.getTemplateKey())).findFirst().orElseThrow();
        String indHtml = indemnity.getHtmlContent();
        assertTrue(indHtml.contains("<ul "), "Letter of Indemnity should wrap the 4 indemnifying parties in a bullet list");
        assertTrue(indHtml.contains("<li style=\"margin:4px 0;\">ACME TEST PTE. LTD.;</li>"));
        assertTrue(indHtml.contains("<li style=\"margin:4px 0;\">the shareholders of the Company;</li>"));
        assertTrue(indHtml.contains("<li style=\"margin:4px 0;\">the ultimate beneficial owners of the Company; and</li>"));
        assertTrue(indHtml.contains("<li style=\"margin:4px 0;\">any person exercising ultimate control over the Company,</li>"));
        String indXml = readDocxXml(indemnity.getDocxBase64());
        assertTrue(indXml.contains("• ACME TEST PTE. LTD.;") && indXml.contains("• the shareholders of the Company;"));
        assertTrue(indHtml.contains("Name: SAPNA BHATIA") && indHtml.contains("<strong>Designation</strong>: Shareholder"));
        int desIdx = indHtml.indexOf("<strong>Designation</strong>: Shareholder");
        int desPStart = indHtml.lastIndexOf("<p ", desIdx);
        assertTrue(desIdx > 0 && desPStart >= 0 && !indHtml.substring(desPStart, desIdx).contains("font-weight:bold"), "Letter of Indemnity ': Shareholder' must not be bold; only 'Designation' word should be bold");
        assertFalse(indHtml.contains("SAPNA BHATIADesignation:"));
        assertFalse(indHtml.contains("SHAREHOLDER"));

        // Power of Attorney checks: bold main title + PARTIES moved below Date
        DraftDocument poa = nonNdDocs.stream().filter(d -> "POWER_OF_ATTORNEY".equals(d.getTemplateKey())).findFirst().orElseThrow();
        String poaHtml = poa.getHtmlContent();
        int poaTitleIdx = poaHtml.indexOf("IRREVOCABLE POWER OF ATTORNEY, AUTHORISATION AND UNDERTAKING");
        assertTrue(poaTitleIdx > 0);
        int poaTitleP = poaHtml.lastIndexOf("<p ", poaTitleIdx);
        assertTrue(poaHtml.substring(poaTitleP, poaTitleIdx).contains("font-weight:bold"), "POA title must be bold");
        assertTrue(poaHtml.contains("Date: " + today + "<br/><br/>PARTIES"), "PARTIES should appear below Date");
        assertFalse(poaHtml.contains(today + "PARTIES"));
        assertFalse(poaHtml.contains(today + " _"), "Filled Date line should not keep trailing underscores");
        assertFalse(poaHtml.contains("Date: " + today + " _"), "Date value should not keep trailing underscores");
        assertFalse(poaHtml.contains("Schedule A — Shareholders Execution"), "Schedule A — Shareholders Execution section should be removed");
        assertTrue(poaHtml.contains("EXECUTED BY THE SHAREHOLDERS"));
        int execTblIdx = poaHtml.indexOf("Identification No. / Passport No.");
        assertTrue(execTblIdx > 0 && poaHtml.indexOf("SAPNA BHATIA", execTblIdx) > execTblIdx && poaHtml.indexOf("RA6424760", execTblIdx) > execTblIdx, "Shareholder details must fill the EXECUTED BY THE SHAREHOLDERS table");
        String poaXml = readDocxXml(poa.getDocxBase64());
        assertTrue(poaXml.contains("SAPNA BHATIA") && poaXml.contains("RA6424760"));

        // Nominee Director Agreement checks: Client side signs (SAPNA BHATIA), and Name + Director are on separate lines
        DraftDocument ndAgr = ndDocs.stream().filter(d -> "NOMINEE_DIRECTOR_AGREEMENT".equals(d.getTemplateKey())).findFirst().orElseThrow();
        assertEquals("SAPNA BHATIA", ndAgr.getSignerName());
        String ndAgrHtml = ndAgr.getHtmlContent();
        assertTrue(ndAgrHtml.contains("SAPNA BHATIA<br/>Director"), "Client director name and title should appear one by one below");
        assertTrue(ndAgrHtml.contains("Piyush Kumar Chaplot<br/>Director"), "Service provider director name and title should appear one by one below");
        assertFalse(ndAgrHtml.contains("ChaplotDirector"));
        assertFalse(ndAgrHtml.contains("BHATIADirector"));

        // No duplicate field values across ALL generated documents
        List<DraftDocument> allDocs = new ArrayList<>();
        allDocs.addAll(nonNdDocs);
        allDocs.addAll(ndDocs);
        for (DraftDocument doc : allDocs) {
            String html = doc.getHtmlContent() != null ? doc.getHtmlContent() : "";
            String xml = readDocxXml(doc.getDocxBase64());
            for (String haystack : List.of(html, xml)) {
                assertFalse(haystack.contains("SINGAPOREAN SINGAPOREAN"), doc.getTitle() + " duplicated nationality");
                assertFalse(haystack.contains(today + " " + today), doc.getTitle() + " duplicated date");
                assertFalse(haystack.contains("RA6424760 RA6424760"), doc.getTitle() + " duplicated passport");
                assertFalse(haystack.contains("1990-05-12 1990-05-12"), doc.getTitle() + " duplicated DOB");
                assertFalse(haystack.contains("11 Stonybrook Tce, NSW 2153 11 Stonybrook Tce, NSW 2153"), doc.getTitle() + " duplicated address");
            }
        }
    }
}
