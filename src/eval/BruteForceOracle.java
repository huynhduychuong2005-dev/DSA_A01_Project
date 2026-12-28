package eval;

import index.InvertedIndex;
import index.TextNormalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import model.Document;
import model.SearchResult;
import search.PrefixTrie;
import search.RankingPolicy;
import search.SearchEngine;
import search.SnippetHighlighter;

public final class BruteForceOracle {

    private static final int MAX_PREFIX_EXPANSIONS = 8;

    private final Map<String, Document> docsById = new LinkedHashMap<>();
    private final PrefixTrie trie;
    private final RankingPolicy rankingPolicy;
    private final SnippetHighlighter snippetHighlighter;

    public BruteForceOracle(PrefixTrie trie) {
        this.trie = trie;
        this.rankingPolicy = new RankingPolicy();
        this.snippetHighlighter = new SnippetHighlighter();
    }

    public void addDocument(Document doc) {
        if (doc != null) {
            docsById.put(doc.getId(), doc);
        }
    }

    public void upsertDocument(Document doc) {
        if (doc != null) {
            docsById.put(doc.getId(), doc);
        }
    }

    public void deleteDocument(String docId) {
        if (docId != null && !docId.isBlank()) {
            docsById.remove(docId.trim());
        }
    }

    public SearchEngine.SearchResponse search(String rawQuery, int topK) {
        return search(rawQuery, topK, false);
    }

    public SearchEngine.SearchResponse search(String rawQuery, int topK, boolean expandLastPrefix) {
        long startNanos = System.nanoTime();

        List<String> rawTokens = extractTokens(rawQuery);
        int totalDocs = docsById.size();

        if (rawTokens.isEmpty() || topK <= 0 || totalDocs == 0) {
            long elapsedNanos = Math.max(0L, System.nanoTime() - startNanos);
            return new SearchEngine.SearchResponse(
                    List.of(),
                    new model.QueryStats(rawQuery, elapsedNanos, 0, 0, 0, totalDocs)
            );
        }

        // Tiền xử lý tần suất từ theo từng trường cho toàn bộ tài liệu (quét vét cạn)
        Map<String, DocTokenCounts> perDocCounts = new LinkedHashMap<>(totalDocs);
        Set<String> allKnownTerms = new HashSet<>();

        for (Document doc : docsById.values()) {
            Map<String, Integer> tMap = countTokens(doc.getTitle());
            Map<String, Integer> dMap = countTokens(doc.getDescription());
            Map<String, Integer> cMap = countTokens(doc.getContent());

            allKnownTerms.addAll(tMap.keySet());
            allKnownTerms.addAll(dMap.keySet());
            allKnownTerms.addAll(cMap.keySet());

            perDocCounts.put(doc.getId(), new DocTokenCounts(tMap, dMap, cMap));
        }

        List<List<String>> andGroups = new ArrayList<>();
        int expandedTermsCount = 0;
        int lastIdx = rawTokens.size() - 1;

        for (int i = 0; i <= lastIdx; i++) {
            String token = rawTokens.get(i);
            boolean isLast = (i == lastIdx);

            if (isLast && expandLastPrefix && trie != null && !allKnownTerms.contains(token)) {
                List<String> suggestions = trie.suggest(token, MAX_PREFIX_EXPANSIONS);
                if (!suggestions.isEmpty()) {
                    List<String> group = new ArrayList<>(suggestions.size() + 1);
                    group.add(token);
                    for (String s : suggestions) {
                        if (!group.contains(s)) {
                            group.add(s);
                        }
                    }
                    andGroups.add(group);
                    expandedTermsCount += group.size();
                    continue;
                }
            }

            if (!hasSingleTermGroup(andGroups, token)) {
                andGroups.add(List.of(token));
                expandedTermsCount++;
            }
        }

        // Tính DF cho từng nhóm từ khóa
        int groupCount = andGroups.size();
        int[] groupDf = new int[groupCount];
        for (int g = 0; g < groupCount; g++) {
            List<String> group = andGroups.get(g);
            int df = 0;
            for (DocTokenCounts counts : perDocCounts.values()) {
                if (matchesAnyTermInGroup(counts, group)) {
                    df++;
                }
            }
            groupDf[g] = df;
        }

        List<String> highlightTerms = new ArrayList<>();
        for (List<String> group : andGroups) {
            highlightTerms.addAll(group);
        }

        List<SearchResult> matched = new ArrayList<>();
        for (Map.Entry<String, DocTokenCounts> entry : perDocCounts.entrySet()) {
            String docId = entry.getKey();
            DocTokenCounts counts = entry.getValue();

            // Kiểm tra điều kiện AND: tài liệu phải khớp ít nhất 1 từ ở MỌI nhóm
            boolean matchesAllGroups = true;
            for (int g = 0; g < groupCount; g++) {
                if (!matchesAnyTermInGroup(counts, andGroups.get(g))) {
                    matchesAllGroups = false;
                    break;
                }
            }
            if (!matchesAllGroups) {
                continue;
            }

            double totalScore = 0.0;
            Set<String> matchedFields = new LinkedHashSet<>();

            for (int g = 0; g < groupCount; g++) {
                List<String> group = andGroups.get(g);
                int tfT = 0;
                int tfD = 0;
                int tfC = 0;

                for (String term : group) {
                    tfT += counts.title().getOrDefault(term, 0);
                    tfD += counts.description().getOrDefault(term, 0);
                    tfC += counts.content().getOrDefault(term, 0);
                }

                if (tfT > 0) {
                    matchedFields.add(InvertedIndex.FIELD_TITLE);
                }
                if (tfD > 0) {
                    matchedFields.add(InvertedIndex.FIELD_DESCRIPTION);
                }
                if (tfC > 0) {
                    matchedFields.add(InvertedIndex.FIELD_CONTENT);
                }

                double idf = rankingPolicy.computeIdf(totalDocs, groupDf[g]);
                totalScore += rankingPolicy.scoreDocument(tfT, tfD, tfC, idf);
            }

            if (totalScore > 0.0) {
                Document doc = docsById.get(docId);
                String snippet = snippetHighlighter.highlight(doc, highlightTerms);
                matched.add(new SearchResult(
                        doc.getId(),
                        doc.getTitle(),
                        totalScore,
                        snippet,
                        matchedFields
                ));
            }
        }

        Collections.sort(matched);
        int limit = Math.min(topK, matched.size());
        List<SearchResult> topResults = new ArrayList<>(matched.subList(0, limit));

        long elapsedNanos = Math.max(0L, System.nanoTime() - startNanos);
        return new SearchEngine.SearchResponse(
                topResults,
                new model.QueryStats(rawQuery, elapsedNanos, 0, expandedTermsCount, matched.size(), totalDocs)
        );
    }

    private boolean matchesAnyTermInGroup(DocTokenCounts counts, List<String> group) {
        for (String term : group) {
            if (counts.title().containsKey(term)
                    || counts.description().containsKey(term)
                    || counts.content().containsKey(term)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasSingleTermGroup(List<List<String>> groups, String token) {
        for (List<String> g : groups) {
            if (g.size() == 1 && g.get(0).equals(token)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Integer> countTokens(String text) {
        if (text == null || text.isBlank()) {
            return Map.of();
        }
        Map<String, Integer> map = new HashMap<>();
        for (String token : TextNormalizer.tokenize(text)) {
            if (token != null && !token.isBlank()) {
                map.merge(token, 1, Integer::sum);
            }
        }
        return map;
    }

    private List<String> extractTokens(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return List.of();
        }
        List<String> tokens = TextNormalizer.tokenize(rawQuery);
        List<String> out = new ArrayList<>(tokens.size());
        for (String t : tokens) {
            if (t != null && !t.isBlank()) {
                out.add(t);
            }
        }
        return out;
    }

    private record DocTokenCounts(
            Map<String, Integer> title,
            Map<String, Integer> description,
            Map<String, Integer> content) {
    }
}