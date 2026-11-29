package com.globalisor.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.globalisor.backend.model.AmlWatchlistRecord;
import com.globalisor.backend.model.MasInstitution;
import com.globalisor.backend.repository.AmlWatchlistRepository;
import com.globalisor.backend.repository.MasInstitutionRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.Normalizer;
import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class MasDataIngestionService {

    private final MasInstitutionRepository masInstitutionRepository;
    private final AmlWatchlistRepository amlWatchlistRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .build();

    private static final String IAL_API_URL = "https://www.mas.gov.sg/api/v1/ialsearch?json.nl=map&wt=json&sort=date_dt%20desc,approveddate_dt%20desc&q=*:*&rows=1500&start=0";
    private static final String FID_EXPORT_URL = "https://eservices.mas.gov.sg/fid/custom/printpartial";
    private static final String ENFORCEMENT_URL = "https://www.mas.gov.sg/regulation/enforcement/enforcement-actions?page=1&rows=100";

    @PostConstruct
    public void init() {
        if (masInstitutionRepository.count() == 0) {
            log.info("MasInstitution collection empty. Seeding baseline financial institutions...");
            seedBaselineInstitutions();
        }
    }

    /**
     * Complete synchronization of all 3 MAS datasets:
     * 1. Investor Alert List (IAL)
     * 2. Financial Institutions Directory (FID)
     * 3. Enforcement Actions / Prohibition Orders (PO)
     */
    public Map<String, Object> syncAll() {
        Map<String, Object> result = new LinkedHashMap<>();
        long start = System.currentTimeMillis();

        try {
            int ialCount = syncInvestorAlertList();
            result.put("investorAlertListCount", ialCount);
        } catch (Exception e) {
            log.error("Failed syncing MAS Investor Alert List: {}", e.getMessage());
            result.put("investorAlertListError", e.getMessage());
        }

        try {
            int fidCount = syncFinancialInstitutions();
            result.put("financialInstitutionsCount", fidCount);
        } catch (Exception e) {
            log.error("Failed syncing MAS Financial Institutions: {}", e.getMessage());
            result.put("financialInstitutionsError", e.getMessage());
        }

        try {
            int poCount = syncEnforcementActions();
            result.put("prohibitionOrdersCount", poCount);
        } catch (Exception e) {
            log.error("Failed syncing MAS Enforcement Actions: {}", e.getMessage());
            result.put("prohibitionOrdersError", e.getMessage());
        }

        long elapsedMs = System.currentTimeMillis() - start;
        result.put("elapsedMs", elapsedMs);
        result.put("totalInstitutionsInDb", masInstitutionRepository.count());
        result.put("totalMasWatchlistInDb", amlWatchlistRepository.countBySource("MAS"));
        result.put("status", "SUCCESS");

        log.info("Completed MAS Data Warehouse synchronization in {} ms. Stats: {}", elapsedMs, result);
        return result;
    }

    /**
     * Ingest MAS Investor Alert List (IAL) into aml_watchlists
     */
    public int syncInvestorAlertList() {
        log.info("Fetching MAS Investor Alert List from: {}", IAL_API_URL);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(IAL_API_URL))
                    .timeout(Duration.ofSeconds(25))
                    .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)")
                    .header("Accept", "application/json")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new RuntimeException("MAS IAL API returned status " + response.statusCode());
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode docs = root.path("response").path("docs");
            if (!docs.isArray() || docs.isEmpty()) {
                log.warn("No documents found in MAS IAL response");
                return 0;
            }

            List<AmlWatchlistRecord> records = new ArrayList<>();
            for (JsonNode doc : docs) {
                String id = doc.path("id").asText("");
                String name = doc.path("unregulatedpersons_s").asText("").trim();
                if (name.isEmpty()) continue;

                String address = doc.path("address_s").asText("").trim();
                String website = doc.path("website_s").asText("").trim();
                String email = doc.path("email_s").asText("").trim();
                String phone = doc.path("phonenumber_s").asText("").trim();
                String notes = doc.path("notes_s").asText("").trim();
                String alertUrl = doc.path("url").asText("https://www.mas.gov.sg/investor-alert-list");
                String dateStr = doc.path("date_s").asText("");

                List<String> addresses = address.isEmpty() ? new ArrayList<>() : new ArrayList<>(List.of(address));
                List<String> aliases = new ArrayList<>();
                String altName = doc.path("alternativename_s").asText("").trim();
                if (!altName.isEmpty()) aliases.add(altName);
                String formerName = doc.path("formername_s").asText("").trim();
                if (!formerName.isEmpty()) aliases.add(formerName);

                StringBuilder remarks = new StringBuilder();
                remarks.append("MAS Investor Alert List. Unregulated / Unauthorised entity or person. ");
                if (!notes.isEmpty()) remarks.append("Notes: ").append(notes).append(". ");
                if (!website.isEmpty()) remarks.append("Website(s): ").append(website).append(". ");
                if (!email.isEmpty()) remarks.append("Email: ").append(email).append(". ");
                if (!phone.isEmpty()) remarks.append("Phone: ").append(phone).append(". ");
                if (!dateStr.isEmpty()) remarks.append("Listed date: ").append(dateStr).append(".");

                String recordId = "MAS-IAL-" + (id.isEmpty() ? slugify(name) : id);

                AmlWatchlistRecord record = AmlWatchlistRecord.builder()
                        .id(recordId)
                        .source("MAS")
                        .entityType("ENTITY")
                        .primaryName(name)
                        .normalizedName(normalizeName(name))
                        .aliases(aliases)
                        .normalizedAliases(aliases.stream().map(this::normalizeName).toList())
                        .addresses(addresses)
                        .programs(List.of("MAS-IAL", "Investor Alert List", "Unauthorised Entity"))
                        .remarks(remarks.toString())
                        .rawSourceUrl(alertUrl)
                        .build();

                records.add(record);
            }

            amlWatchlistRepository.saveAll(records);
            log.info("Successfully ingested {} MAS Investor Alert List records into aml_watchlists.", records.size());
            return records.size();
        } catch (Exception e) {
            log.error("Error in syncInvestorAlertList: {}", e.getMessage(), e);
            throw new RuntimeException("Investor Alert List ingestion failed: " + e.getMessage(), e);
        }
    }

    /**
     * Ingest MAS Financial Institutions Directory (FID)
     */
    public int syncFinancialInstitutions() {
        log.info("Fetching MAS Financial Institutions Directory from: {}", FID_EXPORT_URL);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(FID_EXPORT_URL))
                    .timeout(Duration.ofSeconds(45))
                    .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new RuntimeException("MAS FID export returned status " + response.statusCode());
            }

            String html = response.body();
            Pattern trPattern = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
            Pattern tdPattern = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
            Pattern tagPattern = Pattern.compile("<[^>]+>");
            Pattern postalPattern = Pattern.compile("\\b(\\d{6})\\b");

            Matcher trMatcher = trPattern.matcher(html);
            Map<String, MasInstitution> institutionMap = new LinkedHashMap<>();

            boolean isHeader = true;
            while (trMatcher.find()) {
                if (isHeader) {
                    isHeader = false;
                    continue;
                }
                String rowHtml = trMatcher.group(1);
                Matcher tdMatcher = tdPattern.matcher(rowHtml);
                List<String> cols = new ArrayList<>();
                while (tdMatcher.find()) {
                    String clean = tagPattern.matcher(tdMatcher.group(1)).replaceAll("").trim();
                    clean = clean.replace("&amp;", "&").replace("&nbsp;", " ");
                    cols.add(clean);
                }

                if (cols.size() >= 7) {
                    String name = cols.get(1).trim();
                    if (name.isEmpty()) continue;

                    String address = cols.get(2).trim();
                    String phone = cols.get(3).trim();
                    String website = cols.get(4).trim();
                    String sector = cols.get(5).trim();
                    String licenceType = cols.get(6).trim();
                    String activity = cols.size() > 7 ? cols.get(7).trim() : "";
                    String subActivity = cols.size() > 8 ? cols.get(8).trim() : "";

                    String key = normalizeName(name);
                    MasInstitution inst = institutionMap.get(key);
                    if (inst == null) {
                        String postalCode = "";
                        Matcher pMatch = postalPattern.matcher(address);
                        if (pMatch.find()) {
                            postalCode = pMatch.group(1);
                        }

                        inst = MasInstitution.builder()
                                .id("MAS-FID-" + slugify(name))
                                .institutionName(name)
                                .normalizedName(key)
                                .address(address)
                                .postalCode(postalCode)
                                .phoneNumber(phone)
                                .website(website)
                                .sector(sector.isEmpty() ? "Financial Services" : sector)
                                .licenceType(licenceType)
                                .activities(new ArrayList<>())
                                .subActivities(new ArrayList<>())
                                .status("LICENSED")
                                .source("MAS-FID")
                                .sourceUrl("https://eservices.mas.gov.sg/fid/institution")
                                .lastUpdated(new Date())
                                .createdAt(new Date())
                                .build();

                        institutionMap.put(key, inst);
                    }

                    if (!activity.isEmpty() && !inst.getActivities().contains(activity)) {
                        inst.getActivities().add(activity);
                    }
                    if (!subActivity.isEmpty() && !inst.getSubActivities().contains(subActivity)) {
                        inst.getSubActivities().add(subActivity);
                    }
                }
            }

            if (!institutionMap.isEmpty()) {
                masInstitutionRepository.saveAll(institutionMap.values());
                log.info("Successfully ingested {} unique MAS Financial Institutions into MongoDB.", institutionMap.size());
            }
            return institutionMap.size();
        } catch (Exception e) {
            log.error("Error in syncFinancialInstitutions: {}", e.getMessage(), e);
            throw new RuntimeException("Financial Institutions Directory ingestion failed: " + e.getMessage(), e);
        }
    }

    /**
     * Ingest MAS Enforcement Actions and Prohibition Orders into aml_watchlists
     */
    public int syncEnforcementActions() {
        log.info("Fetching MAS Enforcement Actions & Prohibition Orders from: {}", ENFORCEMENT_URL);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(ENFORCEMENT_URL))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new RuntimeException("MAS Enforcement page returned status " + response.statusCode());
            }

            String html = response.body();
            Pattern trPattern = Pattern.compile("<tr>(.*?)</tr>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
            Pattern tdPattern = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
            Pattern tagPattern = Pattern.compile("<[^>]+>");

            Matcher trMatcher = trPattern.matcher(html);
            List<AmlWatchlistRecord> poRecords = new ArrayList<>();

            boolean isHeader = true;
            while (trMatcher.find()) {
                if (isHeader) {
                    isHeader = false;
                    continue;
                }
                String rowHtml = trMatcher.group(1);
                Matcher tdMatcher = tdPattern.matcher(rowHtml);
                List<String> cols = new ArrayList<>();
                while (tdMatcher.find()) {
                    String clean = tagPattern.matcher(tdMatcher.group(1)).replaceAll(" ").trim();
                    clean = clean.replaceAll("\\s+", " ").replace("&amp;", "&");
                    cols.add(clean);
                }

                if (cols.size() >= 4) {
                    String dateStr = cols.get(0);
                    String rawNames = cols.get(1);
                    String actionType = cols.get(2);
                    String title = cols.get(3);

                    // Split individuals if multiple are listed
                    String[] names = rawNames.split(",");
                    for (String singleName : names) {
                        String name = singleName.trim();
                        if (name.isEmpty() || name.equalsIgnoreCase("N/A")) continue;

                        String recordId = "MAS-PO-" + slugify(name);
                        String remarks = String.format("MAS Formal Enforcement Action (%s) dated %s. Details: %s. Barred from conducting regulated financial activities or acting as a director/manager.",
                                actionType, dateStr, title);

                        AmlWatchlistRecord rec = AmlWatchlistRecord.builder()
                                .id(recordId)
                                .source("MAS")
                                .entityType(name.toLowerCase().contains("pte") || name.toLowerCase().contains("ltd") ? "ENTITY" : "INDIVIDUAL")
                                .primaryName(name)
                                .normalizedName(normalizeName(name))
                                .programs(List.of("MAS-PO", "Prohibition Order", actionType))
                                .remarks(remarks)
                                .rawSourceUrl("https://www.mas.gov.sg/regulation/enforcement/enforcement-actions")
                                .build();

                        poRecords.add(rec);
                    }
                }
            }

            if (!poRecords.isEmpty()) {
                amlWatchlistRepository.saveAll(poRecords);
                log.info("Successfully ingested {} MAS Prohibition Order records into aml_watchlists.", poRecords.size());
            }
            return poRecords.size();
        } catch (Exception e) {
            log.error("Error in syncEnforcementActions: {}", e.getMessage(), e);
            throw new RuntimeException("Enforcement actions ingestion failed: " + e.getMessage(), e);
        }
    }

    /**
     * Seeds baseline licensed Singapore financial institutions to ensure immediate availability
     */
    private void seedBaselineInstitutions() {
        List<MasInstitution> seeds = new ArrayList<>();

        seeds.add(createSeed("DBS BANK LTD", "Banking", "Local Bank",
                "12 MARINA BOULEVARD MARINA BAY FINANCIAL CENTRE TOWER 3 018982", "018982", "+65 68788888", "http://www.dbs.com",
                List.of("Banking Business", "Dealing in Capital Markets Products", "Advising on Corporate Finance")));

        seeds.add(createSeed("OVERSEA-CHINESE BANKING CORPORATION LIMITED", "Banking", "Local Bank",
                "65 CHULIA STREET #01-00 OCBC CENTRE 049513", "049513", "+65 65381111", "http://www.ocbc.com",
                List.of("Banking Business", "Capital Markets Services", "Fund Management")));

        seeds.add(createSeed("UNITED OVERSEAS BANK LIMITED", "Banking", "Local Bank",
                "80 RAFFLES PLACE #01-00 UOB PLAZA 1 048624", "048624", "+65 62222121", "http://www.uobgroup.com",
                List.of("Banking Business", "Securities Financing", "Providing Custodial Services")));

        seeds.add(createSeed("WISE PAYMENTS SINGAPORE PTE. LTD.", "Payments", "Major Payment Institution License",
                "1 RAFFLES PLACE #18-01 ONE RAFFLES PLACE 048616", "048616", "+65 68325000", "https://wise.com",
                List.of("Cross-border Money Transfer Service", "Domestic Money Transfer Service", "Merchant Acquisition Service", "Account Issuance Service")));

        seeds.add(createSeed("REVOLUT TECHNOLOGIES SINGAPORE PTE. LTD.", "Payments", "Major Payment Institution License",
                "1 MARINA BOULEVARD #28-00 018989", "018989", "+65 67180123", "https://www.revolut.com/en-SG",
                List.of("Account Issuance Service", "Domestic Money Transfer Service", "Cross-border Money Transfer Service", "Digital Payment Token Service")));

        seeds.add(createSeed("SYFE PTE. LTD.", "Capital Markets", "Capital Markets Services Licensee",
                "160 ROBINSON ROAD #19-01 SBF CENTER 068914", "068914", "+65 31388080", "https://www.syfe.com",
                List.of("Fund Management", "Dealing in Capital Markets Products")));

        seeds.add(createSeed("ENDOW.US PTE. LTD.", "Capital Markets", "Capital Markets Services Licensee",
                "158 CECIL STREET #08-01 WATERFRONT BUILDING 069545", "069545", "+65 31389167", "https://endowus.com",
                List.of("Dealing in Capital Markets Products", "Fund Management", "Providing Custodial Services")));

        seeds.add(createSeed("GRAB FINANCIAL GROUP ASIA PTE. LTD.", "Payments", "Major Payment Institution License",
                "3 MEDIA CLOSE #07-00 GRAB REGIONAL HEADQUARTERS 138498", "138498", "+65 66550005", "https://www.grab.com/sg/finance/",
                List.of("Account Issuance Service", "Domestic Money Transfer Service", "Merchant Acquisition Service")));

        seeds.add(createSeed("STANDARD CHARTERED BANK (SINGAPORE) LIMITED", "Banking", "Qualifying Full Bank",
                "8 MARINA BOULEVARD MARINA BAY FINANCIAL CENTRE TOWER 1 018981", "018981", "+65 67477000", "http://www.sc.com/sg",
                List.of("Banking Business", "Advising on Corporate Finance", "Dealing in Capital Markets Products")));

        seeds.add(createSeed("CITIBANK SINGAPORE LIMITED", "Banking", "Qualifying Full Bank",
                "8 MARINA VIEW #21-00 ASIA SQUARE TOWER 1 018960", "018960", "+65 62255225", "http://www.citibank.com.sg",
                List.of("Banking Business", "Providing Custodial Services", "Fund Management")));

        masInstitutionRepository.saveAll(seeds);
        log.info("Seeded {} baseline MAS-regulated financial institutions.", seeds.size());
    }

    private MasInstitution createSeed(String name, String sector, String licence, String addr, String postal, String phone, String web, List<String> activities) {
        return MasInstitution.builder()
                .id("MAS-FID-" + slugify(name))
                .institutionName(name)
                .normalizedName(normalizeName(name))
                .sector(sector)
                .licenceType(licence)
                .address(addr)
                .postalCode(postal)
                .phoneNumber(phone)
                .website(web)
                .activities(activities)
                .status("LICENSED")
                .source("MAS-FID")
                .sourceUrl("https://eservices.mas.gov.sg/fid/institution")
                .lastUpdated(new Date())
                .createdAt(new Date())
                .build();
    }

    private String normalizeName(String name) {
        if (name == null) return "";
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase()
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return normalized;
    }

    private String slugify(String str) {
        if (str == null) return UUID.randomUUID().toString();
        String slug = str.toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
        return slug.length() > 60 ? slug.substring(0, 60) : slug;
    }
}
