package index;

import java.util.ArrayList;
import java.util.List;

public final class TextNormalizer {

    @FunctionalInterface
    public interface TokenConsumer {
        void accept(String token);
    }

    private TextNormalizer() {
    }

    public static void forEachToken(String text, TokenConsumer consumer) {
        if (text == null || text.isEmpty() || consumer == null) {
            return;
        }
        int len = text.length();
        StringBuilder current = new StringBuilder(16);
        for (int i = 0; i < len; i++) {
            char ch = text.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                current.append(Character.toLowerCase(ch));
            } else if (current.length() > 0) {
                consumer.accept(current.toString());
                current.setLength(0);
            }
        }
        if (current.length() > 0) {
            consumer.accept(current.toString());
        }
    }

    public static List<String> tokenize(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        int estimated = Math.max(4, Math.min(256, text.length() / 6));
        List<String> tokens = new ArrayList<>(estimated);
        forEachToken(text, tokens::add);
        return tokens.isEmpty() ? List.of() : tokens;
    }
}