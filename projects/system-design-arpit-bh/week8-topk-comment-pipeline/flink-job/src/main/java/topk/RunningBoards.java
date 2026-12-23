package topk;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Set;
import org.apache.flink.api.common.functions.OpenContext;
import org.apache.flink.api.common.state.MapState;
import org.apache.flink.api.common.state.MapStateDescriptor;
import org.apache.flink.api.common.state.ValueState;
import org.apache.flink.api.common.state.ValueStateDescriptor;
import org.apache.flink.streaming.api.functions.KeyedProcessFunction;
import org.apache.flink.util.Collector;

public class RunningBoards extends KeyedProcessFunction<String, BucketCount, PostCount> {
    private static final long BUCKET_MS = 10_000L;
    private static final DateTimeFormatter ISO =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private transient MapState<String, Long> buckets;
    private transient ValueState<Long> maxBucketEnd;

    @Override
    public void open(OpenContext openContext) {
        buckets = getRuntimeContext().getMapState(new MapStateDescriptor<>("buckets", String.class, Long.class));
        maxBucketEnd = getRuntimeContext().getState(new ValueStateDescriptor<>("max-bucket-end", Long.class));
    }

    @Override
    public void processElement(BucketCount bucket, Context ctx, Collector<PostCount> out) throws Exception {
        buckets.put(key(bucket.postId, bucket.bucketEnd), bucket.count);
        Long currentMax = maxBucketEnd.value();
        long windowEnd = currentMax == null ? bucket.bucketEnd : Math.max(currentMax, bucket.bucketEnd);
        maxBucketEnd.update(windowEnd);
        dropOldBuckets(windowEnd);
        String windowEndIso = ISO.format(Instant.ofEpochMilli(windowEnd));
        for (String postId : postIds()) {
            out.collect(new PostCount("5m", windowEndIso, postId, sum(postId, windowEnd, 30)));
            out.collect(new PostCount("1h", windowEndIso, postId, sum(postId, windowEnd, 360)));
        }
    }

    private void dropOldBuckets(long windowEnd) throws Exception {
        long oldestHourEnd = windowEnd - 359 * BUCKET_MS;
        Set<String> stale = new HashSet<>();
        for (String mapKey : buckets.keys()) {
            long bucketEnd = Long.parseLong(mapKey.substring(mapKey.indexOf('|') + 1));
            if (bucketEnd < oldestHourEnd) {
                stale.add(mapKey);
            }
        }
        for (String mapKey : stale) {
            buckets.remove(mapKey);
        }
    }

    private Set<String> postIds() throws Exception {
        Set<String> ids = new HashSet<>();
        for (String mapKey : buckets.keys()) {
            ids.add(mapKey.substring(0, mapKey.indexOf('|')));
        }
        return ids;
    }

    private long sum(String postId, long windowEnd, int bucketCount) throws Exception {
        long total = 0;
        for (int i = 0; i < bucketCount; i++) {
            Long count = buckets.get(key(postId, windowEnd - i * BUCKET_MS));
            if (count != null) {
                total += count;
            }
        }
        return total;
    }

    private static String key(String postId, long bucketEnd) {
        return postId + "|" + bucketEnd;
    }
}
