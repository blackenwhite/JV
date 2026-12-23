package topk;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JobConfigTest {
    // Live mode reads without an end and marks a quiet partition idle after 30 seconds.
    @Test
    void liveModeIsUnboundedWithIdleness() {
        JobConfig config = JobConfig.parse(new String[] {"--mode", "live"});
        assertFalse(config.bounded);
        assertEquals(30, config.idlenessSeconds);
    }

    // Check mode stops at the recorded end offsets and uses no idleness.
    @Test
    void checkModeIsBoundedByTheEndOffsets() {
        JobConfig config = JobConfig.parse(
                new String[] {"--mode", "check", "--end-offsets", "0:4,1:3,2:2"});
        assertTrue(config.bounded);
        assertEquals(0, config.idlenessSeconds);
        assertEquals(Map.of(0, 4L, 1, 3L, 2, 2L), config.endOffsets);
    }

    // Check mode without end offsets is rejected, because the job would not know where to stop.
    @Test
    void checkModeWithoutEndOffsetsIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> JobConfig.parse(new String[] {"--mode", "check"}));
    }
}
