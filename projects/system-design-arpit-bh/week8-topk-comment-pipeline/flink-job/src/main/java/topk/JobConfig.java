package topk;

import java.util.HashMap;
import java.util.Map;

public class JobConfig {
    public final String mode;
    public final String bootstrap;
    public final String topic;
    public final boolean bounded;
    public final long idlenessSeconds;
    public final Map<Integer, Long> endOffsets;

    private JobConfig(String mode, String bootstrap, String topic, Map<Integer, Long> endOffsets) {
        this.mode = mode;
        this.bootstrap = bootstrap;
        this.topic = topic;
        this.bounded = "check".equals(mode);
        this.idlenessSeconds = bounded ? 0 : 30;
        this.endOffsets = endOffsets;
    }

    public static JobConfig parse(String[] args) {
        Map<String, String> flags = new HashMap<>();
        for (int i = 0; i < args.length; i += 2) {
            if (i + 1 >= args.length) {
                throw new IllegalArgumentException("missing value for " + args[i]);
            }
            flags.put(args[i], args[i + 1]);
        }

        String mode = flags.getOrDefault("--mode", "live");
        if (!mode.equals("live") && !mode.equals("check")) {
            throw new IllegalArgumentException("--mode must be live or check");
        }

        Map<Integer, Long> endOffsets = Map.of();
        if (mode.equals("check")) {
            String raw = flags.get("--end-offsets");
            if (raw == null) {
                throw new IllegalArgumentException("check mode needs --end-offsets");
            }
            endOffsets = parseOffsets(raw);
        }

        return new JobConfig(
                mode,
                flags.getOrDefault("--bootstrap", "kafka:9092"),
                flags.getOrDefault("--topic", "events"),
                endOffsets);
    }

    // Reads "0:4,1:3,2:2" as partition:endOffset pairs.
    private static Map<Integer, Long> parseOffsets(String raw) {
        Map<Integer, Long> offsets = new HashMap<>();
        for (String pair : raw.split(",")) {
            String[] parts = pair.split(":");
            if (parts.length != 2) {
                throw new IllegalArgumentException("bad offset pair: " + pair);
            }
            offsets.put(Integer.parseInt(parts[0]), Long.parseLong(parts[1]));
        }
        return offsets;
    }
}
