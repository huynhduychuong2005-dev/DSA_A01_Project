package model;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

public final class SearchResult implements Comparable<SearchResult> {
    private final String documentId;
    private final String title;
    private final double score;
    private final String snippet;
    private final Set<String> matchedFields;

    public SearchResult(
            String documentId,
            String title,
            double score,
            String snippet,
            Set<String> matchedFields) {
        if (documentId == null || documentId.isBlank()) {
            throw new IllegalArgumentException("Document id must not be blank");
        }
        if (Double.isNaN(score) || Double.isInfinite(score)) {
            throw new IllegalArgumentException("Score must be finite");
        }
        this.documentId = documentId.trim();
        this.title = title == null ? "" : title;
        this.score = score;
        this.snippet = snippet == null ? "" : snippet;
        if (matchedFields == null || matchedFields.isEmpty()) {
            this.matchedFields = Set.of();
        } else {
            Set<String> cleaned = new LinkedHashSet<>();
            for (String field : matchedFields) {
                if (field != null && !field.isBlank()) {
                    cleaned.add(field.trim());
                }
            }
            this.matchedFields = Collections.unmodifiableSet(cleaned);
        }
    }

    public String getDocumentId() {
        return documentId;
    }

    public String getTitle() {
        return title;
    }

    public double getScore() {
        return score;
    }

    public String getSnippet() {
        return snippet;
    }

    public Set<String> getMatchedFields() {
        return matchedFields;
    }

    @Override
    public int compareTo(SearchResult other) {
        int byScore = Double.compare(other.score, this.score);
        if (byScore != 0) {
            return byScore;
        }
        return this.documentId.compareTo(other.documentId);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SearchResult other)) {
            return false;
        }
        return Double.compare(other.score, score) == 0
                && documentId.equals(other.documentId)
                && title.equals(other.title)
                && snippet.equals(other.snippet)
                && matchedFields.equals(other.matchedFields);
    }

    @Override
    public int hashCode() {
        return Objects.hash(documentId, title, score, snippet, matchedFields);
    }

    @Override
    public String toString() {
        return "SearchResult{documentId='" + documentId
                + "', score=" + score
                + ", matchedFields=" + matchedFields + "}";
    }
}