package eval;

import index.InvertedIndex;
import java.util.List;
import model.Document;
import model.SearchResult;
import search.PrefixTrie;
import search.QueryEngine;
import search.RankingPolicy;
import search.SearchEngine;
import search.SnippetHighlighter;

public final class TestSuite {

    private int passed = 0;
    private int failed = 0;

    public static void main(String[] args) {
        TestSuite suite = new TestSuite();
        suite.runAll();
        System.out.printf("TestSuite finished: %d passed, %d failed%n", suite.passed, suite.failed);
        if (suite.failed > 0) {
            System.exit(1);
        }
    }

    public void runAll() {
        testEmptyAndEdgeQueries();
        testFieldWeightsAndTieBreaking();
        testPerFieldOnlyMatches();
        testAndIntersectionAndLivePrefix();
        testUpdateAndDeleteSync();
        testTopKBoundaries();
    }

    private SearchEngine createEngine(PrefixTrie trie) {
        InvertedIndex index = new InvertedIndex();
        RankingPolicy policy = new RankingPolicy();
        SnippetHighlighter highlighter = new SnippetHighlighter();
        QueryEngine queryEngine = new QueryEngine(index, trie, policy, highlighter);
        return new SearchEngine(index, trie, queryEngine);
    }

    private void addBoth(SearchEngine engine, BruteForceOracle oracle, Document doc) {
        engine.addDocument(doc);
        oracle.addDocument(doc);
    }

    private void testEmptyAndEdgeQueries() {
        PrefixTrie trie = new PrefixTrie();
        BruteForceOracle oracle = new BruteForceOracle(trie);
        SearchEngine engine = createEngine(trie);

        addBoth(engine, oracle, new Document("doc-1", "Binary Search", "Tree traversal", "Binary search trees find keys fast."));

        assertMatchesOracle("empty query", engine.search("", 5), oracle.search("", 5));
        assertMatchesOracle("blank query", engine.search("   ", 5), oracle.search("   ", 5));
        assertMatchesOracle("punctuation only", engine.search("!!! --- ???", 5), oracle.search("!!! --- ???", 5));
        assertMatchesOracle("topK zero", engine.search("binary", 0), oracle.search("binary", 0));
        assertMatchesOracle("non-existent term", engine.search("quantum", 5), oracle.search("quantum", 5));
    }

    private void testFieldWeightsAndTieBreaking() {
        PrefixTrie trie = new PrefixTrie();
        BruteForceOracle oracle = new BruteForceOracle(trie);
        SearchEngine engine = createEngine(trie);

        // doc-title khớp ở title (trọng số cao nhất), doc-desc khớp ở description, doc-content khớp ở content
        addBoth(engine, oracle, new Document("doc-c", "Other Topic", "Summary", "Graph shortest path algorithm."));
        addBoth(engine, oracle, new Document("doc-b", "Other Topic", "Graph shortest path summary", "General notes."));
        addBoth(engine, oracle, new Document("doc-a", "Graph Shortest Path", "Summary", "General notes."));

        SearchEngine.SearchResponse actual = engine.search("graph", 10);
        SearchEngine.SearchResponse expected = oracle.search("graph", 10);
        assertMatchesOracle("field ranking order", actual, expected);

        check("title match ranks ahead of content match",
                !actual.results().isEmpty() && "doc-a".equals(actual.results().get(0).getDocumentId()));

        // Kiểm tra phá hòa tất định theo documentId tăng dần khi nội dung/điểm giống hệt nhau
        PrefixTrie tieTrie = new PrefixTrie();
        BruteForceOracle tieOracle = new BruteForceOracle(tieTrie);
        SearchEngine tieEngine = createEngine(tieTrie);

        addBoth(tieEngine, tieOracle, new Document("d-02", "Same Title", "Same Desc", "Same Body"));
        addBoth(tieEngine, tieOracle, new Document("d-01", "Same Title", "Same Desc", "Same Body"));
        addBoth(tieEngine, tieOracle, new Document("d-03", "Same Title", "Same Desc", "Same Body"));

        assertMatchesOracle("tie-break deterministic by docId",
                tieEngine.search("same", 5), tieOracle.search("same", 5));
    }

    private void testPerFieldOnlyMatches() {
        PrefixTrie trie = new PrefixTrie();
        BruteForceOracle oracle = new BruteForceOracle(trie);
        SearchEngine engine = createEngine(trie);

        addBoth(engine, oracle, new Document("t-only", "Quantum Computing Basics", "Physics notes", "General reading material."));
        addBoth(engine, oracle, new Document("d-only", "General Topic", "Quantum entanglement guide", "General reading material."));
        addBoth(engine, oracle, new Document("b-only", "General Topic", "General notes", "Quantum tunneling explained."));

        SearchEngine.SearchResponse actual = engine.search("quantum", 5);
        SearchEngine.SearchResponse expected = oracle.search("quantum", 5);
        assertMatchesOracle("title-only match", actual, expected);

        SearchResult titleHit = findResult(actual, "t-only");
        SearchResult descHit = findResult(actual, "d-only");
        SearchResult bodyHit = findResult(actual, "b-only");
        check("title-only doc retrieved via title field",
                titleHit != null && titleHit.getMatchedFields().contains(InvertedIndex.FIELD_TITLE));
        check("description-only doc retrieved via description field",
                descHit != null && descHit.getMatchedFields().contains(InvertedIndex.FIELD_DESCRIPTION));
        check("body-only doc retrieved via content field",
                bodyHit != null && bodyHit.getMatchedFields().contains(InvertedIndex.FIELD_CONTENT));
        check("title-only doc ranked ahead of description/body hits",
                !actual.results().isEmpty() && "t-only".equals(actual.results().get(0).getDocumentId()));

        assertMatchesOracle("case-insensitive query",
                engine.search("QUANTUM", 5), oracle.search("QUANTUM", 5));
    }

    private SearchResult findResult(SearchEngine.SearchResponse response, String docId) {
        for (SearchResult r : response.results()) {
            if (r.getDocumentId().equals(docId)) {
                return r;
            }
        }
        return null;
    }

    private void testAndIntersectionAndLivePrefix() {
        PrefixTrie trie = new PrefixTrie();
        BruteForceOracle oracle = new BruteForceOracle(trie);
        SearchEngine engine = createEngine(trie);

        addBoth(engine, oracle, new Document(
                "10",
                "Binary Search",
                "Search over sorted arrays",
                "Binary search halves the search space on each step."
        ));
        addBoth(engine, oracle, new Document(
                "20",
                "Sea Level Rise",
                "Coastal measurement",
                "Sea level data collected across stations."
        ));
        addBoth(engine, oracle, new Document(
                "30",
                "Binary Sea",
                "Simulation model",
                "Binary sea wave propagation in coastal body."
        ));

        // Giao AND: chỉ doc khớp cả binary lẫn sea
        assertMatchesOracle("AND query binary sea",
                engine.search("binary sea", 5, false),
                oracle.search("binary sea", 5, false));

        // Mở rộng từ cuối đang gõ dở: "binary se"
        assertMatchesOracle("live prefix binary se",
                engine.search("binary se", 5, true),
                oracle.search("binary se", 5, true));

        List<String> suggestions = engine.suggest("se", 5);
        check("autocomplete suggests term starting with se",
                suggestions.contains("search") || suggestions.contains("sea"));
    }

    private void testUpdateAndDeleteSync() {
        PrefixTrie trie = new PrefixTrie();
        BruteForceOracle oracle = new BruteForceOracle(trie);
        SearchEngine engine = createEngine(trie);

        addBoth(engine, oracle, new Document("doc-1", "Trie Guide", "Prefix tree", "Original body text."));
        addBoth(engine, oracle, new Document("doc-2", "Heap Guide", "Priority queue", "Min heap top k."));

        // Cập nhật doc-1: đổi nội dung từ "original" sang "updated"
        Document updatedDoc1 = new Document("doc-1", "Trie Guide", "Prefix tree", "Updated body text.");
        engine.updateDocument(updatedDoc1);
        oracle.upsertDocument(updatedDoc1);

        assertMatchesOracle("after update old term absent",
                engine.search("original", 5), oracle.search("original", 5));
        assertMatchesOracle("after update new term present",
                engine.search("updated", 5), oracle.search("updated", 5));
        check("after update trie drops old term",
                !engine.suggest("orig", 5).contains("original"));
        check("after update trie adds new term",
                engine.suggest("upd", 5).contains("updated"));

        // Xóa doc-2
        engine.deleteDocument("doc-2");
        oracle.deleteDocument("doc-2");

        check("indexed count decreases after delete", engine.getIndexedDocumentCount() == 1);
        assertMatchesOracle("after delete heap absent",
                engine.search("heap", 5), oracle.search("heap", 5));
        check("after delete trie drops deleted term",
                !engine.suggest("hea", 5).contains("heap"));
    }

    private void testTopKBoundaries() {
        PrefixTrie trie = new PrefixTrie();
        BruteForceOracle oracle = new BruteForceOracle(trie);
        SearchEngine engine = createEngine(trie);

        for (int i = 1; i <= 6; i++) {
            addBoth(engine, oracle, new Document(
                    "item-" + i,
                    "Index Item " + i,
                    "Benchmark entry",
                    "Index token appears in item " + i
            ));
        }

        assertMatchesOracle("topK smaller than matches",
                engine.search("index", 2), oracle.search("index", 2));
        assertMatchesOracle("topK larger than matches",
                engine.search("index", 50), oracle.search("index", 50));
    }

    private void assertMatchesOracle(
            String testName,
            SearchEngine.SearchResponse actual,
            SearchEngine.SearchResponse expected) {
        List<SearchResult> aList = actual.results();
        List<SearchResult> eList = expected.results();

        if (aList.size() != eList.size()) {
            recordFail(testName + " -> size mismatch: actual=" + aList.size() + ", expected=" + eList.size());
            return;
        }

        for (int i = 0; i < eList.size(); i++) {
            SearchResult a = aList.get(i);
            SearchResult e = eList.get(i);

            if (!a.getDocumentId().equals(e.getDocumentId())) {
                recordFail(testName + " -> rank " + i + " docId mismatch: actual=" + a.getDocumentId()
                        + ", expected=" + e.getDocumentId());
                return;
            }
            if (Math.abs(a.getScore() - e.getScore()) > 1e-9) {
                recordFail(testName + " -> rank " + i + " score mismatch: actual=" + a.getScore()
                        + ", expected=" + e.getScore());
                return;
            }
            if (!a.getMatchedFields().equals(e.getMatchedFields())) {
                recordFail(testName + " -> rank " + i + " matchedFields mismatch: actual=" + a.getMatchedFields()
                        + ", expected=" + e.getMatchedFields());
                return;
            }
        }

        recordPass(testName);
    }

    private void check(String testName, boolean condition) {
        if (condition) {
            recordPass(testName);
        } else {
            recordFail(testName);
        }
    }

    private void recordPass(String name) {
        passed++;
        System.out.println("[PASS] " + name);
    }

    private void recordFail(String reason) {
        failed++;
        System.err.println("[FAIL] " + reason);
    }
}