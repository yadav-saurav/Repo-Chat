package repochat.backend.services.indexing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import repochat.backend.services.ai.RagSettings;

@Component
public class CodeChunker {
    private final TokenTextSplitter splitter;
    private final CodeFileFilter fileFilter;
    
    public CodeChunker(
            @Value("${app.indexing.chunk-size:800}") int chunkSize,
            CodeFileFilter fileFilter) {
        // Spring AI splits by tokens; ~4 characters per token is a reasonable default for code.
        int chunkTokens = Math.max(50, chunkSize / 4);

        this.splitter = TokenTextSplitter.builder()
                .withChunkSize(chunkTokens)
                .build();
        this.fileFilter = fileFilter;
    }

    public List<Document> chunkFile(String repoId, String filePath, String content, String commitSha) {
        if (content == null || content.isBlank()) {
            return List.of();
        }

        String language = fileFilter.detectLanguage(filePath);
        String header = "// File: " + filePath + "\n";

        Document source = new Document(header + content, baseMetadata(repoId, filePath, language, commitSha));
        List<Document> split = splitter.apply(List.of(source));
        List<Document> chunks = new ArrayList<>(split.size());
        int searchFrom = 0;

        for (int i = 0; i < split.size(); i++) {
            Document chunk = split.get(i);
            String chunkText = chunk.getText();
            String chunkCode = chunkText.startsWith(header)
                    ? chunkText.substring(header.length())
                    : chunkText;
            int sourceOffset = content.indexOf(chunkCode, searchFrom);
            if (sourceOffset < 0) {
                sourceOffset = content.indexOf(chunkCode);
            }
            chunks.add(withChunkMetadata(
                    chunk, repoId, filePath, language, commitSha, i, sourceOffset, chunkCode, content));
            if (sourceOffset >= 0) {
                searchFrom = sourceOffset;
            }
        }
        return List.copyOf(chunks);
    }

    private static Map<String, Object> baseMetadata(
            String repoId,
            String filePath,
            String language,
            String commitSha) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put(RagSettings.METADATA_REPO_ID, repoId);
        metadata.put("filePath", filePath);
        metadata.put("language", language);
        metadata.put("commitSha", commitSha);
           return metadata;
    }

    private static Document withChunkMetadata(
               Document chunk,
               String repoId,
               String filePath,
               String language,
               String commitSha,
               int chunkIndex,
               int sourceOffset,
               String chunkCode,
               String sourceContent) {
        Map<String, Object> metadata = new HashMap<>(chunk.getMetadata());
        metadata.put(RagSettings.METADATA_REPO_ID, repoId);
        metadata.put("filePath", filePath);
        metadata.put("language", language);
        metadata.put("commitSha", commitSha);
        metadata.put("chunkIndex", chunkIndex);
           if (sourceOffset >= 0 && !chunkCode.isEmpty()) {
               int lastCharacter = Math.min(
                   sourceOffset + chunkCode.length() - 1,
                   sourceContent.length() - 1);
               metadata.put("startLine", lineAt(sourceContent, sourceOffset));
               metadata.put("endLine", lineAt(sourceContent, lastCharacter));
           }
           return new Document(chunk.getText(), metadata);
    }

    private static int lineAt(String content, int offset) {
           int line = 1;
           for (int i = 0; i < offset; i++) {
               if (content.charAt(i) == '\n') {
               line++;
               }
           }
           return line;
    }
}
