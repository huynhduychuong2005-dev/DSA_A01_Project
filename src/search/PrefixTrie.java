package search;

import index.InvertedIndex;
import index.TextNormalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import model.Document;

public final class PrefixTrie {

    private static final class TrieNode {
        char[] keys;
        TrieNode[] children;
        int childCount;
        boolean isEndOfWord;
        int frequency;

        TrieNode getChild(char ch) {
            if (childCount == 0) {
                return null;
            }
            for (int i = 0; i < childCount; i++) {
                if (keys[i] == ch) {
                    return children[i];
                }
            }
            return null;
        }

        TrieNode getOrCreateChild(char ch) {
            if (childCount == 0) {
                keys = new char[2];
                children = new TrieNode[2];
                TrieNode created = new TrieNode();
                keys[0] = ch;
                children[0] = created;
                childCount = 1;
                return created;
            }
            for (int i = 0; i < childCount; i++) {
                if (keys[i] == ch) {
                    return children[i];
                }
            }
            if (childCount == keys.length) {
                int newCap = keys.length * 2;
                keys = Arrays.copyOf(keys, newCap);
                children = Arrays.copyOf(children, newCap);
            }
            TrieNode created = new TrieNode();
            keys[childCount] = ch;
            children[childCount] = created;
            childCount++;
            return created;
        }

        void clearChildren() {
            keys = null;
            children = null;
            childCount = 0;
        }

        void removeChild(char ch) {
            for (int i = 0; i < childCount; i++) {
                if (keys[i] == ch) {
                    int last = childCount - 1;
                    keys[i] = keys[last];
                    children[i] = children[last];
                    children[last] = null;
                    childCount = last;
                    if (childCount == 0) {
                        keys = null;
                        children = null;
                    }
                    return;
                }
            }
        }
    }

    private final TrieNode root = new TrieNode();
    private int distinctTermCount = 0;

    private void insertNormalizedToken(String token, int weight) {
        if (token == null || token.isEmpty() || weight <= 0) {
            return;
        }
        TrieNode curr = root;
        for (int i = 0; i < token.length(); i++) {
            curr = curr.getOrCreateChild(token.charAt(i));
        }
        if (!curr.isEndOfWord) {
            curr.isEndOfWord = true;
            distinctTermCount++;
        }
        curr.frequency += weight;
    }

    private void removeNormalizedToken(String token, int weight) {
        if (token == null || token.isEmpty() || weight <= 0) {
            return;
        }
        int len = token.length();
        TrieNode[] path = new TrieNode[len + 1];
        path[0] = root;
        TrieNode curr = root;
        for (int i = 0; i < len; i++) {
            curr = curr.getChild(token.charAt(i));
            if (curr == null) {
                return;
            }
            path[i + 1] = curr;
        }
        if (!curr.isEndOfWord) {
            return;
        }
        curr.frequency -= weight;
        if (curr.frequency <= 0) {
            curr.frequency = 0;
            curr.isEndOfWord = false;
            distinctTermCount--;
            for (int i = len; i >= 1; i--) {
                TrieNode node = path[i];
                if (!node.isEndOfWord && node.childCount == 0) {
                    path[i - 1].removeChild(token.charAt(i - 1));
                } else {
                    break;
                }
            }
        }
    }

    public synchronized void insertFieldCounts(Map<String, int[]> termFieldCounts) {
        if (termFieldCounts == null || termFieldCounts.isEmpty()) {
            return;
        }
        for (Map.Entry<String, int[]> entry : termFieldCounts.entrySet()) {
            int[] counts = entry.getValue();
            int weight = counts[InvertedIndex.SLOT_TITLE] * 2
                    + counts[InvertedIndex.SLOT_DESC]
                    + counts[InvertedIndex.SLOT_CONTENT];
            if (weight > 0) {
                insertNormalizedToken(entry.getKey(), weight);
            }
        }
    }

    public synchronized void removeDocumentTerms(Document doc) {
        if (doc == null) {
            return;
        }
        Map<String, Integer> termCounts = new HashMap<>();
        collectTokens(doc.getTitle(), termCounts, 2);
        collectTokens(doc.getDescription(), termCounts, 1);
        collectTokens(doc.getContent(), termCounts, 1);
        for (Map.Entry<String, Integer> entry : termCounts.entrySet()) {
            removeNormalizedToken(entry.getKey(), entry.getValue());
        }
    }

    public synchronized List<String> suggest(String prefix, int limit) {
        if (prefix == null || prefix.isBlank() || limit <= 0) {
            return List.of();
        }
        List<String> tokens = TextNormalizer.tokenize(prefix);
        if (tokens.isEmpty()) {
            return List.of();
        }
        String targetPrefix = tokens.get(tokens.size() - 1);
        TrieNode start = findNode(targetPrefix);
        if (start == null) {
            return List.of();
        }
        List<Suggestion> matches = new ArrayList<>();
        collectSuggestions(start, new StringBuilder(targetPrefix), matches);
        matches.sort(
                Comparator.comparingInt((Suggestion s) -> s.frequency).reversed()
                        .thenComparing(s -> s.word)
        );
        int size = Math.min(limit, matches.size());
        List<String> result = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            result.add(matches.get(i).word);
        }
        return result;
    }

    public synchronized void clear() {
        root.clearChildren();
        distinctTermCount = 0;
    }

    public synchronized int size() {
        return distinctTermCount;
    }

    private TrieNode findNode(String str) {
        TrieNode curr = root;
        for (int i = 0; i < str.length(); i++) {
            curr = curr.getChild(str.charAt(i));
            if (curr == null) {
                return null;
            }
        }
        return curr;
    }

    private void collectSuggestions(TrieNode node, StringBuilder currentWord, List<Suggestion> out) {
        if (node.isEndOfWord) {
            out.add(new Suggestion(currentWord.toString(), node.frequency));
        }
        for (int i = 0; i < node.childCount; i++) {
            currentWord.append(node.keys[i]);
            collectSuggestions(node.children[i], currentWord, out);
            currentWord.deleteCharAt(currentWord.length() - 1);
        }
    }

    private void collectTokens(String text, Map<String, Integer> counts, int multiplier) {
        if (text == null || text.isBlank()) {
            return;
        }
        TextNormalizer.forEachToken(text, token -> {
            if (!token.isEmpty()) {
                counts.merge(token, multiplier, Integer::sum);
            }
        });
    }

    private record Suggestion(String word, int frequency) {
    }
}