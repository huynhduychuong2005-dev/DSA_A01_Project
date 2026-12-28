package index;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import model.Document;

public final class InvertedIndex {

    public static final String FIELD_TITLE = "title";
    public static final String FIELD_DESCRIPTION = "description";
    public static final String FIELD_CONTENT = "content";

    public static final int SLOT_TITLE = 0;
    public static final int SLOT_DESC = 1;
    public static final int SLOT_CONTENT = 2;

    private static final int MASK_TITLE = 1;
    private static final int MASK_DESC = 1 << 1;
    private static final int MASK_CONTENT = 1 << 2;

    private static final class IntIntMap {
        private int[] keys;
        private int[] values;
        private int size;

        IntIntMap(int initialCapacity) {
            int cap = Math.max(4, Integer.highestOneBit(initialCapacity - 1) << 1);
            keys = new int[cap];
            values = new int[cap];
            Arrays.fill(keys, Integer.MIN_VALUE);
        }

        int size() {
            return size;
        }

        boolean isEmpty() {
            return size == 0;
        }

        void put(int key, int value) {
            if ((size + 1) * 10 >= keys.length * 7) {
                resize(keys.length * 2);
            }
            int mask = keys.length - 1;
            int pos = mix(key) & mask;
            while (true) {
                int k = keys[pos];
                if (k == Integer.MIN_VALUE) {
                    keys[pos] = key;
                    values[pos] = value;
                    size++;
                    return;
                }
                if (k == key) {
                    values[pos] = value;
                    return;
                }
                pos = (pos + 1) & mask;
            }
        }

        void remove(int key) {
            int mask = keys.length - 1;
            int pos = mix(key) & mask;
            while (true) {
                int k = keys[pos];
                if (k == Integer.MIN_VALUE) {
                    return;
                }
                if (k == key) {
                    size--;
                    shiftCluster(pos);
                    return;
                }
                pos = (pos + 1) & mask;
            }
        }

        private void shiftCluster(int pos) {
            int mask = keys.length - 1;
            int slot = pos;
            while (true) {
                pos = (pos + 1) & mask;
                int k = keys[pos];
                if (k == Integer.MIN_VALUE) {
                    keys[slot] = Integer.MIN_VALUE;
                    values[slot] = 0;
                    return;
                }
                int natural = mix(k) & mask;
                boolean outside = (slot <= pos)
                        ? (natural <= slot || natural > pos)
                        : (natural <= slot && natural > pos);
                if (outside) {
                    keys[slot] = k;
                    values[slot] = values[pos];
                    slot = pos;
                }
            }
        }

        private void resize(int newCap) {
            int[] oldKeys = keys;
            int[] oldVals = values;
            keys = new int[newCap];
            values = new int[newCap];
            Arrays.fill(keys, Integer.MIN_VALUE);
            size = 0;
            for (int i = 0; i < oldKeys.length; i++) {
                if (oldKeys[i] != Integer.MIN_VALUE) {
                    put(oldKeys[i], oldVals[i]);
                }
            }
        }

        private static int mix(int x) {
            x ^= (x >>> 16);
            x *= 0x7feb352d;
            x ^= (x >>> 15);
            x *= 0x846ca68b;
            x ^= (x >>> 16);
            return x;
        }

        void forEach(IntIntConsumer consumer) {
            for (int i = 0; i < keys.length; i++) {
                if (keys[i] != Integer.MIN_VALUE) {
                    consumer.accept(keys[i], values[i]);
                }
            }
        }
    }

    @FunctionalInterface
    private interface IntIntConsumer {
        void accept(int key, int value);
    }

    private static final class TermPostings {
        final int termId;
        final IntIntMap[] bySlot = new IntIntMap[3];

        TermPostings(int termId) {
            this.termId = termId;
        }

        IntIntMap getOrCreate(int slot) {
            IntIntMap m = bySlot[slot];
            if (m == null) {
                m = new IntIntMap(4);
                bySlot[slot] = m;
            }
            return m;
        }

        IntIntMap get(int slot) {
            return bySlot[slot];
        }

        boolean isEmpty() {
            return (bySlot[0] == null || bySlot[0].isEmpty())
                    && (bySlot[1] == null || bySlot[1].isEmpty())
                    && (bySlot[2] == null || bySlot[2].isEmpty());
        }
    }

    private static final class DocTerms {
        final int[] termIds;
        final byte[] masks;

        DocTerms(int[] termIds, byte[] masks) {
            this.termIds = termIds;
            this.masks = masks;
        }
    }

    private final Map<String, Document> documents = new HashMap<>();
    private final Map<String, Integer> docIdToIdx = new HashMap<>();
    private final List<String> docIdxToId = new ArrayList<>();
    private final Map<String, TermPostings> index = new HashMap<>();
    private final List<String> termIdToTerm = new ArrayList<>();
    private final ArrayDeque<Integer> freeTermIds = new ArrayDeque<>();
    private final Map<Integer, DocTerms> termMaskByDoc = new HashMap<>();

    public synchronized Map<String, int[]> addDocument(Document doc) {
        if (doc == null) {
            throw new IllegalArgumentException("Document must not be null");
        }
        String docId = doc.getId();
        if (documents.containsKey(docId)) {
            return null;
        }
        int docIdx = getOrAssignDocIdx(docId);
        documents.put(docId, doc);
        return indexDocument(docIdx, doc);
    }

    public synchronized Map<String, int[]> updateDocument(Document doc) {
        if (doc == null) {
            throw new IllegalArgumentException("Document must not be null");
        }
        String docId = doc.getId();
        Integer existingIdx = docIdToIdx.get(docId);
        if (existingIdx == null || !documents.containsKey(docId)) {
            return null;
        }
        removeDocumentIndex(existingIdx);
        documents.put(docId, doc);
        return indexDocument(existingIdx, doc);
    }

    public synchronized Map<String, int[]> upsertDocument(Document doc) {
        if (doc == null) {
            throw new IllegalArgumentException("Document must not be null");
        }
        String docId = doc.getId();
        Integer existingIdx = docIdToIdx.get(docId);
        int docIdx;
        if (existingIdx != null && documents.containsKey(docId)) {
            removeDocumentIndex(existingIdx);
            docIdx = existingIdx;
        } else {
            docIdx = getOrAssignDocIdx(docId);
        }
        documents.put(docId, doc);
        return indexDocument(docIdx, doc);
    }

    public synchronized Document deleteDocument(String docId) {
        if (docId == null || docId.isBlank()) {
            return null;
        }
        String key = docId.trim();
        Document removed = documents.remove(key);
        if (removed != null) {
            Integer idx = docIdToIdx.remove(key);
            if (idx != null) {
                removeDocumentIndex(idx);
                docIdxToId.set(idx, null);
            }
        }
        return removed;
    }

    public synchronized void clear() {
        documents.clear();
        docIdToIdx.clear();
        docIdxToId.clear();
        index.clear();
        termIdToTerm.clear();
        freeTermIds.clear();
        termMaskByDoc.clear();
    }

    public synchronized Document getDocument(String docId) {
        if (docId == null || docId.isBlank()) {
            return null;
        }
        return documents.get(docId.trim());
    }

    public synchronized int size() {
        return documents.size();
    }

    public synchronized int uniqueTermCount() {
        return index.size();
    }

    public synchronized Map<String, Integer> getFieldPostings(String term, String field) {
        if (term == null || field == null) {
            return Map.of();
        }
        int slot = slotOf(field);
        if (slot < 0) {
            return Map.of();
        }
        TermPostings postings = index.get(term);
        if (postings == null) {
            return Map.of();
        }
        IntIntMap map = postings.get(slot);
        if (map == null || map.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> copy = new HashMap<>(map.size());
        map.forEach((docIdx, tf) -> {
            String docId = docIdxToId.get(docIdx);
            if (docId != null) {
                copy.put(docId, tf);
            }
        });
        return copy.isEmpty() ? Map.of() : Collections.unmodifiableMap(copy);
    }

    private int getOrAssignDocIdx(String docId) {
        Integer existing = docIdToIdx.get(docId);
        if (existing != null) {
            return existing;
        }
        int idx = docIdxToId.size();
        docIdxToId.add(docId);
        docIdToIdx.put(docId, idx);
        return idx;
    }

    private static int slotOf(String field) {
        return switch (field) {
            case FIELD_TITLE -> SLOT_TITLE;
            case FIELD_DESCRIPTION -> SLOT_DESC;
            case FIELD_CONTENT -> SLOT_CONTENT;
            default -> -1;
        };
    }

    private int assignTermId(String term) {
        Integer reused = freeTermIds.pollFirst();
        if (reused != null) {
            termIdToTerm.set(reused, term);
            return reused;
        }
        int id = termIdToTerm.size();
        termIdToTerm.add(term);
        return id;
    }

    private Map<String, int[]> indexDocument(int docIdx, Document doc) {
        Map<String, int[]> termFieldCounts = new HashMap<>();
        countFieldInto(doc.getTitle(), SLOT_TITLE, termFieldCounts);
        countFieldInto(doc.getDescription(), SLOT_DESC, termFieldCounts);
        countFieldInto(doc.getContent(), SLOT_CONTENT, termFieldCounts);

        if (termFieldCounts.isEmpty()) {
            return Map.of();
        }

        int n = termFieldCounts.size();
        int[] termIds = new int[n];
        byte[] masks = new byte[n];
        int pos = 0;

        for (Map.Entry<String, int[]> entry : termFieldCounts.entrySet()) {
            String term = entry.getKey();
            int[] counts = entry.getValue();
            TermPostings postings = index.get(term);
            if (postings == null) {
                int termId = assignTermId(term);
                postings = new TermPostings(termId);
                index.put(term, postings);
            }
            int mask = 0;
            if (counts[SLOT_TITLE] > 0) {
                postings.getOrCreate(SLOT_TITLE).put(docIdx, counts[SLOT_TITLE]);
                mask |= MASK_TITLE;
            }
            if (counts[SLOT_DESC] > 0) {
                postings.getOrCreate(SLOT_DESC).put(docIdx, counts[SLOT_DESC]);
                mask |= MASK_DESC;
            }
            if (counts[SLOT_CONTENT] > 0) {
                postings.getOrCreate(SLOT_CONTENT).put(docIdx, counts[SLOT_CONTENT]);
                mask |= MASK_CONTENT;
            }
            if (mask != 0) {
                termIds[pos] = postings.termId;
                masks[pos] = (byte) mask;
                pos++;
            }
        }
        if (pos == 0) {
            return Map.of();
        }
        if (pos < n) {
            termIds = Arrays.copyOf(termIds, pos);
            masks = Arrays.copyOf(masks, pos);
        }
        termMaskByDoc.put(docIdx, new DocTerms(termIds, masks));
        return termFieldCounts;
    }

    private void countFieldInto(String rawText, int slot, Map<String, int[]> termFieldCounts) {
        TextNormalizer.forEachToken(rawText, token -> {
            if (token.isEmpty()) {
                return;
            }
            int[] counts = termFieldCounts.get(token);
            if (counts == null) {
                counts = new int[3];
                termFieldCounts.put(token, counts);
            }
            counts[slot]++;
        });
    }

    private void removeDocumentIndex(int docIdx) {
        DocTerms docTerms = termMaskByDoc.remove(docIdx);
        if (docTerms == null) {
            return;
        }
        int[] termIds = docTerms.termIds;
        byte[] masks = docTerms.masks;
        for (int i = 0; i < termIds.length; i++) {
            int termId = termIds[i];
            String term = (termId >= 0 && termId < termIdToTerm.size()) ? termIdToTerm.get(termId) : null;
            if (term == null) {
                continue;
            }
            TermPostings postings = index.get(term);
            if (postings == null) {
                continue;
            }
            int mask = masks[i];
            if ((mask & MASK_TITLE) != 0) {
                removeFromSlot(postings, SLOT_TITLE, docIdx);
            }
            if ((mask & MASK_DESC) != 0) {
                removeFromSlot(postings, SLOT_DESC, docIdx);
            }
            if ((mask & MASK_CONTENT) != 0) {
                removeFromSlot(postings, SLOT_CONTENT, docIdx);
            }
            if (postings.isEmpty()) {
                index.remove(term);
                termIdToTerm.set(termId, null);
                freeTermIds.addLast(termId);
            }
        }
    }

    private void removeFromSlot(TermPostings postings, int slot, int docIdx) {
        IntIntMap map = postings.bySlot[slot];
        if (map == null) {
            return;
        }
        map.remove(docIdx);
        if (map.isEmpty()) {
            postings.bySlot[slot] = null;
        }
    }
}