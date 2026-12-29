package repochat.backend.services.ai;

public final class RagSettings {
     /** How many code chunks to fetch from the vector database per question. */
    public static final int TOP_K_CHUNKS = 8;

    /** Minimum vector similarity to include a chunk as relevant context. */
    public static final double MIN_SIMILARITY_THRESHOLD = 0.55;

    /** Lower threshold used only when a user explicitly asks for a broader search. */
    public static final double BROADER_SEARCH_SIMILARITY_THRESHOLD = 0.35;

    /** Max time (ms) to keep an SSE stream open while the model is responding. */
    public static final long STREAM_TIMEOUT_MS = 600_000L;

    /** Metadata key stored on each embedded document (must match {@link repochat.backend.service.indexing.CodeChunker}). */
    public static final String METADATA_REPO_ID = "repoId";

    private RagSettings() {
    }
}