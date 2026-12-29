import { afterEach, describe, expect, it, vi } from "vitest";

import { getCitationUrl, streamChatMessage, type Citation } from "../lib/api";

const clientMessageId = "00000000-0000-4000-8000-000000000001";
const csrfToken = "test-csrf-token";

function installFetch(streamResponse: Response) {
  const fetchMock = vi.fn()
    .mockResolvedValueOnce(new Response(JSON.stringify({ token: csrfToken }), {
      headers: { "Content-Type": "application/json" },
    }))
    .mockResolvedValueOnce(streamResponse);
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

describe("chat message stream", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  describe("citation links", () => {
    const repository = {
      htmlUrl: "https://github.com/acme/widget",
    };

    it("pins a citation link to its indexed commit and line range", () => {
      const citation: Citation = {
        filePath: "src/components/Code View.tsx",
        startLine: 12,
        endLine: 18,
        language: "tsx",
        commitSha: "0123456789abcdef0123456789abcdef01234567",
      };

      expect(getCitationUrl(repository, citation)).toBe(
        "https://github.com/acme/widget/blob/0123456789abcdef0123456789abcdef01234567/src/components/Code%20View.tsx#L12-L18",
      );
    });

    it("does not link a legacy citation to a moving branch", () => {
      const citation: Citation = {
        filePath: "src/legacy.ts",
        startLine: 1,
        endLine: 2,
        language: "typescript",
      };

      expect(getCitationUrl(repository, citation)).toBeUndefined();
    });
  });

  it("parses split server-sent events and plain-text token payloads", async () => {
    const userMessage = {
      id: "user-1",
      role: "USER" as const,
      content: "What does this project do?",
      citations: [],
      createdAt: "2026-01-01T00:00:00Z",
    };
    const assistantMessage = {
      id: "assistant-1",
      role: "ASSISTANT" as const,
      content: "It is a demo.",
      citations: [],
      createdAt: "2026-01-01T00:00:01Z",
    };
    const responseText = [
      `event: user_message\r\ndata: ${JSON.stringify(userMessage)}\r\n\r\n`,
      "event: token\r\ndata: Summary \r\n\r\n",
      "event: saving\r\ndata: [SAVE]\r\n\r\n",
      `event: assistant_message\r\ndata: ${JSON.stringify(assistantMessage)}\r\n\r\n`,
      "event: done\r\ndata: [DONE]\r\n\r\n",
    ].join("");
    const encoder = new TextEncoder();
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(encoder.encode(responseText.slice(0, 29)));
        controller.enqueue(encoder.encode(responseText.slice(29, 103)));
        controller.enqueue(encoder.encode(responseText.slice(103)));
        controller.close();
      },
    });
    const fetchMock = installFetch(
      new Response(stream, {
        headers: { "Content-Type": "text/event-stream" },
      }),
    );
    const received: unknown[] = [];

    await streamChatMessage(
      "session-1",
      "What does this project do?",
      clientMessageId,
      (event) => received.push(event),
    );

    expect(received).toEqual([
      { type: "user_message", message: userMessage },
      { type: "token", token: "Summary " },
      { type: "saving" },
      { type: "assistant_message", message: assistantMessage },
      { type: "done" },
    ]);
    expect(fetchMock).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({
        body: JSON.stringify({
          content: "What does this project do?",
          clientMessageId,
          broaderSearch: false,
        }),
      }),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      expect.any(String),
      expect.objectContaining({
        headers: expect.objectContaining({ "X-CSRF-TOKEN": csrfToken }),
      }),
    );
  });

  it("passes an abort signal to the streaming request", async () => {
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(
          new TextEncoder().encode(
            "event: assistant_message\ndata: {\"id\":\"assistant-1\",\"role\":\"ASSISTANT\",\"content\":\"Done\",\"citations\":[],\"createdAt\":\"2026-01-01T00:00:01Z\"}\n\n",
          ),
        );
        controller.close();
      },
    });

    const fetchMock = installFetch(new Response(stream));
    const controller = new AbortController();

    await streamChatMessage(
      "session-1",
      "Question?",
      clientMessageId,
      () => undefined,
      controller.signal,
    );

    expect(fetchMock).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({ signal: controller.signal }),
    );
  });

  it("requests a broader retrieval when explicitly selected", async () => {
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(
          new TextEncoder().encode(
            "event: assistant_message\ndata: {\"id\":\"assistant-1\",\"role\":\"ASSISTANT\",\"content\":\"Found code.\",\"citations\":[],\"createdAt\":\"2026-01-01T00:00:01Z\"}\n\n",
          ),
        );
        controller.close();
      },
    });
    const fetchMock = installFetch(new Response(stream));

    await streamChatMessage(
      "session-1",
      "Question?",
      clientMessageId,
      () => undefined,
      undefined,
      true,
    );

    expect(fetchMock).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({
        body: JSON.stringify({
          content: "Question?",
          clientMessageId,
          broaderSearch: true,
        }),
      }),
    );
  });

  it("surfaces an incomplete stream instead of treating it as success", async () => {
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(
          new TextEncoder().encode("event: token\ndata: partial\n\n"),
        );
        controller.close();
      },
    });
    installFetch(new Response(stream));

    await expect(
      streamChatMessage("session-1", "Question?", clientMessageId, () => undefined),
    ).rejects.toThrow("The chat stream ended before the reply was complete.");
  });

  it("includes the HTTP status when the server returns a non-JSON error", async () => {
    installFetch(new Response("<html>Gateway error</html>", {
      status: 502,
      headers: { "Content-Type": "text/html" },
    }));

    await expect(
      streamChatMessage("session-1", "Question?", clientMessageId, () => undefined),
    ).rejects.toThrow("Request failed (HTTP 502).");
  });

  it("accepts a complete assistant message if the trailing done event is lost", async () => {
    const assistantMessage = {
      id: "assistant-1",
      role: "ASSISTANT" as const,
      content: "The complete reply.",
      citations: [],
      createdAt: "2026-01-01T00:00:01Z",
    };
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(
          new TextEncoder().encode(
            `event: assistant_message\ndata: ${JSON.stringify(assistantMessage)}\n\n`,
          ),
        );
        controller.close();
      },
    });
    installFetch(new Response(stream));
    const received: unknown[] = [];

    await streamChatMessage("session-1", "Question?", clientMessageId, (event) =>
      received.push(event),
    );

    expect(received).toEqual([
      { type: "assistant_message", message: assistantMessage },
    ]);
  });

  it("shows a server stream error instead of a generic incomplete message", async () => {
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(
          new TextEncoder().encode(
            `event: error\ndata: ${JSON.stringify({ message: "Provider unavailable." })}\n\n`,
          ),
        );
        controller.close();
      },
    });
    installFetch(new Response(stream));

    await expect(
      streamChatMessage("session-1", "Question?", clientMessageId, () => undefined),
    ).rejects.toThrow("Provider unavailable.");
  });
});
