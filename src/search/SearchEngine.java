package search;

import index.DocumentLoader;
import index.InvertedIndex;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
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

    public int loadFromFile(Path datasetPath) throws IOException {
        List<Document> docs = DocumentLoader.load(datasetPath);
        for (Document doc : docs) {
            upsertDocument(doc);
        }
        return docs.size();
    }

    public boolean addDocument(Document doc) {
        if (doc == null || !index.addDocument(doc)) {
            return false;
        }
        syncTrieForDocument(doc);
        return true;
    }

    public boolean updateDocument(Document doc) {
        if (doc == null || !index.updateDocument(doc)) {
            return false;
        }
        syncTrieForDocument(doc);
        return true;
    }

    public void upsertDocument(Document doc) {
        if (doc == null) {
            throw new IllegalArgumentException("Document must not be null");
        }
        index.upsertDocument(doc);
        syncTrieForDocument(doc);
    }

    public boolean deleteDocument(String docId) {
        Document removed = index.deleteDocument(docId);
        if (removed == null) {
            return false;
        }
        // [Member 2] Viết hàm trong PrefixTrie: void rebuildFromTerms(Set<String> terms)
        // trie.rebuildFromTerms(index.getAllTerms());
        return true;
    }

    // [Member 2] Viết hàm trong QueryEngine: SearchResponse search(String rawQuery, int topK)
    public SearchResponse search(String rawQuery, int topK) {
        // return queryEngine.search(rawQuery, topK);
        throw new UnsupportedOperationException("Waiting for QueryEngine.search");
    }

    public int getIndexedDocumentCount() {
        return index.size();
    }

    // [Member 2] Viết hàm trong PrefixTrie: void insertDocumentTerms(Document doc)
    private void syncTrieForDocument(Document doc) {
        // trie.insertDocumentTerms(doc);
    }

    public record SearchResponse(List<SearchResult> results, QueryStats stats) {
    }
}