package topk;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Objects;

public class BoardRow {
    @JsonProperty("post_id")
    public String postId;
    public long count;

    public BoardRow() {}

    public BoardRow(String postId, long count) {
        this.postId = postId;
        this.count = count;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BoardRow row)) {
            return false;
        }
        return count == row.count && Objects.equals(postId, row.postId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(postId, count);
    }
}