package topk;

import java.util.HashMap;
import java.util.Map;
import org.apache.flink.api.common.functions.OpenContext;
import org.apache.flink.api.common.state.MapState;
import org.apache.flink.api.common.state.MapStateDescriptor;
import org.apache.flink.api.common.state.ValueState;
import org.apache.flink.api.common.state.ValueStateDescriptor;
import org.apache.flink.streaming.api.functions.KeyedProcessFunction;
import org.apache.flink.util.Collector;

public class RankLocalBoards extends KeyedProcessFunction<String, PostCount, LocalBoard> {
    private transient MapState<String, Long> counts;
    private transient ValueState<String> windowEnd;

    @Override
    public void open(OpenContext openContext) {
        counts = getRuntimeContext().getMapState(new MapStateDescriptor<>("counts", String.class, Long.class));
        windowEnd = getRuntimeContext().getState(new ValueStateDescriptor<>("window-end", String.class));
    }

    @Override
    public void processElement(PostCount post, Context ctx, Collector<LocalBoard> out) throws Exception {
        String currentEnd = windowEnd.value();
        if (currentEnd != null && post.windowEnd.compareTo(currentEnd) > 0) {
            counts.clear();
        }
        if (currentEnd == null || post.windowEnd.compareTo(currentEnd) >= 0) {
            windowEnd.update(post.windowEnd);
            if (post.count > 0) {
                counts.put(post.postId, post.count);
            } else {
                counts.remove(post.postId);
            }
            Map<String, Long> snapshot = new HashMap<>();
            for (Map.Entry<String, Long> entry : counts.entries()) {
                snapshot.put(entry.getKey(), entry.getValue());
            }
            int slot = Integer.parseInt(ctx.getCurrentKey().substring(ctx.getCurrentKey().indexOf(':') + 1));
            out.collect(new LocalBoard(post.window, post.windowEnd, slot, Ranks.topK(snapshot, 10)));
        }
    }
}
