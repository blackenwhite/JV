package topk;

public class PostCount {
    public String window;
    public String windowEnd;
    public String postId;
    public long count;

    public PostCount() {}

    public PostCount(String window, String windowEnd, String postId, long count) {
        this.window = window;
        this.windowEnd = windowEnd;
        this.postId = postId;
        this.count = count;
    }
}
