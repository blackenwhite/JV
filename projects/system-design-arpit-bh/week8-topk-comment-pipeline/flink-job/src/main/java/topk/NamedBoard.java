package topk;

public class NamedBoard {
    public String window;
    public Board board;

    public NamedBoard() {}

    public NamedBoard(String window, Board board) {
        this.window = window;
        this.board = board;
    }
}
