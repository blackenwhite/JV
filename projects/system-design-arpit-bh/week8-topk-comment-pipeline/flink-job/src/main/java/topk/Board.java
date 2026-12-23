package topk;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class Board {
    @JsonProperty("window_end")
    public String windowEnd;
    public List<BoardRow> rows = new ArrayList<>();

    public Board() {}

    public Board(String windowEnd, List<BoardRow> rows) {
        this.windowEnd = windowEnd;
        this.rows = rows;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Board board)) {
            return false;
        }
        return Objects.equals(windowEnd, board.windowEnd) && Objects.equals(rows, board.rows);
    }

    @Override
    public int hashCode() {
        return Objects.hash(windowEnd, rows);
    }
}