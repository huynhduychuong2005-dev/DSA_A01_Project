package eval;

import index.InvertedIndex;
import java.util.List;
import model.Document;
import model.QueryStats;
import model.SearchResult;
import search.PrefixTrie;
import search.QueryEngine;
import search.RankingPolicy;
import search.SearchEngine;
import search.SnippetHighlighter;

/**
 * Headless reproduction of the A01 live-demonstration scenario, used to
 * capture the query transcript quoted in the technical report.
 */
public final class DemoScenario {

    /** The A01 live-demo corpus (D1-D3, 26 terms) shared with the GUI. */
    public static List<Document> a01Documents() {
        return List.of(
                new Document("D1", "Algorithm Notes", "CS fundamentals",
                        "Binary search on sorted arrays gives fast lookups."),
                new Document("D2", "Binary Trees", "Tree structures",
                        "Notes on balanced tree traversal."),
                new Document("D3", "Library FAQ", "Search catalog overview",
                        "How to browse the collection."));
    }

    public static void main(String[] args) {
        PrefixTrie trie = new PrefixTrie();
        InvertedIndex index = new InvertedIndex();
        SearchEngine engine = new SearchEngine(index, trie,
                new QueryEngine(index, trie, new RankingPolicy(), new SnippetHighlighter()));

        for (Document doc : a01Documents()) {
            engine.addDocument(doc);
        }

        printIndexState(engine, "Index after load");
        run(engine, "binary sea", true);
        run(engine, "trees", true);
        run(engine, "catalog", true);

        engine.updateDocument(new Document("D1", "Algorithm Notes", "CS fundamentals",
                "Quick sort on sorted arrays gives fast lookups."));
        printIndexState(engine, "Index after edit D1");
        run(engine, "binary sea", true);

        engine.deleteDocument("D1");
        printIndexState(engine, "Index after delete D1");
        run(engine, "binary sea", true);
    }

    private static void run(SearchEngine engine, String query, boolean livePrefix) {
        SearchEngine.SearchResponse response = engine.search(query, 5, livePrefix);
        System.out.println("Query: \"" + query + "\" (livePrefix=" + livePrefix + ")");
        if (response.results().isEmpty()) {
            System.out.println("  (no results)");
        }
        int rank = 1;
        for (SearchResult r : response.results()) {
            System.out.printf("  #%d id=%s | title=%s | score=%.4f | fields=%s | snippet=%s%n",
                    rank++, r.getDocumentId(), r.getTitle(), r.getScore(),
                    r.getMatchedFields(), r.getSnippet());
        }
        QueryStats stats = response.stats();
        if (stats != null) {
            System.out.printf("  stats: latency=%.3f ms | postingVisits=%d | expanded=%d | matches=%d%n",
                    stats.getLatencyMillis(), stats.getPostingVisits(),
                    stats.getExpandedTerms(), stats.getTotalMatches());
        }
    }

    private static void printIndexState(SearchEngine engine, String label) {
        System.out.printf("%s: docs=%d terms=%d%n",
                label, engine.getIndexedDocumentCount(), engine.getIndexedTermCount());
    }
}