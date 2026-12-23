package topk;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.List;

public class CommentEvents {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static List<CommentEvent> load(Path path) throws Exception {
        return MAPPER.readValue(path.toFile(), new TypeReference<List<CommentEvent>>() {});
    }
}