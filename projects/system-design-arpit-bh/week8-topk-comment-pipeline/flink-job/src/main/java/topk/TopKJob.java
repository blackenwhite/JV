package topk;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.apache.flink.api.common.RuntimeExecutionMode;
import org.apache.flink.api.common.eventtime.WatermarkStrategy;
import org.apache.flink.api.common.typeinfo.Types;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.datastream.SingleOutputStreamOperator;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.streaming.api.functions.windowing.ProcessWindowFunction;
import org.apache.flink.streaming.api.windowing.assigners.TumblingEventTimeWindows;
import org.apache.flink.streaming.api.windowing.windows.TimeWindow;
import org.apache.flink.util.Collector;
import org.apache.flink.util.OutputTag;

public class TopKJob {
    private static final OutputTag<CommentEvent> LATE =
            new OutputTag<CommentEvent>("late-comments") {};

    public static JobResult run(List<CommentEvent> events) throws Exception {
        if (events.isEmpty()) {
            return JobResult.empty(List.of());
        }

        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(3);
        env.setRuntimeMode(RuntimeExecutionMode.STREAMING);

        DataStream<CommentEvent> comments = env.fromData(events, Types.POJO(CommentEvent.class))
                .setParallelism(1)
                .assignTimestampsAndWatermarks(
                        WatermarkStrategy.<CommentEvent>forGenerator(
                                        context -> new PerEventOutOfOrderness(Duration.ofSeconds(5)))
                                .withTimestampAssigner((event, ts) -> event.createdAtMillis()))
                // Steps before the 10-second bucket run as one copy, so comments
                // cannot overtake each other and change which ones are late.
                .setParallelism(1);

        DataStream<CommentEvent> unique = comments
                .keyBy(event -> event.commentId)
                .process(new DedupByCommentId())
                .setParallelism(1);

        SingleOutputStreamOperator<BucketCount> buckets = unique
                .keyBy(event -> event.postId)
                .window(TumblingEventTimeWindows.of(Duration.ofSeconds(10)))
                .allowedLateness(Duration.ofSeconds(5))
                .sideOutputLateData(LATE)
                .process(new ProcessWindowFunction<CommentEvent, BucketCount, String, TimeWindow>() {
                    @Override
                    public void process(
                            String postId,
                            Context context,
                            Iterable<CommentEvent> windowEvents,
                            Collector<BucketCount> out) {
                        long count = 0;
                        for (CommentEvent event : windowEvents) {
                            count++;
                        }
                        out.collect(new BucketCount(postId, context.window().getEnd(), count));
                    }
                })
                .setParallelism(1);

        DataStream<NamedBoard> boards = buckets
                .keyBy(bucket -> "all")
                .process(new RunningBoards())
                .keyBy(post -> post.window + ":" + Math.floorMod(post.postId.hashCode(), 3))
                .process(new RankLocalBoards())
                .keyBy(local -> local.window)
                .process(new MergeLocalBoards());

        DataStream<JobResult> pieces = boards
                .map(named -> {
                    JobResult piece = new JobResult();
                    piece.lateCommentIds = null;
                    if ("1h".equals(named.window)) {
                        piece.hour = named.board;
                    } else {
                        piece.fiveMinute = named.board;
                    }
                    return piece;
                })
                .union(buckets.getSideOutput(LATE).map(event -> {
                    JobResult late = new JobResult();
                    late.fiveMinute = null;
                    late.hour = null;
                    late.lateCommentIds = List.of(event.commentId);
                    return late;
                }));

        List<JobResult> collected = new ArrayList<>();
        try (var results = pieces.keyBy(piece -> 0).process(new AssembleResult()).executeAndCollect()) {
            results.forEachRemaining(collected::add);
        }
        return collected.get(collected.size() - 1);
    }

    public static void main(String[] args) {
        throw new UnsupportedOperationException("main");
    }
}
