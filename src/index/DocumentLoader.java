package index;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import model.Document;

public final class DocumentLoader {
    private DocumentLoader() {
    }

    public static List<Document> load(Path filePath) throws IOException {
        List<Document> documents = new ArrayList<>();
        load(filePath, Integer.MAX_VALUE, documents::add);
        return documents;
    }

    public static int load(Path filePath, int maxDocs, Consumer<Document> consumer) throws IOException {
        if (filePath == null) {
            throw new IllegalArgumentException("File path must not be null");
        }
        if (consumer == null) {
            throw new IllegalArgumentException("Document consumer must not be null");
        }
        if (!Files.isRegularFile(filePath)) {
            throw new IOException("File not found: " + filePath);
        }

        int effectiveLimit = (maxDocs <= 0) ? Integer.MAX_VALUE : maxDocs;
        String fileName = filePath.getFileName().toString().toLowerCase();
        if (fileName.endsWith(".jsonl") || fileName.endsWith(".ndjson")) {
            return loadJsonl(filePath, effectiveLimit, consumer);
        }
        if (fileName.endsWith(".csv")) {
            return loadCsv(filePath, effectiveLimit, consumer);
        }
        throw new IllegalArgumentException("Unsupported dataset format: " + fileName);
    }

    public static List<Document> loadCsv(Path csvPath) throws IOException {
        List<Document> documents = new ArrayList<>();
        loadCsv(csvPath, Integer.MAX_VALUE, documents::add);
        return documents;
    }

    public static int loadCsv(Path csvPath, int maxDocs, Consumer<Document> consumer) throws IOException {
        int effectiveLimit = (maxDocs <= 0) ? Integer.MAX_VALUE : maxDocs;
        int loaded = 0;
        try (BufferedReader reader = Files.newBufferedReader(csvPath, StandardCharsets.UTF_8)) {
            String headerLine = reader.readLine();
            if (headerLine == null) {
                return 0;
            }
            if (!headerLine.isEmpty() && headerLine.charAt(0) == '\uFEFF') {
                headerLine = headerLine.substring(1);
            }

            List<String> headers = parseCsvLine(headerLine);
            Map<String, Integer> colIndex = new HashMap<>();
            for (int i = 0; i < headers.size(); i++) {
                colIndex.put(headers.get(i).trim().toLowerCase(), i);
            }

            int idCol = colIndex.getOrDefault("id", 0);
            int titleCol = colIndex.getOrDefault("title", 1);
            int descCol = colIndex.getOrDefault("description", 2);
            int contentCol = colIndex.getOrDefault("content", 3);

            int rowNumber = 1;
            String line;
            while (loaded < effectiveLimit && (line = reader.readLine()) != null) {
                rowNumber++;
                if (line.isBlank()) {
                    continue;
                }
                List<String> fields = parseCsvLine(line);
                String rawId = getField(fields, idCol);
                String id = rawId.isBlank() ? "row-" + rowNumber : rawId.trim();
                String title = getField(fields, titleCol);
                String description = getField(fields, descCol);
                String content = getField(fields, contentCol);

                consumer.accept(new Document(id, title, description, content));
                loaded++;
            }
        }
        return loaded;
    }

    public static List<Document> loadJsonl(Path jsonlPath) throws IOException {
        List<Document> documents = new ArrayList<>();
        loadJsonl(jsonlPath, Integer.MAX_VALUE, documents::add);
        return documents;
    }

    public static int loadJsonl(Path jsonlPath, int maxDocs, Consumer<Document> consumer) throws IOException {
        int effectiveLimit = (maxDocs <= 0) ? Integer.MAX_VALUE : maxDocs;
        int loaded = 0;
        try (BufferedReader reader = Files.newBufferedReader(jsonlPath, StandardCharsets.UTF_8)) {
            int lineNumber = 0;
            String line;
            while (loaded < effectiveLimit && (line = reader.readLine()) != null) {
                lineNumber++;
                if (!line.isEmpty() && line.charAt(0) == '\uFEFF') {
                    line = line.substring(1);
                }
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }

                String rawId = extractJsonString(trimmed, "id");
                String id = rawId.isBlank() ? "line-" + lineNumber : rawId.trim();
                String title = extractJsonString(trimmed, "title");
                String description = extractJsonString(trimmed, "description");
                String content = extractJsonString(trimmed, "content");

                consumer.accept(new Document(id, title, description, content));
                loaded++;
            }
        }
        return loaded;
    }

    private static String getField(List<String> fields, int index) {
        if (index < 0 || index >= fields.size()) {
            return "";
        }
        return fields.get(index);
    }

    private static List<String> parseCsvLine(String line) {
        List<String> values = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    values.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(ch);
                }
            }
        }
        values.add(current.toString());
        return values;
    }

    private static String extractJsonString(String json, String key) {
        String pattern = "\"" + key + "\"";
        int keyPos = json.indexOf(pattern);
        if (keyPos < 0) {
            return "";
        }
        int colonPos = json.indexOf(':', keyPos + pattern.length());
        if (colonPos < 0) {
            return "";
        }
        int i = colonPos + 1;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) {
            i++;
        }
        if (i >= json.length() || json.charAt(i) != '"') {
            return "";
        }
        i++;

        StringBuilder sb = new StringBuilder();
        while (i < json.length()) {
            char ch = json.charAt(i);
            if (ch == '"') {
                break;
            }
            if (ch == '\\' && i + 1 < json.length()) {
                i++;
                char esc = json.charAt(i);
                switch (esc) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (i + 4 < json.length()) {
                            String hex = json.substring(i + 1, i + 5);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                                i += 4;
                            } catch (NumberFormatException ignored) {
                                sb.append(esc);
                            }
                        }
                    }
                    default -> sb.append(esc);
                }
            } else {
                sb.append(ch);
            }
            i++;
        }
        return sb.toString();
    }
}