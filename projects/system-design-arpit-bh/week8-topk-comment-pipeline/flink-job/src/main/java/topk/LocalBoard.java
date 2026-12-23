package topk;

import java.util.ArrayList;
import java.util.List;

public class LocalBoard {
    public String window;
    public String windowEnd;
    public int slot;
    public List<BoardRow> rows = new ArrayList<>();

    public LocalBoard() {}

    public LocalBoard(String window, String windowEnd, int slot, List<BoardRow> rows) {
        this.window = window;
        this.windowEnd = windowEnd;
        this.slot = slot;
        this.rows = rows;
    }
}
