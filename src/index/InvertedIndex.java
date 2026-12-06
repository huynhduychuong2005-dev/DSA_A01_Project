package index;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import model.Document;

public final class InvertedIndex {
    public static final String FIELD_TITLE = "title";
    public static final String FIELD_DESCRIPTION = "description";
    public static final String FIELD_CONTENT = "content";

    private final Map<String, Document> documents = new HashMap<>();
    private final Map<String, Map<String, Map<String, Integer>>> index = new HashMap<>();
    private final Map<String, Map<String, Set<String>>> docTermsByField = new HashMap<>();

    public synchronized boolean addDocument(Document doc) {
        if (doc == null) {
            throw new IllegalArgumentException("Document must not be null");
        }
        String docId = doc.getId();
        if (documents.containsKey(docId)) {
            return false;
        }
        documents.put(docId, doc);
        indexDocument(doc);
        return true;
    }

    public synchronized boolean updateDocument(Document doc) {
        if (doc == null) {
            throw new IllegalArgumentException("Document must not be null");
        }
        String docId = doc.getId();
        if (!documents.containsKey(docId)) {
            return false;
        }
        removeDocumentIndex(docId);
        documents.put(docId, doc);
        indexDocument(doc);
        return true;
    }

    public synchronized boolean upsertDocument(Document doc) {
        if (doc == null) {
            throw new IllegalArgumentException("Document must not be null");
        }
        String docId = doc.getId();
        if (documents.containsKey(docId)) {
            removeDocumentIndex(docId);
        }
        documents.put(docId, doc);
        indexDocument(doc);
        return true;
    }

    public synchronized Document deleteDocument(String docId) {
        if (docId == null || docId.isBlank()) {
            return null;
        }
        Document removed = documents.remove(docId.trim());
        if (removed != null) {
            removeDocumentIndex(removed.getId());
        }
        return removed;
    }

    public synchronized void indexAll(Iterable<Document> docs) {
        if (docs == null) {
            throw new IllegalArgumentException("Documents iterable must not be null");
        }
        for (Document doc : docs) {
            upsertDocument(doc);
        }
    }

    public synchronized void clear() {
        documents.clear();
        index.clear();
        docTermsByField.clear();
    }

    public synchronized Document getDocument(String docId) {
        if (docId == null || docId.isBlank()) {
            return null;
        }
        return documents.get(docId.trim());
    }

    public synchronized boolean containsDocument(String docId) {
        if (docId == null || docId.isBlank()) {
            return false;
        }
        return documents.containsKey(docId.trim());
    }

    public synchronized int size() {
        return documents.size();
    }

    public synchronized int uniqueTermCount() {
        return index.size();
    }

    public synchronized Set<String> getAllTerms() {
        return Collections.unmodifiableSet(new HashSet<>(index.keySet()));
    }

    public synchronized Map<String, Map<String, Integer>> getPostings(String term) {
        if (term == null || term.isBlank()) {
            return Map.of();
        }
        Map<String, Map<String, Integer>> byField = index.get(term);
        if (byField == null || byField.isEmpty()) {
            return Map.of();
        }
        Map<String, Map<String, Integer>> copy = new HashMap<>(byField.size());
        for (Map.Entry<String, Map<String, Integer>> entry : byField.entrySet()) {
            copy.put(entry.getKey(), Collections.unmodifiableMap(new HashMap<>(entry.getValue())));
        }
        return Collections.unmodifiableMap(copy);
    }

    public synchronized Map<String, Integer> getFieldPostings(String term, String field) {
        if (term == null || field == null) {
            return Map.of();
        }
        Map<String, Map<String, Integer>> byField = index.get(term);
        if (byField == null) {
            return Map.of();
        }
        Map<String, Integer> docFreqs = byField.get(field);
        if (docFreqs == null || docFreqs.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new HashMap<>(docFreqs));
    }

    public synchronized int getTermFrequency(String term, String field, String docId) {
        if (term == null || field == null || docId == null) {
            return 0;
        }
        Map<String, Map<String, Integer>> byField = index.get(term);
        if (byField == null) {
            return 0;
        }
        Map<String, Integer> docFreqs = byField.get(field);
        if (docFreqs == null) {
            return 0;
        }
        return docFreqs.getOrDefault(docId, 0);
    }

    private void indexDocument(Document doc) {
        String docId = doc.getId();
        Map<String, Set<String>> fieldMap = new HashMap<>(3);
        indexField(docId, FIELD_TITLE, doc.getTitle(), fieldMap);
        indexField(docId, FIELD_DESCRIPTION, doc.getDescription(), fieldMap);
        indexField(docId, FIELD_CONTENT, doc.getContent(), fieldMap);
        docTermsByField.put(docId, fieldMap);
    }

    private void indexField(
            String docId,
            String field,
            String rawText,
            Map<String, Set<String>> fieldMap) {
        List<String> tokens = TextNormalizer.tokenize(rawText);
        if (tokens.isEmpty()) {
            return;
        }

        Map<String, Integer> localCounts = new HashMap<>();
        for (String token : tokens) {
            localCounts.put(token, localCounts.getOrDefault(token, 0) + 1);
        }

        Set<String> termsInField = new HashSet<>(localCounts.keySet());
        fieldMap.put(field, termsInField);

        for (Map.Entry<String, Integer> entry : localCounts.entrySet()) {
            String term = entry.getKey();
            int tf = entry.getValue();

            Map<String, Map<String, Integer>> byField =
                    index.computeIfAbsent(term, k -> new HashMap<>());
            Map<String, Integer> docFreqs =
                    byField.computeIfAbsent(field, k -> new HashMap<>());
            docFreqs.put(docId, tf);
        }
    }

    private void removeDocumentIndex(String docId) {
        Map<String, Set<String>> fieldMap = docTermsByField.remove(docId);
        if (fieldMap == null) {
            return;
        }

        for (Map.Entry<String, Set<String>> fieldEntry : fieldMap.entrySet()) {
            String field = fieldEntry.getKey();
            Set<String> terms = fieldEntry.getValue();

            for (String term : terms) {
                Map<String, Map<String, Integer>> byField = index.get(term);
                if (byField == null) {
                    continue;
                }
                Map<String, Integer> docFreqs = byField.get(field);
                if (docFreqs != null) {
                    docFreqs.remove(docId);
                    if (docFreqs.isEmpty()) {
                        byField.remove(field);
                    }
                }
                if (byField.isEmpty()) {
                    index.remove(term);
                }
            }
        }
    }
}