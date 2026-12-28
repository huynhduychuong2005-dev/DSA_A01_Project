package model;

import java.util.Objects;

public final class QueryStats {
    private final String rawQuery;
    private final long latencyNanos;
    private final int postingVisits;
    private final int expandedTerms;
    private final int totalMatches;
    private final int indexedDocuments;

    public QueryStats(
            String rawQuery,
            long latencyNanos,
            int postingVisits,
            int expandedTerms,
            int totalMatches,
            int indexedDocuments) {
        if (latencyNanos < 0
                || postingVisits < 0
                || expandedTerms < 0
                || totalMatches < 0
                || indexedDocuments < 0) {
            throw new IllegalArgumentException("Query stats metrics must not be negative");
        }
        this.rawQuery = rawQuery == null ? "" : rawQuery;
        this.latencyNanos = latencyNanos;
        this.postingVisits = postingVisits;
        this.expandedTerms = expandedTerms;
        this.totalMatches = totalMatches;
        this.indexedDocuments = indexedDocuments;
    }

    public String getRawQuery() {
        return rawQuery;
    }

    public long getLatencyNanos() {
        return latencyNanos;
    }

    public double getLatencyMillis() {
        return latencyNanos / 1_000_000.0;
    }

    public int getPostingVisits() {
        return postingVisits;
    }

    public int getExpandedTerms() {
        return expandedTerms;
    }

    public int getTotalMatches() {
        return totalMatches;
    }

    public int getIndexedDocuments() {
        return indexedDocuments;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof QueryStats other)) {
            return false;
        }
        return latencyNanos == other.latencyNanos
                && postingVisits == other.postingVisits
                && expandedTerms == other.expandedTerms
                && totalMatches == other.totalMatches
                && indexedDocuments == other.indexedDocuments
                && rawQuery.equals(other.rawQuery);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                rawQuery,
                latencyNanos,
                postingVisits,
                expandedTerms,
                totalMatches,
                indexedDocuments);
    }

    @Override
    public String toString() {
        return "QueryStats{rawQuery='" + rawQuery
                + "', latencyNanos=" + latencyNanos
                + ", postingVisits=" + postingVisits
                + ", expandedTerms=" + expandedTerms
                + ", totalMatches=" + totalMatches
                + ", indexedDocuments=" + indexedDocuments + "}";
    }
}