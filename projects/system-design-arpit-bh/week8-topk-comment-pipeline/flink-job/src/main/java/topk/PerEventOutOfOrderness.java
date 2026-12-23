package topk;

import java.time.Duration;
import org.apache.flink.api.common.eventtime.BoundedOutOfOrdernessWatermarks;
import org.apache.flink.api.common.eventtime.WatermarkGenerator;
import org.apache.flink.api.common.eventtime.WatermarkOutput;

// The default generator emits only on a timer. This finite list finishes before that timer.
final class PerEventOutOfOrderness implements WatermarkGenerator<CommentEvent> {
    private final BoundedOutOfOrdernessWatermarks<CommentEvent> inner;

    PerEventOutOfOrderness(Duration maxOutOfOrderness) {
        inner = new BoundedOutOfOrdernessWatermarks<>(maxOutOfOrderness);
    }

    @Override
    public void onEvent(CommentEvent event, long eventTimestamp, WatermarkOutput output) {
        inner.onEvent(event, eventTimestamp, output);
        inner.onPeriodicEmit(output);
    }

    @Override
    public void onPeriodicEmit(WatermarkOutput output) {
        inner.onPeriodicEmit(output);
    }
}
