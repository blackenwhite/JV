package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.StringReader;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LsmCommandRunnerTest {

    @TempDir
    Path directory;

    @Test
    void runsPutGetRangeDeleteAndFlush() throws Exception {
        String script = """
                # comment
                p 1 10
                p 2 20
                s
                d 1
                g 1
                g 2
                r 1 3
                """;
        StringBuilder output = new StringBuilder();
        try (LsmStore store = LsmStore.open(directory)) {
            LsmCommandRunner.run(store, new StringReader(script), output);
        }
        assertEquals("2 0\n\n20\n2:20\n", output.toString());
    }
}
