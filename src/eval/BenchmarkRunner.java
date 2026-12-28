package eval;

import index.InvertedIndex;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import model.Document;
import model.QueryStats;
import search.PrefixTrie;
import search.QueryEngine;
import search.RankingPolicy;
import search.SearchEngine;
import search.SnippetHighlighter;

public final class BenchmarkRunner {

    private static final int WARMUP_ITERATIONS = 3;
    private static final int MEASURED_RUNS = 5;
    private static final int DEFAULT_TOP_K = 10;

    private static final List<String> TYPING_QUERIES = List.of(
            "binary search",
            "sea level",
            "market oil",
            "graph algorithm",
            "data structure"
    );

    public static void main(String[] args) {
        Path datasetPath = args.length > 0
                ? Paths.get(args[0])
                : Paths.get("data", "train.jsonl");

        Path outputDir = args.length > 1
                ? Paths.get(args[1])
                : Paths.get("data", "benchmark_results");

        List<Integer> scales;
        if (args.length > 2) {
            scales = List.of(
                    "full".equalsIgnoreCase(args[2]) ? Integer.MAX_VALUE : Integer.parseInt(args[2])
            );
        } else {
            scales = List.of(10_000, 100_000, Integer.MAX_VALUE);
        }

        try {
            runBenchmarks(datasetPath, outputDir, scales);
        } catch (IOException e) {
            System.err.println("Benchmark failed: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    public static void runBenchmarks(Path datasetPath, Path outputDir, List<Integer> scales) throws IOException {
        if (!Files.exists(datasetPath)) {
            throw new IOException("Dataset file not found: " + datasetPath.toAbsolutePath());
        }

        Files.createDirectories(outputDir);
        Path summaryCsv = outputDir.resolve("benchmark_summary.csv");
        Path keystrokeCsv = outputDir.resolve("keystroke_latency.csv");

        List<SummaryRow> summaryRows = new ArrayList<>();
        List<KeystrokeRow> keystrokeRows = new ArrayList<>();

        for (int maxDocs : scales) {
            List<Document> subset = loadSubset(datasetPath, maxDocs);
            if (subset.isEmpty()) {
                continue;
            }
            int warmups = (maxDocs == Integer.MAX_VALUE) ? 0 : WARMUP_ITERATIONS;
            int runs = (maxDocs == Integer.MAX_VALUE) ? 1 : MEASURED_RUNS;

            String scaleLabel = maxDocs == Integer.MAX_VALUE
                    ? "full_" + subset.size()
                    : String.valueOf(subset.size());

            for (int w = 0; w < warmups; w++) {
                BuildResult warm = buildEngine(subset);
                simulateKeystrokes(warm.engine(), TYPING_QUERIES, DEFAULT_TOP_K);
            }

            double buildTimeMsSum = 0.0;
            double updateTimeMsSum = 0.0;
            long measuredRamBytesSum = 0L;
            List<Double> allKeystrokeMs = new ArrayList<>();
            long totalPostingVisits = 0L;
            int totalKeystrokeEvents = 0;

            for (int r = 0; r < runs; r++) {
                long beforeBytes = usedHeapBytesAfterGc();
                BuildResult built = buildEngine(subset);
                long afterBytes = usedHeapBytesAfterGc();
                buildTimeMsSum += built.buildTimeMs();
                measuredRamBytesSum += Math.max(0L, afterBytes - beforeBytes);

                Document target = subset.get(subset.size() / 2);
                Document modified = new Document(
                        target.getId(),
                        target.getTitle() + " BenchmarkUpdate",
                        target.getDescription(),
                        target.getContent()
                );

                long upStart = System.nanoTime();
                built.engine().updateDocument(modified);
                built.engine().updateDocument(target);
                long upElapsed = Math.max(0L, System.nanoTime() - upStart);
                updateTimeMsSum += (upElapsed / 1_000_000.0) / 2.0;

                KeystrokeMetrics km = simulateKeystrokes(built.engine(), TYPING_QUERIES, DEFAULT_TOP_K);
                allKeystrokeMs.addAll(km.latenciesMs());
                totalPostingVisits += km.totalPostingVisits();
                totalKeystrokeEvents += km.keystrokeCount();
            }

            double avgBuildMs = buildTimeMsSum / runs;
            double avgUpdateMs = updateTimeMsSum / runs;
            long avgRamBytes = measuredRamBytesSum / runs;
            double avgPostingVisits = totalKeystrokeEvents == 0
                    ? 0.0
                    : ((double) totalPostingVisits) / totalKeystrokeEvents;

            double p50Ms = percentile(allKeystrokeMs, 0.50);
            double p95Ms = percentile(allKeystrokeMs, 0.95);

            SummaryRow row = new SummaryRow(
                    scaleLabel,
                    subset.size(),
                    avgBuildMs,
                    avgUpdateMs,
                    p50Ms,
                    p95Ms,
                    avgPostingVisits,
                    avgRamBytes
            );
            summaryRows.add(row);

            keystrokeRows.add(new KeystrokeRow(
                    scaleLabel,
                    subset.size(),
                    p50Ms,
                    p95Ms,
                    avgPostingVisits
            ));

            System.out.printf(
                    Locale.ROOT,
                    "[%s | n=%d] build=%.2f ms | update=%.2f ms | p50=%.3f ms | p95=%.3f ms | avgVisits=%.1f | measuredRAM=%.2f MB%n",
                    scaleLabel,
                    subset.size(),
                    avgBuildMs,
                    avgUpdateMs,
                    p50Ms,
                    p95Ms,
                    avgPostingVisits,
                    avgRamBytes / (1024.0 * 1024.0)
            );
        }

        writeSummaryCsv(summaryCsv, summaryRows);
        writeKeystrokeCsv(keystrokeCsv, keystrokeRows);
        System.out.println("Exported CSV files to: " + outputDir.toAbsolutePath());
    }

    private static BuildResult buildEngine(List<Document> docs) {
        InvertedIndex index = new InvertedIndex();
        PrefixTrie trie = new PrefixTrie();
        RankingPolicy policy = new RankingPolicy();
        SnippetHighlighter highlighter = new SnippetHighlighter();
        QueryEngine queryEngine = new QueryEngine(index, trie, policy, highlighter);
        SearchEngine engine = new SearchEngine(index, trie, queryEngine);

        long startNanos = System.nanoTime();
        for (Document doc : docs) {
            engine.upsertDocument(doc);
        }
        long elapsedNanos = Math.max(0L, System.nanoTime() - startNanos);

        return new BuildResult(engine, elapsedNanos / 1_000_000.0);
    }

    private static KeystrokeMetrics simulateKeystrokes(SearchEngine engine, List<String> queries, int topK) {
        List<Double> latenciesMs = new ArrayList<>();
        long visitsSum = 0L;
        int count = 0;

        for (String query : queries) {
            if (query == null || query.isBlank()) {
                continue;
            }
            String trimmed = query.trim();
            for (int len = 1; len <= trimmed.length(); len++) {
                String prefixInput = trimmed.substring(0, len);
                SearchEngine.SearchResponse resp = engine.searchLive(prefixInput, topK);
                QueryStats stats = resp.stats();
                if (stats != null) {
                    latenciesMs.add(stats.getLatencyMillis());
                    visitsSum += stats.getPostingVisits();
                }
                count++;
            }
        }

        return new KeystrokeMetrics(latenciesMs, visitsSum, count);
    }

    private static List<Document> loadSubset(Path datasetPath, int maxDocs) throws IOException {
        List<Document> docs = new ArrayList<>();
        index.DocumentLoader.load(datasetPath, maxDocs, docs::add);
        return docs;
    }

    private static long usedHeapBytesAfterGc() {
        System.gc();
        try {
            Thread.sleep(50);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        Runtime rt = Runtime.getRuntime();
        return Math.max(0L, rt.totalMemory() - rt.freeMemory());
    }

    private static double percentile(List<Double> values, double q) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int idx = (int) Math.ceil(q * sorted.size()) - 1;
        idx = Math.max(0, Math.min(idx, sorted.size() - 1));
        return sorted.get(idx);
    }

    private static void writeSummaryCsv(Path file, List<SummaryRow> rows) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            writer.write("scale,doc_count,build_time_ms,update_time_ms,keystroke_p50_ms,keystroke_p95_ms,avg_posting_visits,measured_ram_bytes\n");
            for (SummaryRow r : rows) {
                writer.write(String.format(
                        Locale.ROOT,
                        "%s,%d,%.4f,%.4f,%.4f,%.4f,%.2f,%d%n",
                        escapeCsv(r.scale()),
                        r.docCount(),
                        r.buildTimeMs(),
                        r.updateTimeMs(),
                        r.p50Ms(),
                        r.p95Ms(),
                        r.avgPostingVisits(),
                        r.measuredRamBytes()
                ));
            }
        }
    }

    private static void writeKeystrokeCsv(Path file, List<KeystrokeRow> rows) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            writer.write("scale,doc_count,p50_ms,p95_ms,avg_posting_visits\n");
            for (KeystrokeRow r : rows) {
                writer.write(String.format(
                        Locale.ROOT,
                        "%s,%d,%.4f,%.4f,%.2f%n",
                        escapeCsv(r.scale()),
                        r.docCount(),
                        r.p50Ms(),
                        r.p95Ms(),
                        r.avgPostingVisits()
                ));
            }
        }
    }

    private static String escapeCsv(String val) {
        if (val == null) {
            return "";
        }
        if (val.contains(",") || val.contains("\"") || val.contains("\n")) {
            return "\"" + val.replace("\"", "\"\"") + "\"";
        }
        return val;
    }

    private record BuildResult(
            SearchEngine engine,
            double buildTimeMs) {
    }

    private record KeystrokeMetrics(
            List<Double> latenciesMs,
            long totalPostingVisits,
            int keystrokeCount) {
    }

    private record SummaryRow(
            String scale,
            int docCount,
            double buildTimeMs,
            double updateTimeMs,
            double p50Ms,
            double p95Ms,
            double avgPostingVisits,
            long measuredRamBytes) {
    }

    private record KeystrokeRow(
            String scale,
            int docCount,
            double p50Ms,
            double p95Ms,
            double avgPostingVisits) {
    }
}