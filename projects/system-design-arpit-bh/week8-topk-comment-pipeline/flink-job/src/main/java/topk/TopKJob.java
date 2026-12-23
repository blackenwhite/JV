package topk;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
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

        StreamExecutionEnvironment env = streamingEnvironment();

        DataStream<CommentEvent> comments = env.fromData(events, Types.POJO(CommentEvent.class))
                .setParallelism(1)
                .assignTimestampsAndWatermarks(
                        WatermarkStrategy.<CommentEvent>forGenerator(
                                        context -> new PerEventOutOfOrderness(Duration.ofSeconds(5)))
                                .withTimestampAssigner((event, ts) -> event.createdAtMillis()))
                // Steps before the 10-second bucket run as one copy, so comments
                // cannot overtake each other and change which ones are late.
                .setParallelism(1);

        SingleOutputStreamOperator<BucketCount> buckets = buckets(comments);

        DataStream<JobResult> pieces = boards(buckets)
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

    public static void main(String[] args) throws Exception {
        runKafka(JobConfig.parse(args));
    }

    // Prints the boards and late comments. The Redis sink replaces the print in Step 10.
    static void runKafka(JobConfig config) throws Exception {
        StreamExecutionEnvironment env = streamingEnvironment();

        DataStream<CommentEvent> comments = env.fromSource(
                KafkaSources.source(config), KafkaSources.watermarks(config), "comments");

        SingleOutputStreamOperator<BucketCount> buckets = buckets(comments);

        boards(buckets)
                .map(named -> named.window + " " + named.board.windowEnd + " "
                        + named.board.rows.stream()
                                .map(row -> row.postId + "=" + row.count)
                                .collect(Collectors.joining(",")))
                .print();
        buckets.getSideOutput(LATE)
                .map(event -> "late " + event.commentId)
                .print();

        env.execute("topk-" + config.mode);
    }

    private static StreamExecutionEnvironment streamingEnvironment() {
        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(3);
        env.setRuntimeMode(RuntimeExecutionMode.STREAMING);
        return env;
    }

    private static SingleOutputStreamOperator<BucketCount> buckets(DataStream<CommentEvent> comments) {
        DataStream<CommentEvent> unique = comments
                .keyBy(event -> event.commentId)
                .process(new DedupByCommentId())
                .setParallelism(1);

        return unique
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
    }

    private static DataStream<NamedBoard> boards(DataStream<BucketCount> buckets) {
        return buckets
                .keyBy(bucket -> "all")
                .process(new RunningBoards())
                .keyBy(post -> post.window + ":" + Math.floorMod(post.postId.hashCode(), 3))
                .process(new RankLocalBoards())
                .keyBy(local -> local.window)
                .process(new MergeLocalBoards());
    }
}
