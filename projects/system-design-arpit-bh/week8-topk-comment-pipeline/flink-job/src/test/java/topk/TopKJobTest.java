package topk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TopKJobTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    // The frozen scenario produces the frozen 5-minute board, hour board, and late list.
    @Test
    void frozenScenarioMatchesTheFrozenExpectedBoards() throws Exception {
        JobResult result = TopKJob.run(loadEvents());
        JsonNode expected = loadExpected();
        assertEquals(board(expected.get("5m")), result.fiveMinute);
        assertEquals(board(expected.get("1h")), result.hour);
        assertEquals(lateIds(expected), result.lateCommentIds);
    }

    // A repeated comment_id does not raise the post count.
    @Test
    void repeatedCommentIdDoesNotRaiseTheCount() throws Exception {
        JobResult result = TopKJob.run(loadEvents());
        assertEquals(3, countOf(result.fiveMinute, "p-000002"));
    }

    // A comment that arrives in the 5 seconds after its bucket ends still counts.
    @Test
    void updateBandCommentIsInsideTheFiveMinuteCount() throws Exception {
        JobResult result = TopKJob.run(loadEvents());
        assertEquals(2, countOf(result.fiveMinute, "p-000001"));
    }

    // A comment after allowed lateness is only on the late list.
    @Test
    void tooLateCommentIsOnlyOnTheLateList() throws Exception {
        JobResult result = TopKJob.run(loadEvents());
        assertEquals(List.of("c-late"), result.lateCommentIds);
        assertEquals(2, countOf(result.fiveMinute, "p-000001"));
    }

    // The hour board keeps a comment that the 5-minute board leaves out.
    @Test
    void hourBoardKeepsTheCommentOutsideFiveMinutes() throws Exception {
        JobResult result = TopKJob.run(loadEvents());
        assertEquals(2, countOf(result.fiveMinute, "p-000001"));
        assertEquals(3, countOf(result.hour, "p-000001"));
    }

    // No events returns empty boards and an empty late list.
    @Test
    void noEventsReturnEmptyBoards() throws Exception {
        JobResult result = TopKJob.run(List.of());
        assertEquals(JobResult.empty(List.of()), result);
    }

    private static List<CommentEvent> loadEvents() throws Exception {
        return CommentEvents.load(scenario("check.json"));
    }

    private static JsonNode loadExpected() throws Exception {
        return MAPPER.readTree(scenario("expected.json").toFile());
    }

    private static Path scenario(String name) {
        Path dir = Path.of("").toAbsolutePath();
        if (dir.endsWith("flink-job")) {
            dir = dir.getParent();
        }
        return dir.resolve("scenarios").resolve(name);
    }

    private static Board board(JsonNode node) throws Exception {
        return MAPPER.treeToValue(node, Board.class);
    }

    private static List<String> lateIds(JsonNode expected) {
        List<String> ids = new ArrayList<>();
        expected.get("late_comment_ids").forEach(id -> ids.add(id.asText()));
        return ids;
    }

    private static long countOf(Board board, String postId) {
        return board.rows.stream()
                .filter(row -> row.postId.equals(postId))
                .mapToLong(row -> row.count)
                .findFirst()
                .orElse(0);
    }
}
