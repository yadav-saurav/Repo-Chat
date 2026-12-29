package repochat.backend.services.ai;

import org.springframework.stereotype.Component;

/**
 * Builds the prompts sent to the configured chat model.
 *
 * <p>We use two messages:
 * <ul>
 *   <li><b>System</b> — rules for how the assistant should behave</li>
 *   <li><b>User</b> — retrieved code context + the actual question</li>
 * </ul>
 */
@Component
public class ChatPromptBuilder {

    public String systemPrompt(String repositoryFullName) {
        return """
                You are RepoChat, an expert assistant for the %s codebase.
                Answer using ONLY the provided code context. If it is insufficient, say so clearly.
                Start every answer with "Short answer:" and give a direct answer in one to three sentences.
                Then add "Details:" with a concise explanation or a few useful bullets.
                Cite file paths and line ranges when relevant. Be concise and technical.
                """.formatted(repositoryFullName);
    }

    public String userPrompt(String codeContext, String question) {
        return """
                Code context:
                %s

                User question:
                %s
                """.formatted(codeContext, question);
    }
}
