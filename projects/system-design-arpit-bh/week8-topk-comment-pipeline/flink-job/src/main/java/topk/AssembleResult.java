package topk;

import java.util.ArrayList;
import java.util.List;
import org.apache.flink.api.common.functions.OpenContext;
import org.apache.flink.api.common.state.ListState;
import org.apache.flink.api.common.state.ListStateDescriptor;
import org.apache.flink.api.common.state.ValueState;
import org.apache.flink.api.common.state.ValueStateDescriptor;
import org.apache.flink.streaming.api.functions.KeyedProcessFunction;
import org.apache.flink.util.Collector;

public class AssembleResult extends KeyedProcessFunction<Integer, JobResult, JobResult> {
    private transient ValueState<Board> fiveMinute;
    private transient ValueState<Board> hour;
    private transient ListState<String> lateCommentIds;
    private transient ValueState<Boolean> timerSet;

    @Override
    public void open(OpenContext openContext) {
        fiveMinute = getRuntimeContext().getState(new ValueStateDescriptor<>("five", Board.class));
        hour = getRuntimeContext().getState(new ValueStateDescriptor<>("hour", Board.class));
        lateCommentIds = getRuntimeContext().getListState(new ListStateDescriptor<>("late", String.class));
        timerSet = getRuntimeContext().getState(new ValueStateDescriptor<>("timer", Boolean.class));
    }

    @Override
    public void processElement(JobResult piece, Context ctx, Collector<JobResult> out) throws Exception {
        if (piece.fiveMinute != null) {
            fiveMinute.update(piece.fiveMinute);
        }
        if (piece.hour != null) {
            hour.update(piece.hour);
        }
        if (piece.lateCommentIds != null) {
            for (String commentId : piece.lateCommentIds) {
                lateCommentIds.add(commentId);
            }
        }
        if (timerSet.value() == null) {
            ctx.timerService().registerEventTimeTimer(Long.MAX_VALUE);
            timerSet.update(true);
        }
    }

    @Override
    public void onTimer(long timestamp, OnTimerContext ctx, Collector<JobResult> out) throws Exception {
        Board empty = new Board(null, new ArrayList<>());
        Board five = fiveMinute.value() == null ? empty : fiveMinute.value();
        Board hourBoard = hour.value() == null ? empty : hour.value();
        List<String> late = new ArrayList<>();
        for (String commentId : lateCommentIds.get()) {
            late.add(commentId);
        }
        out.collect(new JobResult(five, hourBoard, late));
    }
}
