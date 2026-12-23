package topk;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.apache.flink.api.common.eventtime.WatermarkStrategy;
import org.apache.flink.connector.kafka.source.KafkaSource;
import org.apache.flink.connector.kafka.source.enumerator.initializer.OffsetsInitializer;
import org.apache.kafka.common.TopicPartition;

public final class KafkaSources {
    private KafkaSources() {}

    public static KafkaSource<CommentEvent> source(JobConfig config) {
        var builder = KafkaSource.<CommentEvent>builder()
                .setBootstrapServers(config.bootstrap)
                .setTopics(config.topic)
                .setGroupId("topk-" + config.mode)
                .setStartingOffsets(OffsetsInitializer.earliest())
                .setValueOnlyDeserializer(new CommentEventSchema());
        if (config.bounded) {
            builder.setBounded(OffsetsInitializer.offsets(topicOffsets(config)));
        }
        return builder.build();
    }

    public static WatermarkStrategy<CommentEvent> watermarks(JobConfig config) {
        WatermarkStrategy<CommentEvent> strategy =
                WatermarkStrategy.<CommentEvent>forBoundedOutOfOrderness(Duration.ofSeconds(5))
                        .withTimestampAssigner((event, timestamp) -> event.createdAtMillis());
        if (config.idlenessSeconds > 0) {
            strategy = strategy.withIdleness(Duration.ofSeconds(config.idlenessSeconds));
        }
        return strategy;
    }

    private static Map<TopicPartition, Long> topicOffsets(JobConfig config) {
        Map<TopicPartition, Long> offsets = new HashMap<>();
        for (Map.Entry<Integer, Long> entry : config.endOffsets.entrySet()) {
            offsets.put(new TopicPartition(config.topic, entry.getKey()), entry.getValue());
        }
        return offsets;
    }
}
