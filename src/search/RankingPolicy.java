package search;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import model.SearchResult;

public final class RankingPolicy {

    private static final double WEIGHT_TITLE = 3.0;
    private static final double WEIGHT_DESCRIPTION = 1.5;
    private static final double WEIGHT_CONTENT = 1.0;

    public double computeIdf(int totalDocs, int docFreq) {
        if (totalDocs <= 0 || docFreq <= 0) {
            return 0.0;
        }
        return Math.log(1.0 + ((double) totalDocs) / docFreq);
    }

    public double scoreDocument(int tfTitle, int tfDesc, int tfContent, double idf) {
        if (idf <= 0.0) {
            return 0.0;
        }
        double weightedTf =
                WEIGHT_TITLE * sublinearTf(tfTitle)
                        + WEIGHT_DESCRIPTION * sublinearTf(tfDesc)
                        + WEIGHT_CONTENT * sublinearTf(tfContent);
        return weightedTf * idf;
    }

    public List<SearchResult> selectTopK(List<SearchResult> candidates, int topK) {
        if (candidates == null || candidates.isEmpty() || topK <= 0) {
            return List.of();
        }

        PriorityQueue<SearchResult> minHeapWorstFirst = new PriorityQueue<>(
                Math.min(topK + 1, candidates.size()),
                (a, b) -> b.compareTo(a)
        );

        for (SearchResult item : candidates) {
            if (item == null) {
                continue;
            }
            if (minHeapWorstFirst.size() < topK) {
                minHeapWorstFirst.offer(item);
            } else {
                SearchResult worstInTopK = minHeapWorstFirst.peek();
                if (worstInTopK != null && item.compareTo(worstInTopK) < 0) {
                    minHeapWorstFirst.poll();
                    minHeapWorstFirst.offer(item);
                }
            }
        }

        List<SearchResult> result = new ArrayList<>(minHeapWorstFirst);
        result.sort(SearchResult::compareTo);
        return result;
    }

    private double sublinearTf(int tf) {
        if (tf <= 0) {
            return 0.0;
        }
        return 1.0 + Math.log(tf);
    }
}