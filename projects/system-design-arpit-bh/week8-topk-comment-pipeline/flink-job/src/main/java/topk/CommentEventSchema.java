package topk;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.apache.flink.api.common.serialization.DeserializationSchema;
import org.apache.flink.api.common.typeinfo.TypeInformation;
import org.apache.flink.api.common.typeinfo.Types;

public class CommentEventSchema implements DeserializationSchema<CommentEvent> {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public CommentEvent deserialize(byte[] message) throws IOException {
        return MAPPER.readValue(message, CommentEvent.class);
    }

    @Override
    public boolean isEndOfStream(CommentEvent nextElement) {
        return false;
    }

    @Override
    public TypeInformation<CommentEvent> getProducedType() {
        return Types.POJO(CommentEvent.class);
    }
}
