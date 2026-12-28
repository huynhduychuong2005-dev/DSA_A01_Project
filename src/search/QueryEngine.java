package search;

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
import model.QueryStats;
import model.SearchResult;

public final class QueryEngine {

    private static final int MAX_PREFIX_EXPANSIONS = 8;

    private final InvertedIndex index;
    private final PrefixTrie trie;
    private final RankingPolicy rankingPolicy;
    private final SnippetHighlighter snippetHighlighter;

    public QueryEngine(
            InvertedIndex index,
            PrefixTrie trie,
            RankingPolicy rankingPolicy,
            SnippetHighlighter snippetHighlighter) {
        if (index == null) {
            throw new IllegalArgumentException("InvertedIndex must not be null");
        }
        this.index = index;
        this.trie = trie;
        this.rankingPolicy = rankingPolicy == null ? new RankingPolicy() : rankingPolicy;
        this.snippetHighlighter = snippetHighlighter == null ? new SnippetHighlighter() : snippetHighlighter;
    }

    public SearchEngine.SearchResponse search(String rawQuery, int topK) {
        return search(rawQuery, topK, false);
    }

    public SearchEngine.SearchResponse searchLive(String rawQuery, int topK) {
        return search(rawQuery, topK, true);
    }

    public SearchEngine.SearchResponse search(String rawQuery, int topK, boolean expandLastPrefix) {
        long startNanos = System.nanoTime();

        List<String> rawTokens = extractTokens(rawQuery);
        int totalDocs = index.size();

        if (rawTokens.isEmpty() || topK <= 0 || totalDocs == 0) {
            long elapsedNanos = Math.max(0L, System.nanoTime() - startNanos);
            QueryStats stats = new QueryStats(
                    rawQuery,
                    elapsedNanos,
                    0,
                    0,
                    0,
                    totalDocs
            );
            return new SearchEngine.SearchResponse(List.of(), stats);
        }

        // Xác định danh sách các nhóm từ khóa cần thỏa mãn theo AND:
        // Mỗi nhóm gồm 1 từ hoàn chỉnh hoặc 1 tập từ mở rộng từ tiền tố cuối cùng
        List<List<String>> andTermGroups = new ArrayList<>();
        int expandedTermsCount = 0;

        int lastIdx = rawTokens.size() - 1;
        for (int i = 0; i <= lastIdx; i++) {
            String token = rawTokens.get(i);
            boolean isLast = (i == lastIdx);

            if (isLast && expandLastPrefix && trie != null && !hasExactTerm(token)) {
                List<String> expanded = trie.suggest(token, MAX_PREFIX_EXPANSIONS);
                if (!expanded.isEmpty()) {
                    List<String> group = new ArrayList<>(expanded.size() + 1);
                    group.add(token);
                    for (String cand : expanded) {
                        if (!group.contains(cand)) {
                            group.add(cand);
                        }
                    }
                    andTermGroups.add(group);
                    expandedTermsCount += group.size();
                    continue;
                }
            }

            if (!containsGroupWithSingleTerm(andTermGroups, token)) {
                andTermGroups.add(List.of(token));
                expandedTermsCount++;
            }
        }

        PostingTracker tracker = new PostingTracker();
        Map<String, TermGroupPostings> groupPostingsByKey = new LinkedHashMap<>(andTermGroups.size());

        List<String> groupKeys = new ArrayList<>(andTermGroups.size());
        for (int g = 0; g < andTermGroups.size(); g++) {
            String key = g + ":" + String.join("|", andTermGroups.get(g));
            groupKeys.add(key);
            TermGroupPostings gp = collectGroupPostings(andTermGroups.get(g), tracker);
            groupPostingsByKey.put(key, gp);
        }

        // Giao AND: bắt đầu từ nhóm có ít tài liệu khớp nhất để thu hẹp nhanh
        List<String> sortedKeysBySize = new ArrayList<>(groupKeys);
        sortedKeysBySize.sort((k1, k2) -> Integer.compare(
                groupPostingsByKey.get(k1).docIds().size(),
                groupPostingsByKey.get(k2).docIds().size()
        ));

        Set<String> candidateDocIds = null;
        for (String key : sortedKeysBySize) {
            Set<String> docsForGroup = groupPostingsByKey.get(key).docIds();
            if (docsForGroup.isEmpty()) {
                candidateDocIds = Set.of();
                break;
            }
            if (candidateDocIds == null) {
                candidateDocIds = new HashSet<>(docsForGroup);
            } else {
                candidateDocIds.retainAll(docsForGroup);
                if (candidateDocIds.isEmpty()) {
                    break;
                }
            }
        }

        if (candidateDocIds == null || candidateDocIds.isEmpty()) {
            long elapsedNanos = Math.max(0L, System.nanoTime() - startNanos);
            QueryStats stats = new QueryStats(
                    rawQuery,
                    elapsedNanos,
                    tracker.postingVisits,
                    expandedTermsCount,
                    0,
                    totalDocs
            );
            return new SearchEngine.SearchResponse(List.of(), stats);
        }

        List<String> highlightTerms = new ArrayList<>();
        for (List<String> group : andTermGroups) {
            highlightTerms.addAll(group);
        }

        List<SearchResult> matchedCandidates = new ArrayList<>(candidateDocIds.size());
        for (String docId : candidateDocIds) {
            double totalScore = 0.0;
            Set<String> matchedFields = new LinkedHashSet<>();

            for (String key : groupKeys) {
                TermGroupPostings gp = groupPostingsByKey.get(key);
                DocFieldStats dfs = gp.statsByDoc().get(docId);
                if (dfs == null) {
                    continue;
                }
                double idf = rankingPolicy.computeIdf(totalDocs, gp.docIds().size());
                double score = rankingPolicy.scoreDocument(dfs.tfTitle(), dfs.tfDesc(), dfs.tfContent(), idf);
                totalScore += score;

                if (dfs.tfTitle() > 0) {
                    matchedFields.add(InvertedIndex.FIELD_TITLE);
                }
                if (dfs.tfDesc() > 0) {
                    matchedFields.add(InvertedIndex.FIELD_DESCRIPTION);
                }
                if (dfs.tfContent() > 0) {
                    matchedFields.add(InvertedIndex.FIELD_CONTENT);
                }
            }

            if (totalScore <= 0.0) {
                continue;
            }
            Document doc = index.getDocument(docId);
            if (doc != null) {
                String snippet = snippetHighlighter.highlight(doc, highlightTerms);
                matchedCandidates.add(new SearchResult(
                        doc.getId(),
                        doc.getTitle(),
                        totalScore,
                        snippet,
                        matchedFields
                ));
            }
        }

        List<SearchResult> topResults = rankingPolicy.selectTopK(matchedCandidates, topK);

        long elapsedNanos = Math.max(0L, System.nanoTime() - startNanos);
        QueryStats stats = new QueryStats(
                rawQuery,
                elapsedNanos,
                tracker.postingVisits,
                expandedTermsCount,
                matchedCandidates.size(),
                totalDocs
        );

        return new SearchEngine.SearchResponse(topResults, stats);
    }

    private TermGroupPostings collectGroupPostings(List<String> terms, PostingTracker tracker) {
        Set<String> allDocs = new HashSet<>();
        Map<String, DocFieldStats> statsByDoc = new HashMap<>();

        for (String term : terms) {
            Map<String, Integer> titlePostings = index.getFieldPostings(term, InvertedIndex.FIELD_TITLE);
            Map<String, Integer> descPostings = index.getFieldPostings(term, InvertedIndex.FIELD_DESCRIPTION);
            Map<String, Integer> contentPostings = index.getFieldPostings(term, InvertedIndex.FIELD_CONTENT);

            tracker.postingVisits += titlePostings.size() + descPostings.size() + contentPostings.size();

            Set<String> termDocs = new HashSet<>();
            termDocs.addAll(titlePostings.keySet());
            termDocs.addAll(descPostings.keySet());
            termDocs.addAll(contentPostings.keySet());
            allDocs.addAll(termDocs);

            for (String docId : termDocs) {
                int tfT = titlePostings.getOrDefault(docId, 0);
                int tfD = descPostings.getOrDefault(docId, 0);
                int tfC = contentPostings.getOrDefault(docId, 0);

                statsByDoc.compute(docId, (k, existing) -> {
                    if (existing == null) {
                        return new DocFieldStats(tfT, tfD, tfC);
                    }
                    return new DocFieldStats(
                            existing.tfTitle() + tfT,
                            existing.tfDesc() + tfD,
                            existing.tfContent() + tfC
                    );
                });
            }
        }

        return new TermGroupPostings(Collections.unmodifiableSet(allDocs), statsByDoc);
    }

    private boolean hasExactTerm(String token) {
        return !index.getFieldPostings(token, InvertedIndex.FIELD_TITLE).isEmpty()
                || !index.getFieldPostings(token, InvertedIndex.FIELD_DESCRIPTION).isEmpty()
                || !index.getFieldPostings(token, InvertedIndex.FIELD_CONTENT).isEmpty();
    }

    private boolean containsGroupWithSingleTerm(List<List<String>> groups, String token) {
        for (List<String> g : groups) {
            if (g.size() == 1 && g.get(0).equals(token)) {
                return true;
            }
        }
        return false;
    }

    private List<String> extractTokens(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return List.of();
        }
        List<String> tokens = TextNormalizer.tokenize(rawQuery);
        List<String> cleaned = new ArrayList<>(tokens.size());
        for (String t : tokens) {
            if (t != null && !t.isBlank()) {
                cleaned.add(t);
            }
        }
        return cleaned;
    }

    private static final class PostingTracker {
        int postingVisits = 0;
    }

    private record DocFieldStats(int tfTitle, int tfDesc, int tfContent) {
    }

    private record TermGroupPostings(Set<String> docIds, Map<String, DocFieldStats> statsByDoc) {
    }
}