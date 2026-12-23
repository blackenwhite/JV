package topk;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentEvent {
    @JsonProperty("event_id")
    public String eventId;
    @JsonProperty("comment_id")
    public String commentId;
    @JsonProperty("post_id")
    public String postId;
    @JsonProperty("user_id")
    public String userId;
    @JsonProperty("created_at")
    public String createdAt;
    @JsonProperty("text_len")
    public int textLen;

    public CommentEvent() {}

    public long createdAtMillis() {
        return Instant.parse(createdAt).toEpochMilli();
    }
}