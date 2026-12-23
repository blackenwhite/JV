package topk;

import java.time.Duration;
import org.apache.flink.api.common.functions.OpenContext;
import org.apache.flink.api.common.state.StateTtlConfig;
import org.apache.flink.api.common.state.ValueState;
import org.apache.flink.api.common.state.ValueStateDescriptor;
import org.apache.flink.streaming.api.functions.KeyedProcessFunction;
import org.apache.flink.util.Collector;

public class DedupByCommentId extends KeyedProcessFunction<String, CommentEvent, CommentEvent> {
    private transient ValueState<Boolean> seen;

    @Override
    public void open(OpenContext openContext) {
        ValueStateDescriptor<Boolean> descriptor =
                new ValueStateDescriptor<>("seen-comment-id", Boolean.class);
        descriptor.enableTimeToLive(
                StateTtlConfig.newBuilder(Duration.ofSeconds(3600 + 5))
                        .setUpdateType(StateTtlConfig.UpdateType.OnCreateAndWrite)
                        .build());
        seen = getRuntimeContext().getState(descriptor);
    }

    @Override
    public void processElement(CommentEvent event, Context ctx, Collector<CommentEvent> out)
            throws Exception {
        if (seen.value() == null) {
            seen.update(true);
            out.collect(event);
        }
    }
}
