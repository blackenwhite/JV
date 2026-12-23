package topk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class Ranks {
    public static List<BoardRow> topK(Map<String, Long> counts, int k) {
        List<BoardRow> rows = new ArrayList<>();
        counts.entrySet().stream()
                .filter(entry -> entry.getValue() > 0)
                .sorted(Comparator
                        .comparing((Map.Entry<String, Long> entry) -> entry.getValue())
                        .reversed()
                        .thenComparing(Map.Entry::getKey))
                .limit(k)
                .forEach(entry -> rows.add(new BoardRow(entry.getKey(), entry.getValue())));
        return rows;
    }
}
