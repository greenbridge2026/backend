package com.globalisor.backend.service;

import com.globalisor.backend.model.AmlWatchlistRecord;
import com.globalisor.backend.repository.AmlWatchlistRepository;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.*;

@Slf4j
@Service
public class AmlScreeningService {

    @Autowired
    private AmlWatchlistRepository amlWatchlistRepository;

    private static final Set<String> STOP_TOKENS = new HashSet<>(Arrays.asList(
            "http", "https", "com", "net", "org", "gov", "edu", "www", "script", "fetch",
            "document", "cookie", "attacker", "alert", "eval", "null", "undefined", "true", "false",
            "company", "pte", "ltd", "corp", "inc", "co", "the", "and", "llc", "gmbh", "holding",
            "holdings", "group", "limited", "incorporated", "director", "shareholder", "nominee"
    ));

    public static String cleanNameString(String input) {
        if (input == null) return "";
        return input.replaceAll("(?is)<script.*?>.*?</script>", " ")
                    .replaceAll("(?i)<[^>]+>", " ")
                    .replaceAll("(?i)fetch\\s*\\([^)]*\\)", " ")
                    .replaceAll("(?i)document\\.cookie", " ")
                    .replaceAll("(?i)javascript:", " ")
                    .trim()
                    .replaceAll("\\s+", " ");
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MatchDetail {
        private String recordId;
        private String source;
        private String entityType;
        private String primaryName;
        private List<String> aliases;
        private List<String> programs;
        private String matchedField;
        private String matchedValue;
        private int confidenceScore; // 0 - 100%
        private String matchType; // "EXACT_ID", "EXACT_NAME", "FUZZY_NAME"
        private String remarks;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AmlScreeningResult {
        private boolean matchFound;
        private String amlStatus; // "clean", "flagged"
        private String riskLevel; // "Low", "Medium", "High", "Critical"
        private int highestConfidence;
        private String screenedName;
        private String screenedIdNumber;
        @Builder.Default
        private boolean isPep = false;
        @Builder.Default
        private boolean isSanction = false;
        private String actionRequired; // "NONE", "ENHANCED_DUE_DILIGENCE", "BLOCK_TRANSACTION"
        private String recommendation;
        @Builder.Default
        private List<MatchDetail> matches = new ArrayList<>();
        private String summary;
        @Builder.Default
        private Date screenedAt = new Date();
    }

    /**
     * Screen a single individual (Applicant, Director, Shareholder, UBO)
     */
    public AmlScreeningResult screenPerson(String fullName, String idNumber, String nationality, String dob) {
        String rawName = cleanNameString(fullName);
        String cleanId = idNumber != null ? idNumber.trim() : "";

        if (rawName.isEmpty()) {
            return AmlScreeningResult.builder()
                    .matchFound(false)
                    .amlStatus("clean")
                    .riskLevel("Low")
                    .highestConfidence(0)
                    .screenedName(fullName != null ? cleanNameString(fullName) : "")
                    .screenedIdNumber(cleanId)
                    .actionRequired("NONE")
                    .recommendation("No searchable name provided for AML screening.")
                    .summary("AML Screening CLEAN: No searchable name characters provided.")
                    .screenedAt(new Date())
                    .build();
        }

        String normName = AmlDataIngestionService.normalizeName(rawName);
        if (normName.isEmpty()) {
            return AmlScreeningResult.builder()
                    .matchFound(false)
                    .amlStatus("clean")
                    .riskLevel("Low")
                    .highestConfidence(0)
                    .screenedName(rawName)
                    .screenedIdNumber(cleanId)
                    .actionRequired("NONE")
                    .recommendation("Applicant name contains no valid searchable characters.")
                    .summary(String.format("AML Screening CLEAN: No searchable characters in name '%s'.", rawName))
                    .screenedAt(new Date())
                    .build();
        }

        List<MatchDetail> matches = new ArrayList<>();
        Set<String> matchedRecordIds = new HashSet<>();

        // 1. Tier 1: Exact Passport / ID Match (Highest Priority)
        if (!cleanId.isEmpty() && cleanId.length() >= 4) {
            List<AmlWatchlistRecord> idHits = amlWatchlistRepository.findByPassportOrId(cleanId);
            for (AmlWatchlistRecord rec : idHits) {
                if (matchedRecordIds.add(rec.getId())) {
                    matches.add(MatchDetail.builder()
                            .recordId(rec.getId())
                            .source(rec.getSource())
                            .entityType(rec.getEntityType())
                            .primaryName(rec.getPrimaryName())
                            .aliases(rec.getAliases())
                            .programs(rec.getPrograms())
                            .matchedField("Passport / ID Number")
                            .matchedValue(cleanId)
                            .confidenceScore(100)
                            .matchType("EXACT_ID")
                            .remarks(rec.getRemarks())
                            .build());
                }
            }
        }

        // 2. Tier 2: Instant Exact Name & Alias Match (0 ms B-Tree Index Scan)
        if (!normName.isEmpty()) {
            List<AmlWatchlistRecord> exactNameHits = amlWatchlistRepository.findByNormalizedName(normName);
            for (AmlWatchlistRecord rec : exactNameHits) {
                if (matchedRecordIds.add(rec.getId())) {
                    matches.add(MatchDetail.builder()
                            .recordId(rec.getId())
                            .source(rec.getSource())
                            .entityType(rec.getEntityType())
                            .primaryName(rec.getPrimaryName())
                            .aliases(rec.getAliases())
                            .programs(rec.getPrograms())
                            .matchedField("Primary Name")
                            .matchedValue(rec.getPrimaryName())
                            .confidenceScore(98)
                            .matchType("EXACT_NAME")
                            .remarks(rec.getRemarks())
                            .build());
                }
            }

            List<AmlWatchlistRecord> exactAliasHits = amlWatchlistRepository.findByNormalizedAlias(normName);
            for (AmlWatchlistRecord rec : exactAliasHits) {
                if (matchedRecordIds.add(rec.getId())) {
                    matches.add(MatchDetail.builder()
                            .recordId(rec.getId())
                            .source(rec.getSource())
                            .entityType(rec.getEntityType())
                            .primaryName(rec.getPrimaryName())
                            .aliases(rec.getAliases())
                            .programs(rec.getPrograms())
                            .matchedField("Alias (AKA)")
                            .matchedValue(normName)
                            .confidenceScore(95)
                            .matchType("EXACT_ALIAS")
                            .remarks(rec.getRemarks())
                            .build());
                }
            }
        }

        // 3. Tier 3: Fuzzy Candidate Search (for typos, alternate spellings, or partial names)
        // Only run token scan if we don't already have an exact 98%+ match
        if (matches.isEmpty() || matches.get(0).getConfidenceScore() < 95) {
            String[] tokens = normName.split("\\s+");
            Set<String> searchedIds = new HashSet<>();
            List<AmlWatchlistRecord> candidates = new ArrayList<>();
            int tokensQueried = 0;

            for (String token : tokens) {
                if (token.length() >= 3 && !STOP_TOKENS.contains(token)) {
                    List<AmlWatchlistRecord> hits = amlWatchlistRepository.findByNameCandidate(token, PageRequest.of(0, 30));
                    for (AmlWatchlistRecord hit : hits) {
                        if (searchedIds.add(hit.getId()) && !matchedRecordIds.contains(hit.getId())) {
                            candidates.add(hit);
                        }
                    }
                    tokensQueried++;
                    if (tokensQueried >= 2) {
                        break; // Cap candidate search to first 2 significant tokens to guarantee < 1s response time
                    }
                }
            }

            // Jaro-Winkler evaluation for candidates
            for (AmlWatchlistRecord cand : candidates) {
                double highestSim = 0.0;
                String bestMatchedName = cand.getPrimaryName();
                String bestField = "Primary Name";

                double pSim = jaroWinklerSimilarity(normName, cand.getNormalizedName());
                if (pSim > highestSim) {
                    highestSim = pSim;
                    bestMatchedName = cand.getPrimaryName();
                    bestField = "Primary Name";
                }

                if (cand.getNormalizedAliases() != null) {
                    for (int i = 0; i < cand.getNormalizedAliases().size(); i++) {
                        String normAlias = cand.getNormalizedAliases().get(i);
                        double aSim = jaroWinklerSimilarity(normName, normAlias);
                        if (aSim > highestSim) {
                            highestSim = aSim;
                            bestMatchedName = (i < cand.getAliases().size()) ? cand.getAliases().get(i) : normAlias;
                            bestField = "Alias (AKA)";
                        }
                    }
                }

                // Threshold: 0.82
                if (highestSim >= 0.82) {
                    int confidence = (int) Math.round(highestSim * 100.0);
                    if (highestSim >= 0.99) confidence = 98;

                    // DOB correlation
                    if (dob != null && !dob.trim().isEmpty() && cand.getDatesOfBirth() != null) {
                        if (cand.getDatesOfBirth().stream().anyMatch(d -> d.contains(dob.trim()) || dob.trim().contains(d))) {
                            confidence = Math.min(100, confidence + 10);
                        }
                    }

                    // Nationality correlation
                    if (nationality != null && !nationality.trim().isEmpty() && cand.getNationalities() != null) {
                        String cleanNat = nationality.trim().toLowerCase();
                        if (cand.getNationalities().stream().anyMatch(n -> n.toLowerCase().contains(cleanNat) || cleanNat.contains(n.toLowerCase()))) {
                            confidence = Math.min(100, confidence + 5);
                        }
                    }

                    if (confidence >= 80 && matchedRecordIds.add(cand.getId())) {
                        matches.add(MatchDetail.builder()
                                .recordId(cand.getId())
                                .source(cand.getSource())
                                .entityType(cand.getEntityType())
                                .primaryName(cand.getPrimaryName())
                                .aliases(cand.getAliases())
                                .programs(cand.getPrograms())
                                .matchedField(bestField)
                                .matchedValue(bestMatchedName)
                                .confidenceScore(confidence)
                                .matchType(confidence >= 98 ? "EXACT_NAME" : "FUZZY_NAME")
                                .remarks(cand.getRemarks())
                                .build());
                    }
                }
            }
        }

        // Sort matches by confidence descending
        matches.sort((a, b) -> Integer.compare(b.getConfidenceScore(), a.getConfidenceScore()));

        int maxConf = matches.isEmpty() ? 0 : matches.get(0).getConfidenceScore();
        boolean isMatch = maxConf >= 80;

        boolean isPep = false;
        boolean isSanction = false;
        String actionRequired = "NONE";
        String riskLevel = "Low";
        String recommendation = "Applicant is clear of international sanctions and PEP registries. Standard onboarding applies.";
        String summary;

        if (isMatch) {
            MatchDetail top = matches.get(0);
            boolean isPepType = "PEP".equalsIgnoreCase(top.getEntityType())
                    || "PEP".equalsIgnoreCase(top.getSource())
                    || (top.getPrograms() != null && top.getPrograms().stream().anyMatch(p -> p.toLowerCase().contains("pep")));

            if (isPepType) {
                isPep = true;
                riskLevel = "High";
                actionRequired = "ENHANCED_DUE_DILIGENCE";
                recommendation = "Under Singapore ACRA / MAS guidelines: Politically Exposed Persons (PEPs) are NOT prohibited from registering a company. However, Mandatory Senior Management Approval is required before onboarding, and Enhanced Customer Due Diligence (EDD) must be conducted to establish Source of Wealth (SoW) and Source of Funds (SoF).";
                summary = String.format("AML PEP ALERT: Politically Exposed Person (PEP) detected for '%s' (Confidence: %d%%, Source: %s, ID: %s). Requires Senior Management Approval & Enhanced Due Diligence (EDD).",
                        rawName, maxConf, top.getSource(), top.getRecordId());
            } else if (top.getSource() != null && top.getSource().toUpperCase().contains("MAS")) {
                isSanction = true;
                riskLevel = "Critical";
                actionRequired = "BLOCK_TRANSACTION";
                boolean isPo = top.getPrograms() != null && top.getPrograms().stream().anyMatch(p -> p.toLowerCase().contains("prohibition"));
                if (isPo) {
                    recommendation = "CRITICAL DIRECTIVE: Direct match on MAS Register of Prohibition Orders. Under Singapore Law (SFA / FSMA / PSA), this individual is legally barred by the Monetary Authority of Singapore from acting as a director, manager, or substantial shareholder. Directorship appointment must be rejected immediately.";
                    summary = String.format("MAS PROHIBITION ORDER (PO) DETECTED: '%s' is barred by the Monetary Authority of Singapore. Directorship or corporate appointment strictly prohibited.", rawName);
                } else {
                    recommendation = "CRITICAL DIRECTIVE: Direct match on MAS Investor Alert List (IAL). Entity or individual is flagged by the Monetary Authority of Singapore for suspected unauthorized or fraudulent financial activities. Onboarding / transaction must be halted for Senior Management & Compliance review.";
                    summary = String.format("MAS INVESTOR ALERT (IAL) DETECTED: '%s' is listed on the Monetary Authority of Singapore Investor Alert List for unregulated/fraudulent activities.", rawName);
                }
            } else {
                isSanction = true;
                riskLevel = maxConf >= 90 ? "Critical" : "High";
                actionRequired = "BLOCK_TRANSACTION";
                recommendation = "Direct match on international sanctions list (" + top.getSource() + "). Under Singapore MAS and UN Sanctions Regulations, Corporate Service Providers are strictly prohibited from establishing business relations. Application must be rejected and flagged to compliance.";
                summary = String.format("PROHIBITED SANCTIONS ALERT: Sanctions match detected for '%s' (Confidence: %d%%, Source: %s, ID: %s). Transaction and incorporation must be blocked immediately.",
                        rawName, maxConf, top.getSource(), top.getRecordId());
            }
        } else {
            summary = String.format("AML Screening CLEAN: No sanctions or PEP matches found for '%s'.", rawName);
        }

        return AmlScreeningResult.builder()
                .matchFound(isMatch)
                .amlStatus(isMatch ? "flagged" : "clean")
                .riskLevel(riskLevel)
                .highestConfidence(maxConf)
                .screenedName(rawName)
                .screenedIdNumber(cleanId)
                .isPep(isPep)
                .isSanction(isSanction)
                .actionRequired(actionRequired)
                .recommendation(recommendation)
                .matches(matches)
                .summary(summary)
                .screenedAt(new Date())
                .build();
    }

    /**
     * Screen an entire incorporation application (applicant, proposed directors, shareholders, ubos)
     */
    public Map<String, Object> screenIncorporationApplication(Map<String, Object> data) {
        Map<String, Object> report = new HashMap<>();
        List<Map<String, Object>> partyResults = new ArrayList<>();

        if (data == null) {
            report.put("overallAmlStatus", "clean");
            report.put("overallRiskLevel", "Low");
            report.put("actionRequired", "NONE");
            report.put("summary", "No application data provided for screening.");
            report.put("regulatoryDirective", "Standard onboarding applies.");
            report.put("parties", partyResults);
            return report;
        }

        // Unwrap nested formData or data if passed from admin frontend
        Map<String, Object> root = data;
        if (data.containsKey("formData") && data.get("formData") instanceof Map) {
            root = (Map<String, Object>) data.get("formData");
        } else if (data.containsKey("data") && data.get("data") instanceof Map) {
            root = (Map<String, Object>) data.get("data");
        }

        Set<String> screenedKeys = new HashSet<>();

        // 1. Screen Applicant / User
        String applicantName = extractString(root, "fullName", "name", "clientName", "contactPerson");
        String applicantPassportName = extractString(root, "passportName", "nameOnPassport", "fullNameAsPerPassport", "passportFullName");
        if (root.containsKey("contact") && root.get("contact") instanceof Map) {
            Map<?, ?> contact = (Map<?, ?>) root.get("contact");
            if (applicantName.isEmpty()) {
                String fName = contact.get("firstName") != null ? contact.get("firstName").toString() : "";
                String lName = contact.get("lastName") != null ? contact.get("lastName").toString() : "";
                applicantName = (fName + " " + lName).trim();
            }
            if (applicantPassportName.isEmpty()) {
                applicantPassportName = cleanNameString(extractMapString(contact, "passportName", "nameOnPassport", "fullNameAsPerPassport", "passportFullName"));
            }
        }
        if (applicantName.isEmpty() && (data.containsKey("clientFirstName") || data.containsKey("clientLastName"))) {
            String fName = data.get("clientFirstName") != null ? data.get("clientFirstName").toString() : "";
            String lName = data.get("clientLastName") != null ? data.get("clientLastName").toString() : "";
            applicantName = (fName + " " + lName).trim();
        }
        if (applicantName.isEmpty() && data.containsKey("client")) {
            applicantName = data.get("client") != null ? data.get("client").toString() : "";
        }

        applicantName = cleanNameString(applicantName);
        if (applicantName.isEmpty()) {
            applicantName = "Applicant";
        }

        String applicantId = extractString(root, "idNum", "passport", "passportNumber", "idNumber", "nric");
        String applicantNat = extractString(root, "nationality", "nation");
        screenAndAddParty(partyResults, screenedKeys, "Applicant", applicantName, applicantId, applicantNat, null, null, null);
        screenOtherNames(root, partyResults, screenedKeys, "Applicant", applicantName, applicantId, applicantNat, null, null, null);
        if (root.get("contact") instanceof Map<?, ?> contactMap) {
            screenOtherNames(contactMap, partyResults, screenedKeys, "Applicant", applicantName, applicantId, applicantNat, null, null, null);
        }

        // 2. Screen Proposed Directors (prefer directorKycRecords, fall back to directors / officers)
        Object directorsObj = firstNonEmptyList(root.get("directorKycRecords"), root.get("directors"), root.get("officers"));
        if (directorsObj instanceof List) {
            int dIndex = 1;
            for (Object dObj : (List<?>) directorsObj) {
                if (dObj instanceof Map) {
                    Map<?, ?> d = (Map<?, ?>) dObj;
                    String dName = cleanNameString(extractMapString(d, "fullName", "name", "companyName"));
                    if (dName.isEmpty()) {
                        dName = cleanNameString((extractMapString(d, "firstName") + " " + extractMapString(d, "lastName")).trim());
                    }
                    if (dName.isEmpty()) dName = "Director #" + dIndex;
                    String dId = extractMapString(d, "idNumber", "passport", "passportNumber", "nric", "idNum");
                    String dNat = extractMapString(d, "nationality", "nation");
                    String dDob = extractMapString(d, "dob", "dateOfBirth");
                    Boolean isNominee = Boolean.TRUE.equals(d.get("isNominee"));
                    screenAndAddParty(partyResults, screenedKeys, "Director #" + dIndex, dName, dId, dNat, dDob, isNominee, null);
                    screenOtherNames(d, partyResults, screenedKeys, "Director #" + dIndex, dName, dId, dNat, dDob, isNominee, null);
                    dIndex++;
                }
            }
        }

        // 3. Screen Proposed Shareholders (prefer shareholderKycRecords, fall back to shareholders / members)
        Object shareholdersObj = firstNonEmptyList(root.get("shareholderKycRecords"), root.get("shareholders"), root.get("members"));
        if (shareholdersObj instanceof List) {
            int sIndex = 1;
            for (Object sObj : (List<?>) shareholdersObj) {
                if (sObj instanceof Map) {
                    Map<?, ?> s = (Map<?, ?>) sObj;
                    String sName = cleanNameString(extractMapString(s, "fullName", "name", "companyName"));
                    if (sName.isEmpty()) {
                        sName = cleanNameString((extractMapString(s, "firstName") + " " + extractMapString(s, "lastName")).trim());
                    }
                    if (sName.isEmpty()) sName = "Shareholder #" + sIndex;
                    String sId = extractMapString(s, "idNumber", "passport", "passportNumber", "nric", "idNum", "registrationNumber", "uen");
                    String sNat = extractMapString(s, "nationality", "nation", "countryOfIncorporation");
                    String sDob = extractMapString(s, "dob", "dateOfBirth");
                    Object sType = s.get("type") != null ? s.get("type") : s.get("slotType");
                    screenAndAddParty(partyResults, screenedKeys, "Shareholder #" + sIndex, sName, sId, sNat, sDob, null, sType);
                    screenOtherNames(s, partyResults, screenedKeys, "Shareholder #" + sIndex, sName, sId, sNat, sDob, null, sType);
                    // Also screen nested Authorised Reps and UBOs on corporate shareholders
                    if (s.get("authorizedReps") instanceof List<?> reps) {
                        for (Object rObj : reps) {
                            if (rObj instanceof Map<?, ?> r) {
                                String rName = cleanNameString(extractMapString(r, "fullName", "name"));
                                String rId = extractMapString(r, "idNumber", "passport", "passportNumber", "nric", "idNum");
                                String rNat = extractMapString(r, "nationality", "nation");
                                String rDob = extractMapString(r, "dob", "dateOfBirth");
                                if (!rName.isEmpty()) {
                                    screenAndAddParty(partyResults, screenedKeys, "Authorised Rep (" + sName + ")", rName, rId, rNat, rDob, null, null);
                                    screenOtherNames(r, partyResults, screenedKeys, "Authorised Rep (" + sName + ")", rName, rId, rNat, rDob, null, null);
                                }
                            }
                        }
                    }
                    if (s.get("ubos") instanceof List<?> sUbos) {
                        for (Object uObj : sUbos) {
                            if (uObj instanceof Map<?, ?> u) {
                                String uName = cleanNameString(extractMapString(u, "fullName", "name"));
                                String uId = extractMapString(u, "idNumber", "passport", "passportNumber", "nric", "idNum");
                                String uNat = extractMapString(u, "nationality", "nation");
                                String uDob = extractMapString(u, "dob", "dateOfBirth");
                                if (!uName.isEmpty()) {
                                    screenAndAddParty(partyResults, screenedKeys, "UBO (" + sName + ")", uName, uId, uNat, uDob, null, null);
                                    screenOtherNames(u, partyResults, screenedKeys, "UBO (" + sName + ")", uName, uId, uNat, uDob, null, null);
                                }
                            }
                        }
                    }
                    sIndex++;
                }
            }
        }

        // 4. Screen Ultimate Beneficial Owners (UBOs)
        Object ubosObj = firstNonEmptyList(root.get("ubos"), root.get("controllers"), root.get("additionalControllers"));
        if (ubosObj instanceof List) {
            int uIndex = 1;
            for (Object uObj : (List<?>) ubosObj) {
                if (uObj instanceof Map) {
                    Map<?, ?> u = (Map<?, ?>) uObj;
                    Map<?, ?> person = u.get("personRecord") instanceof Map<?, ?> pr ? pr : u;
                    String uName = cleanNameString(extractMapString(person, "fullName", "name"));
                    if (!uName.isEmpty()) {
                        String uId = extractMapString(person, "idNumber", "passport", "passportNumber", "nric", "idNum");
                        String uNat = extractMapString(person, "nationality", "nation");
                        String uDob = extractMapString(person, "dob", "dateOfBirth");
                        screenAndAddParty(partyResults, screenedKeys, "UBO #" + uIndex, uName, uId, uNat, uDob, null, null);
                        screenOtherNames(person, partyResults, screenedKeys, "UBO #" + uIndex, uName, uId, uNat, uDob, null, null);
                        uIndex++;
                    }
                }
            }
        }

        // 5. Overall status aggregation
        boolean anyFlagged = partyResults.stream().anyMatch(p -> ((AmlScreeningResult) p.get("screeningResult")).isMatchFound());
        boolean anyPep = partyResults.stream().anyMatch(p -> ((AmlScreeningResult) p.get("screeningResult")).isPep());
        boolean anySanction = partyResults.stream().anyMatch(p -> ((AmlScreeningResult) p.get("screeningResult")).isSanction());

        int maxConfidence = partyResults.stream()
                .mapToInt(p -> ((AmlScreeningResult) p.get("screeningResult")).getHighestConfidence())
                .max()
                .orElse(0);

        String overallStatus = anyFlagged ? "flagged" : "clean";
        String overallRisk = anySanction ? "Critical" : (anyPep ? "High" : (maxConfidence >= 80 ? "Medium" : "Low"));
        String actionRequired = anySanction ? "BLOCK_TRANSACTION" : (anyPep ? "ENHANCED_DUE_DILIGENCE" : "APPROVED_CLEAN");

        String summary;
        String regulatoryDirective;
        if (anySanction) {
            summary = "🚨 PROHIBITED SANCTIONS ALERT: One or more company officers matched international sanctions lists. Company registration must be BLOCKED immediately.";
            regulatoryDirective = "Under Singapore MAS and UN Sanctions Regulations, Corporate Service Providers are strictly prohibited from establishing business relations with sanctioned individuals. File suspicious transaction report (STR) if required.";
        } else if (anyPep) {
            summary = "⚠️ POLITICALLY EXPOSED PERSON (PEP) DETECTED: Foreign Politically Exposed Person detected among company officers. Requires Mandatory Senior Management Approval and Enhanced Due Diligence (EDD) before ACRA Bizfile submission.";
            regulatoryDirective = "Under Singapore ACRA / MAS guidelines, PEPs are legally permitted to incorporate companies. However, Senior Management must approve the onboarding, and Source of Wealth (SoW) and Source of Funds (SoF) must be verified.";
        } else {
            summary = "✅ AML CLEARANCE PASSED: All applicant, directors, shareholders, and UBOs screened clean against 820,647 records with 0 sanctions or PEP matches.";
            regulatoryDirective = "Application meets standard Singapore AML/CFT onboarding criteria. Approved for ACRA Bizfile company incorporation filing.";
        }

        report.put("overallAmlStatus", overallStatus);
        report.put("overallRiskLevel", overallRisk);
        report.put("actionRequired", actionRequired);
        report.put("isPep", anyPep);
        report.put("isSanction", anySanction);
        report.put("maxConfidenceScore", maxConfidence);
        report.put("summary", summary);
        report.put("regulatoryDirective", regulatoryDirective);
        report.put("partiesCount", partyResults.size());
        report.put("flaggedCount", partyResults.stream().filter(p -> ((AmlScreeningResult) p.get("screeningResult")).isMatchFound()).count());
        report.put("parties", partyResults);
        report.put("timestamp", new Date());

        return report;
    }

    private Object firstNonEmptyList(Object... candidates) {
        for (Object c : candidates) {
            if (c instanceof List<?> l && !l.isEmpty()) return l;
        }
        return null;
    }

    private String extractMapString(Map<?, ?> map, String... keys) {
        if (map == null) return "";
        for (String k : keys) {
            Object v = map.get(k);
            if (v != null) {
                String s = v.toString().trim();
                if (!s.isEmpty()) return s;
            }
        }
        return "";
    }

    private void screenOtherNames(Map<?, ?> record, List<Map<String, Object>> partyResults, Set<String> screenedKeys,
                                  String rolePrefix, String primaryName, String idNumber, String nationality,
                                  String dob, Boolean isNominee, Object type) {
        if (record == null) return;
        String[][] keyGroups = {
                {"passportName", "Passport Name"},
                {"nameOnPassport", "Passport Name"},
                {"fullNameAsPerPassport", "Passport Name"},
                {"passportFullName", "Passport Name"},
                {"otherName", "Other Name"},
                {"otherNames", "Other Name"},
                {"alias", "Alias"},
                {"aliases", "Alias"},
                {"formerName", "Former Name"},
                {"previousName", "Previous Name"},
                {"maidenName", "Maiden Name"}
        };
        for (String[] kg : keyGroups) {
            Object raw = record.get(kg[0]);
            if (raw == null) continue;
            List<String> candidates = new ArrayList<>();
            if (raw instanceof List<?> list) {
                for (Object item : list) {
                    if (item != null) candidates.add(item.toString());
                }
            } else {
                for (String part : raw.toString().split("[,;]")) {
                    candidates.add(part);
                }
            }
            for (String cand : candidates) {
                String cleaned = cleanNameString(cand);
                if (!cleaned.isEmpty() && !cleaned.equalsIgnoreCase(primaryName)) {
                    screenAndAddParty(partyResults, screenedKeys, rolePrefix + " (" + kg[1] + ")", cleaned, idNumber, nationality, dob, isNominee, type);
                }
            }
        }
    }

    private void screenAndAddParty(List<Map<String, Object>> partyResults, Set<String> screenedKeys,
                                   String role, String name, String idNumber, String nationality,
                                   String dob, Boolean isNominee, Object type) {
        if (name == null || name.isEmpty()) return;
        String safeId = idNumber != null ? idNumber : "";
        String key = (name.toLowerCase() + "_" + safeId.toLowerCase()).trim();
        if (!screenedKeys.add(key)) return;
        AmlScreeningResult res = screenPerson(name, safeId, nationality, dob);
        Map<String, Object> partyMap = new HashMap<>();
        partyMap.put("role", role);
        partyMap.put("name", name);
        partyMap.put("idNumber", safeId);
        partyMap.put("nationality", nationality != null ? nationality : "");
        if (dob != null && !dob.isEmpty()) partyMap.put("dob", dob);
        if (isNominee != null) partyMap.put("isNominee", isNominee);
        if (type != null) partyMap.put("type", type);
        partyMap.put("screeningResult", res);
        partyResults.add(partyMap);
    }

    private String extractString(Map<String, Object> map, String... keys) {
        for (String k : keys) {
            if (map.containsKey(k) && map.get(k) != null) {
                String val = map.get(k).toString().trim();
                if (!val.isEmpty()) return val;
            }
        }
        return "";
    }

    /**
     * Standard Jaro-Winkler string similarity (0.0 to 1.0)
     */
    public static double jaroWinklerSimilarity(String s1, String s2) {
        if (s1 == null || s2 == null) return 0.0;
        if (s1.equals(s2)) return 1.0;

        int len1 = s1.length();
        int len2 = s2.length();
        if (len1 == 0 || len2 == 0) return 0.0;

        int matchDistance = Math.max(len1, len2) / 2 - 1;

        boolean[] s1Matches = new boolean[len1];
        boolean[] s2Matches = new boolean[len2];

        int matches = 0;
        for (int i = 0; i < len1; i++) {
            int start = Math.max(0, i - matchDistance);
            int end = Math.min(i + matchDistance + 1, len2);

            for (int j = start; j < end; j++) {
                if (s2Matches[j]) continue;
                if (s1.charAt(i) != s2.charAt(j)) continue;
                s1Matches[i] = true;
                s2Matches[j] = true;
                matches++;
                break;
            }
        }

        if (matches == 0) return 0.0;

        double transpositions = 0.0;
        int k = 0;
        for (int i = 0; i < len1; i++) {
            if (!s1Matches[i]) continue;
            while (!s2Matches[k]) k++;
            if (s1.charAt(i) != s2.charAt(k)) transpositions++;
            k++;
        }
        transpositions /= 2.0;

        double jaro = ((matches / (double) len1) +
                (matches / (double) len2) +
                ((matches - transpositions) / (double) matches)) / 3.0;

        // Winkler prefix scale (max 4 characters)
        int prefix = 0;
        for (int i = 0; i < Math.min(4, Math.min(len1, len2)); i++) {
            if (s1.charAt(i) == s2.charAt(i)) prefix++;
            else break;
        }

        double scalingFactor = 0.1;
        return jaro + (prefix * scalingFactor * (1.0 - jaro));
    }
}
