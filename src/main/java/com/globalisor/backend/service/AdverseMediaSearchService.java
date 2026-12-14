package com.globalisor.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

@Service
public class AdverseMediaSearchService {

    private static final Logger log = LoggerFactory.getLogger(AdverseMediaSearchService.class);

    @Value("${GEMINI_API_KEY:}")
    private String configuredGeminiKey;

    @Value("${gemini.api.key:}")
    private String configuredGeminiPropKey;

    @Value("${GOOGLE_CSE_API_KEY:}")
    private String configuredApiKey;

    @Value("${GOOGLE_CSE_CX:}")
    private String configuredCx;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .build();

    private final ObjectMapper objectMapper = new ObjectMapper();

    public boolean isConfigured() {
        return !resolveGeminiKey().isEmpty() || (!resolveApiKey().isEmpty() && !resolveCx().isEmpty());
    }

    public Map<String, Object> searchPersonWithSummary(String fullName) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("summary", "");
        out.put("adverseHit", false);
        out.put("results", new ArrayList<Map<String, Object>>());
        if (fullName == null || fullName.trim().isEmpty()) return out;

        if (!resolveGeminiKey().isEmpty()) {
            Map<String, Object> geminiOut = searchWithGeminiGrounding(fullName.trim());
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> resList = (List<Map<String, Object>>) geminiOut.get("results");
            if (resList != null && !resList.isEmpty()) return geminiOut;
        }
        List<Map<String, Object>> cse = searchWithGoogleCse(fullName.trim());
        out.put("results", cse);
        out.put("adverseHit", cse.stream().anyMatch(r -> Boolean.TRUE.equals(r.get("adverse"))));
        return out;
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> searchPerson(String fullName) {
        return (List<Map<String, Object>>) searchPersonWithSummary(fullName).get("results");
    }

    private Map<String, Object> searchWithGeminiGrounding(String fullName) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> results = new ArrayList<>();
        out.put("summary", "");
        out.put("adverseHit", false);
        out.put("results", results);

        String geminiKey = resolveGeminiKey();
        if (geminiKey.isEmpty()) return out;
        try {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key="
                    + URLEncoder.encode(geminiKey, StandardCharsets.UTF_8);

            Map<String, Object> part = Map.of("text",
                    "Search Google for \"" + fullName + "\" including court records, indiankanoon, sanctions, enforcement actions (ED/CBI/SEBI/MAS), criminal/fraud cases, news, and public profiles. "
                            + "Give a concise, factual compliance summary (3-5 short sentences, plain text without markdown asterisks) of what each source says and whether any adverse legal/sanction/fraud record exists.");
            Map<String, Object> content = Map.of("parts", List.of(part));
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("contents", List.of(content));
            payload.put("tools", List.of(Map.of("google_search", Collections.emptyMap())));

            String jsonBody = objectMapper.writeValueAsString(payload);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(12))
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                log.warn("Gemini Search Grounding returned HTTP {} for '{}': {}", resp.statusCode(), fullName, resp.body());
                return out;
            }

            JsonNode root = objectMapper.readTree(resp.body());
            JsonNode candidates = root.path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) return out;

            JsonNode firstCand = candidates.get(0);
            String fullSummary = "";
            JsonNode textNode = firstCand.path("content").path("parts");
            if (textNode.isArray() && !textNode.isEmpty()) {
                fullSummary = cleanPlainText(textNode.get(0).path("text").asText(""));
            }

            JsonNode gm = firstCand.path("groundingMetadata");
            JsonNode chunks = gm.path("groundingChunks");
            JsonNode supports = gm.path("groundingSupports");

            // Map each groundingChunk index -> supporting text sentences from Gemini's grounded answer
            Map<Integer, List<String>> chunkDetails = new HashMap<>();
            if (supports.isArray()) {
                for (JsonNode sup : supports) {
                    String segText = cleanPlainText(sup.path("segment").path("text").asText(""));
                    if (segText.isEmpty()) continue;
                    JsonNode idxs = sup.path("groundingChunkIndices");
                    if (idxs.isArray()) {
                        for (JsonNode idxNode : idxs) {
                            int idx = idxNode.asInt(-1);
                            if (idx >= 0) {
                                chunkDetails.computeIfAbsent(idx, k -> new ArrayList<>()).add(segText);
                            }
                        }
                    }
                }
            }

            Set<String> seenUrls = new HashSet<>();
            boolean anyAdverse = false;
            if (chunks.isArray()) {
                for (int i = 0; i < chunks.size(); i++) {
                    JsonNode web = chunks.get(i).path("web");
                    String link = web.path("uri").asText("");
                    String title = web.path("title").asText("");
                    if (link.isEmpty() || !seenUrls.add(link)) continue;

                    List<String> detailsList = chunkDetails.getOrDefault(i, Collections.emptyList());
                    String rowDetail = !detailsList.isEmpty()
                            ? String.join(" ", detailsList)
                            : (fullSummary.length() > 260 ? fullSummary.substring(0, 257) + "..." : fullSummary);

                    Map<String, Object> row = buildWebResultRow(
                            title.isEmpty() ? link : title,
                            link,
                            title,
                            rowDetail
                    );
                    if (Boolean.TRUE.equals(row.get("adverse"))) anyAdverse = true;
                    results.add(row);
                }
            }

            String lowSum = fullSummary.toLowerCase();
            if (lowSum.contains("fraud") || lowSum.contains("arrest") || lowSum.contains("enforcement directorate")
                    || lowSum.contains("sanction") || lowSum.contains("pmla") || lowSum.contains("criminal")
                    || lowSum.contains("money laundering") || lowSum.contains("court") || lowSum.contains("debar")) {
                anyAdverse = true;
            }
            out.put("summary", fullSummary);
            out.put("adverseHit", anyAdverse);
        } catch (Exception e) {
            log.warn("Gemini Search Grounding error for '{}': {}", fullName, e.getMessage());
        }
        return out;
    }

    private String cleanPlainText(String s) {
        if (s == null) return "";
        return s.replace("**", "").replace("__", "").replace("`", "").replaceAll("\\s+", " ").trim();
    }

    private List<Map<String, Object>> searchWithGoogleCse(String fullName) {
        List<Map<String, Object>> results = new ArrayList<>();
        if (fullName == null || fullName.trim().isEmpty()) return results;

        String apiKey = resolveApiKey();
        String cx = resolveCx();
        if (apiKey.isEmpty() || cx.isEmpty()) return results;

        try {
            String quoted = "\"" + fullName.trim() + "\"";
            String url = "https://www.googleapis.com/customsearch/v1?key="
                    + URLEncoder.encode(apiKey, StandardCharsets.UTF_8)
                    + "&cx=" + URLEncoder.encode(cx, StandardCharsets.UTF_8)
                    + "&q=" + URLEncoder.encode(quoted, StandardCharsets.UTF_8)
                    + "&num=10";

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                log.warn("Google CSE returned HTTP {} for '{}': {}", resp.statusCode(), fullName, resp.body());
                return results;
            }

            JsonNode root = objectMapper.readTree(resp.body());
            JsonNode items = root.get("items");
            if (items == null || !items.isArray()) return results;

            for (JsonNode item : items) {
                String title = item.path("title").asText("");
                String link = item.path("link").asText("");
                String displayLink = item.path("displayLink").asText("");
                String snippet = item.path("snippet").asText("");

                results.add(buildWebResultRow(title, link, displayLink, snippet));
            }
        } catch (Exception e) {
            log.warn("Google CSE search error for '{}': {}", fullName, e.getMessage());
        }
        return results;
    }

    private Map<String, Object> buildWebResultRow(String title, String link, String source, String snippet) {
        String combined = (title + " " + link + " " + snippet).toLowerCase();
        boolean isSanctionOrCourt = combined.contains("sanction")
                || combined.contains("indiankanoon")
                || combined.contains("court")
                || combined.contains("judgment")
                || combined.contains("tribunal")
                || combined.contains("convict")
                || combined.contains("arrest")
                || combined.contains("fraud")
                || combined.contains("debar")
                || combined.contains("sebi")
                || combined.contains("enforcement directorate")
                || combined.contains("cbi");
        boolean isPep = combined.contains("politician")
                || combined.contains("minister")
                || combined.contains("parliament")
                || combined.contains("mla")
                || combined.contains("mp ");

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", title);
        row.put("link", link);
        row.put("source", source);
        row.put("snippet", snippet);
        row.put("date", "N/A");
        row.put("pep", isPep ? "Yes" : "No");
        row.put("sanctions", isSanctionOrCourt ? "Yes" : "No");
        row.put("others", (!isPep && !isSanctionOrCourt) ? "Yes" : "No");
        row.put("adverse", isSanctionOrCourt || isPep);
        return row;
    }

    private String resolveGeminiKey() {
        if (configuredGeminiKey != null && !configuredGeminiKey.isBlank()) return configuredGeminiKey.trim();
        if (configuredGeminiPropKey != null && !configuredGeminiPropKey.isBlank()) return configuredGeminiPropKey.trim();
        String env = System.getenv("GEMINI_API_KEY");
        return env != null ? env.trim() : "";
    }

    private String resolveApiKey() {
        if (configuredApiKey != null && !configuredApiKey.isBlank()) return configuredApiKey.trim();
        String env = System.getenv("GOOGLE_CSE_API_KEY");
        return env != null ? env.trim() : "";
    }

    private String resolveCx() {
        if (configuredCx != null && !configuredCx.isBlank()) return configuredCx.trim();
        String env = System.getenv("GOOGLE_CSE_CX");
        return env != null ? env.trim() : "";
    }
}
