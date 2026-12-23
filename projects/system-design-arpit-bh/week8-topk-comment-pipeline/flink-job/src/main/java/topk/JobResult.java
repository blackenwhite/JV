package topk;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class JobResult {
    public Board fiveMinute;
    public Board hour;
    public List<String> lateCommentIds = new ArrayList<>();

    public JobResult() {}

    public JobResult(Board fiveMinute, Board hour, List<String> lateCommentIds) {
        this.fiveMinute = fiveMinute;
        this.hour = hour;
        this.lateCommentIds = lateCommentIds;
    }

    public static JobResult empty(List<String> lateCommentIds) {
        Board empty = new Board(null, new ArrayList<>());
        return new JobResult(empty, empty, lateCommentIds);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof JobResult result)) {
            return false;
        }
        return Objects.equals(fiveMinute, result.fiveMinute)
                && Objects.equals(hour, result.hour)
                && Objects.equals(lateCommentIds, result.lateCommentIds);
    }

    @Override
    public int hashCode() {
        return Objects.hash(fiveMinute, hour, lateCommentIds);
    }
}