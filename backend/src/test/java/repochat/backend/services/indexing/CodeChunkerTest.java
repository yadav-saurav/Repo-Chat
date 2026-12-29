package repochat.backend.services.indexing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class CodeChunkerTest {

    @Test
    void addsSourceLineRangeToCodeChunks() {
        String content = "class Example {\n    void greet() {}\n}\n";
        CodeChunker codeChunker = new CodeChunker(800, new CodeFileFilter());

        var chunks = codeChunker.chunkFile("repo-1", "Example.java", content, "commit-1");

        assertEquals(1, chunks.size());
        assertEquals(1, chunks.get(0).getMetadata().get("startLine"));
        assertEquals(3, chunks.get(0).getMetadata().get("endLine"));
        assertEquals("commit-1", chunks.get(0).getMetadata().get("commitSha"));
    }

    @Test
    void mapsLineRangesAcrossMultipleChunks() {
        String content = IntStream.rangeClosed(1, 80)
                .mapToObj(line -> String.format("line-%03d = value;%n", line))
                .collect(Collectors.joining());
        CodeChunker codeChunker = new CodeChunker(800, new CodeFileFilter());

        var chunks = codeChunker.chunkFile("repo-1", "Example.java", content, "commit-1");

        assertTrue(chunks.size() > 1);
        assertEquals(1, chunks.get(0).getMetadata().get("startLine"));
        assertEquals(80, chunks.get(chunks.size() - 1).getMetadata().get("endLine"));
        assertTrue(chunks.stream().allMatch(chunk ->
                chunk.getMetadata().get("startLine") != null
                        && chunk.getMetadata().get("endLine") != null));
    }
}
