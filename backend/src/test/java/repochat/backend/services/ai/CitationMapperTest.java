package repochat.backend.services.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import tools.jackson.databind.json.JsonMapper;

class CitationMapperTest {

    @Test
    void includesTheIndexedCommitInCitationMetadata() {
        CitationMapper mapper = new CitationMapper(JsonMapper.builder().build());
        Document document = new Document(
                "class Example {}",
                Map.of(
                        "filePath", "src/Example.java",
                        "startLine", 1,
                        "endLine", 1,
                        "language", "java",
                        "commitSha", "commit-1"));

        var citation = mapper.fromDocument(document);

        assertEquals("commit-1", citation.commitSha());
    }

    @Test
    void acceptsPreviouslySavedCitationsWithoutCommitMetadata() {
        CitationMapper mapper = new CitationMapper(JsonMapper.builder().build());

        var citations = mapper.fromJson(
                "[{\"filePath\":\"src/Legacy.java\",\"startLine\":1,\"endLine\":2,"
                        + "\"language\":\"java\",\"code\":\"class Legacy {}\","
                        + "\"flaggedIrrelevant\":false}]");

        assertEquals(1, citations.size());
        assertNull(citations.get(0).commitSha());
    }
}
