package topk;

import java.util.HashMap;
import java.util.Map;
import org.apache.flink.api.common.functions.OpenContext;
import org.apache.flink.api.common.state.MapState;
import org.apache.flink.api.common.state.MapStateDescriptor;
import org.apache.flink.streaming.api.functions.KeyedProcessFunction;
import org.apache.flink.util.Collector;

public class MergeLocalBoards extends KeyedProcessFunction<String, LocalBoard, NamedBoard> {
    private transient MapState<Integer, LocalBoard> locals;

    @Override
    public void open(OpenContext openContext) {
        locals = getRuntimeContext().getMapState(
                new MapStateDescriptor<>("locals", Integer.class, LocalBoard.class));
    }

    @Override
    public void processElement(LocalBoard local, Context ctx, Collector<NamedBoard> out) throws Exception {
        locals.put(local.slot, local);
        Map<String, Long> counts = new HashMap<>();
        String windowEnd = local.windowEnd;
        for (LocalBoard board : locals.values()) {
            if (board.windowEnd.compareTo(windowEnd) > 0) {
                windowEnd = board.windowEnd;
            }
        }
        for (LocalBoard board : locals.values()) {
            if (!board.windowEnd.equals(windowEnd)) {
                continue;
            }
            for (BoardRow row : board.rows) {
                counts.put(row.postId, row.count);
            }
        }
        out.collect(new NamedBoard(local.window, new Board(windowEnd, Ranks.topK(counts, 10))));
    }
}
