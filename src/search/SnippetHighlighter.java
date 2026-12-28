package search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import model.Document;

public final class SnippetHighlighter {

    private static final int DEFAULT_RADIUS = 60;

    private record Span(int start, int end) {
    }

    public String highlight(Document doc, List<String> queryTerms) {
        return highlight(doc, queryTerms, DEFAULT_RADIUS);
    }

    public String highlight(Document doc, List<String> queryTerms, int radius) {
        if (doc == null) {
            return "";
        }
        String source = !doc.getContent().isBlank()
                ? doc.getContent()
                : (!doc.getDescription().isBlank() ? doc.getDescription() : doc.getTitle());
        if (source == null || source.isBlank()) {
            return "";
        }

        String cleaned = source.replaceAll("\\s+", " ").trim();
        String lower = cleaned.toLowerCase(Locale.ROOT);

        List<Span> matches = findMatches(lower, queryTerms);
        if (matches.isEmpty()) {
            int end = Math.min(cleaned.length(), radius * 2);
            return end < cleaned.length() ? cleaned.substring(0, end) + "..." : cleaned;
        }

        Span first = matches.get(0);
        int winStart = Math.max(0, first.start() - radius);
        int winEnd = Math.min(cleaned.length(), first.end() + radius);

        for (Span span : matches) {
            if (span.start() >= winStart && span.end() <= winEnd) {
                continue;
            }
            if (span.start() < winStart && winStart - span.start() <= radius / 2) {
                winStart = Math.max(0, span.start() - 15);
            } else if (span.end() > winEnd && span.end() - winEnd <= radius / 2) {
                winEnd = Math.min(cleaned.length(), span.end() + 15);
            }
        }

        List<Span> windowMatches = new ArrayList<>();
        for (Span span : matches) {
            if (span.end() > winStart && span.start() < winEnd) {
                int s = Math.max(winStart, span.start());
                int e = Math.min(winEnd, span.end());
                if (s < e) {
                    windowMatches.add(new Span(s, e));
                }
            }
        }
        List<Span> merged = mergeSpans(windowMatches);

        StringBuilder sb = new StringBuilder();
        if (winStart > 0) {
            sb.append("...");
        }
        int cursor = winStart;
        for (Span span : merged) {
            if (cursor < span.start()) {
                sb.append(cleaned, cursor, span.start());
            }
            sb.append('[').append(cleaned, span.start(), span.end()).append(']');
            cursor = span.end();
        }
        if (cursor < winEnd) {
            sb.append(cleaned, cursor, winEnd);
        }
        if (winEnd < cleaned.length()) {
            sb.append("...");
        }
        return sb.toString().trim();
    }

    private List<Span> findMatches(String lowerText, List<String> queryTerms) {
        if (queryTerms == null || queryTerms.isEmpty()) {
            return List.of();
        }
        List<Span> raw = new ArrayList<>();
        for (String term : queryTerms) {
            if (term == null || term.isBlank()) {
                continue;
            }
            String target = term.toLowerCase(Locale.ROOT);
            int fromIndex = 0;
            while (fromIndex < lowerText.length()) {
                int idx = lowerText.indexOf(target, fromIndex);
                if (idx < 0) {
                    break;
                }
                raw.add(new Span(idx, idx + target.length()));
                fromIndex = idx + target.length();
            }
        }
        raw.sort(Comparator.comparingInt(Span::start).thenComparingInt(Span::end));
        return mergeSpans(raw);
    }

    private List<Span> mergeSpans(List<Span> spans) {
        if (spans.isEmpty()) {
            return List.of();
        }
        List<Span> merged = new ArrayList<>(spans.size());
        Span current = spans.get(0);
        for (int i = 1; i < spans.size(); i++) {
            Span next = spans.get(i);
            if (next.start() <= current.end()) {
                current = new Span(current.start(), Math.max(current.end(), next.end()));
            } else {
                merged.add(current);
                current = next;
            }
        }
        merged.add(current);
        return merged;
    }
}