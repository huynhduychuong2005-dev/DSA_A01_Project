package search;

import index.DocumentLoader;
import index.InvertedIndex;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import model.Document;
import model.QueryStats;
import model.SearchResult;

public final class SearchEngine {
    private final InvertedIndex index;
    private final PrefixTrie trie;
    private final QueryEngine queryEngine;

    public SearchEngine(InvertedIndex index, PrefixTrie trie, QueryEngine queryEngine) {
        if (index == null || trie == null || queryEngine == null) {
            throw new IllegalArgumentException("Index, trie, and queryEngine must not be null");
        }
        this.index = index;
        this.trie = trie;
        this.queryEngine = queryEngine;
    }

    public int loadFromFile(Path datasetPath, int maxDocs) throws IOException {
        return DocumentLoader.load(datasetPath, maxDocs, this::upsertDocument);
    }

    public boolean addDocument(Document doc) {
        if (doc == null) {
            return false;
        }
        Map<String, int[]> termFieldCounts = index.addDocument(doc);
        if (termFieldCounts == null) {
            return false;
        }
        trie.insertFieldCounts(termFieldCounts);
        return true;
    }

    public boolean updateDocument(Document doc) {
        if (doc == null) {
            return false;
        }
        Document oldDoc = index.getDocument(doc.getId());
        if (oldDoc == null) {
            return false;
        }
        Map<String, int[]> termFieldCounts = index.updateDocument(doc);
        if (termFieldCounts == null) {
            return false;
        }
        trie.removeDocumentTerms(oldDoc);
        trie.insertFieldCounts(termFieldCounts);
        return true;
    }

    public void upsertDocument(Document doc) {
        if (doc == null) {
            throw new IllegalArgumentException("Document must not be null");
        }
        Document oldDoc = index.getDocument(doc.getId());
        Map<String, int[]> termFieldCounts = index.upsertDocument(doc);
        if (oldDoc != null) {
            trie.removeDocumentTerms(oldDoc);
        }
        trie.insertFieldCounts(termFieldCounts);
    }

    public boolean deleteDocument(String docId) {
        Document removed = index.deleteDocument(docId);
        if (removed == null) {
            return false;
        }
        trie.removeDocumentTerms(removed);
        return true;
    }

    public SearchResponse search(String rawQuery, int topK) {
        return queryEngine.search(rawQuery, topK);
    }
    public SearchResponse search(String rawQuery, int topK, boolean expandLastPrefix) {
        return queryEngine.search(rawQuery, topK, expandLastPrefix);
    }

    public SearchResponse searchLive(String rawQuery, int topK) {
        return queryEngine.searchLive(rawQuery, topK);
    }

    public List<String> suggest(String prefix, int limit) {
        return trie.suggest(prefix, limit);
    }

    public int getIndexedDocumentCount() {
        return index.size();
    }

    public int getIndexedTermCount() {
        return index.uniqueTermCount();
    }

    public record SearchResponse(List<SearchResult> results, QueryStats stats) {
    }
}