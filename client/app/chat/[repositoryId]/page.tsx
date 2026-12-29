"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { Suspense, useEffect, useRef, useState, type FormEvent } from "react";
import { useInfiniteQuery, useQuery, useQueryClient, type InfiniteData } from "@tanstack/react-query";
import {
  ArrowLeft,
  Check,
  ChevronDown,
  Copy,
  ExternalLink,
  Flag,
  Pencil,
  Plus,
  Send,
  Square,
  Trash2,
  ThumbsDown,
  ThumbsUp,
} from "lucide-react";

import { AppShell } from "@/components/layout/app-shell";
import { RequireAuth } from "@/components/providers/require-auth";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import {
  CodeBlock,
  CodeBlockHeader,
  CodeBlockTitle,
  CodeBlockContent,
  CodeBlockLine,
} from "@/components/ui/code-block";
import {
  api,
  getCitationUrl,
  streamChatMessage,
  type ChatMessage,
  type ChatMessagePage,
  type Repository,
  type ChatSession,
  type Citation,
  type ChatAnswerFeedbackRating,
  type ChatAnswerFeedbackReason,
} from "@/lib/api";
import { useHighlightedCode } from "@/hooks/use-highlighted-code";
import { queryKeys } from "@/lib/query-keys";

function appendMessage(
  current: ChatMessage[] | undefined,
  message: ChatMessage,
) {
  if (current?.some((existing) => existing.id === message.id)) {
    return current;
  }
  return [...(current ?? []), message];
}

function appendToNewestPage(
  current: InfiniteData<ChatMessagePage, number> | undefined,
  message: ChatMessage,
) {
  if (!current || current.pages.length === 0) return current;
  return {
    ...current,
    pages: current.pages.map((page, index) => index === 0
      ? { ...page, messages: appendMessage(page.messages, message) }
      : page),
  };
}

function splitAnswer(content: string) {
  const match = content.match(/^\s*Short answer:\s*([\s\S]*?)(?:\n\s*Details:\s*\n?([\s\S]*))?\s*$/i);
  if (!match) return null;
  return { summary: match[1].trim(), details: match[2]?.trim() ?? "" };
}

function suggestedFollowups(message: ChatMessage) {
  const sourceFile = message.citations[0]?.filePath;
  const questions = sourceFile
    ? [
        `How does ${sourceFile} fit into the surrounding code?`,
        `Which tests cover the behavior in ${sourceFile}?`,
      ]
    : [];
  questions.push(
    /request|flow|pipeline|process/i.test(message.content)
      ? "Which files implement this flow, and how do they connect?"
      : "Which files define the key functions discussed here?",
    /error|fail|retry|exception/i.test(message.content)
      ? "Where is this failure handled, and are there tests for it?"
      : "What edge cases in this code are covered by tests?",
  );
  return questions.slice(0, 3);
}

function repositoryQuestions(repository: Repository) {
  const name = repository.name;
  return [
    `Where does ${name} start, and how is the project organized?`,
    `Which modules implement the core behavior in ${name}?`,
    repository.language
      ? `How is ${repository.language} used across ${name}?`
      : `Which tests cover the main behavior in ${name}?`,
    `How do the main components in ${name} work together?`,
  ];
}

function InlineMarkdown({ text }: { text: string }) {
  const tokens = text.split(/(`[^`]+`|\*\*[^*]+\*\*|~~[^~]+~~|\*[^*]+\*|_[^_]+_|\[[^\]]+\]\(https?:\/\/[^\s)]+\))/g);
  return <>{tokens.map((token, index) => {
    const link = token.match(/^\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)$/);
    if (link) {
      return <a key={index} href={link[2]} target="_blank" rel="noreferrer" className="rounded-sm font-medium text-primary underline decoration-primary/50 underline-offset-4 hover:decoration-primary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring">{link[1]}</a>;
    }
    if (token.startsWith("`") && token.endsWith("`")) {
      return <code key={index} className="break-all rounded bg-muted px-1.5 py-0.5 font-mono text-[0.85em] text-foreground">{token.slice(1, -1)}</code>;
    }
    if (token.startsWith("**") && token.endsWith("**")) {
      return <strong key={index} className="font-semibold text-foreground">{token.slice(2, -2)}</strong>;
    }
    if (token.startsWith("*") && token.endsWith("*")) {
      return <em key={index}>{token.slice(1, -1)}</em>;
    }
    if ((token.startsWith("_") && token.endsWith("_")) || (token.startsWith("~~") && token.endsWith("~~"))) {
      return token.startsWith("~~")
        ? <del key={index}>{token.slice(2, -2)}</del>
        : <em key={index}>{token.slice(1, -1)}</em>;
    }
    return <span key={index}>{token}</span>;
  })}</>;
}

type MarkdownBlock =
  | { type: "paragraph"; text: string }
  | { type: "quote"; text: string }
  | { type: "heading"; text: string; level: number }
  | { type: "list"; items: string[]; ordered: boolean }
  | { type: "table"; rows: string[][] }
  | { type: "code"; text: string; language: string };

function splitTableRow(line: string) {
  return line.trim().replace(/^\|/, "").replace(/\|$/, "").split("|").map((cell) => cell.trim());
}

function isTableDivider(line: string) {
  const cells = splitTableRow(line);
  return cells.length > 1 && cells.every((cell) => /^:?-{3,}:?$/.test(cell));
}

function parseMarkdownBlocks(markdown: string): MarkdownBlock[] {
  const lines = markdown.split(/\r?\n/);
  const blocks: MarkdownBlock[] = [];
  let index = 0;
  while (index < lines.length) {
    const line = lines[index];
    if (!line.trim()) { index += 1; continue; }

    const fence = line.match(/^\s*```([\w+-]*)\s*$/);
    if (fence) {
      const code: string[] = [];
      index += 1;
      while (index < lines.length && !/^\s*```\s*$/.test(lines[index])) code.push(lines[index++]);
      if (index < lines.length) index += 1;
      blocks.push({ type: "code", text: code.join("\n"), language: fence[1] || "text" });
      continue;
    }

    const heading = line.match(/^\s*(#{1,4})\s+(.+)$/);
    if (heading) {
      blocks.push({ type: "heading", level: heading[1].length, text: heading[2] });
      index += 1;
      continue;
    }

    if (/^\s*>\s?/.test(line)) {
      const quote: string[] = [];
      while (index < lines.length && /^\s*>\s?/.test(lines[index])) quote.push(lines[index++].replace(/^\s*>\s?/, ""));
      blocks.push({ type: "quote", text: quote.join(" ") });
      continue;
    }

    if (line.includes("|") && index + 1 < lines.length && isTableDivider(lines[index + 1])) {
      const rows = [splitTableRow(line)];
      index += 2;
      while (index < lines.length && lines[index].includes("|") && lines[index].trim()) {
        rows.push(splitTableRow(lines[index++]));
      }
      blocks.push({ type: "table", rows });
      continue;
    }

    const listItem = line.match(/^\s*([-*+]|\d+\.)\s+(.+)$/);
    if (listItem) {
      const ordered = /\d+\./.test(listItem[1]);
      const items: string[] = [];
      while (index < lines.length) {
        const item = lines[index].match(/^\s*([-*+]|\d+\.)\s+(.+)$/);
        if (!item || ordered !== /\d+\./.test(item[1])) break;
        items.push(item[2]);
        index += 1;
      }
      blocks.push({ type: "list", items, ordered });
      continue;
    }

    const paragraph: string[] = [];
    while (index < lines.length && lines[index].trim()
      && !/^\s*```/.test(lines[index])
      && !/^\s*#{1,4}\s+/.test(lines[index])
      && !/^\s*>\s?/.test(lines[index])
      && !/^\s*([-*+]|\d+\.)\s+/.test(lines[index])) {
      paragraph.push(lines[index++].trim());
    }
    blocks.push({ type: "paragraph", text: paragraph.join(" ") });
  }
  return blocks;
}

function MarkdownCode({ text, language }: { text: string; language: string }) {
  const lines = useHighlightedCode(text, language);
  return (
    <CodeBlock role="group" aria-label={`${language} code sample`} size="sm" className="my-4 max-w-full rounded-lg border-border/80 bg-muted/20 shadow-sm">
      <CodeBlockHeader className="min-h-9 border-b bg-muted/60 px-3 py-1.5">
        <CodeBlockTitle className="font-mono uppercase tracking-wide text-muted-foreground">{language}</CodeBlockTitle>
      </CodeBlockHeader>
      <CodeBlockContent lineNumbers className="max-h-[28rem] max-w-full bg-muted/20 text-[12px] leading-[1.7] sm:text-[13px]">
        {lines.map((line, index) => <CodeBlockLine key={index}>{line}</CodeBlockLine>)}
      </CodeBlockContent>
    </CodeBlock>
  );
}

function MarkdownText({ text }: { text: string }) {
  const blocks = parseMarkdownBlocks(text);
  return (
    <div className="markdown-answer min-w-0 max-w-[82ch] space-y-4 font-sans text-[15px] leading-[1.8] text-foreground [overflow-wrap:break-word] sm:text-base sm:leading-[1.85]">
      {blocks.map((block, index) => {
        if (block.type === "paragraph") return <p key={index} className="text-pretty"><InlineMarkdown text={block.text} /></p>;
        if (block.type === "quote") return <blockquote key={index} className="rounded-r-md border-l-2 border-primary/50 bg-muted/35 py-2 ps-4 pe-3 text-pretty text-muted-foreground"><InlineMarkdown text={block.text} /></blockquote>;
        if (block.type === "heading") {
          const Heading = block.level === 1 ? "h2" : block.level === 2 ? "h3" : "h4";
          return <Heading key={index} className="pt-2 font-heading text-[1.05rem] font-semibold leading-snug tracking-tight text-foreground sm:text-lg"><InlineMarkdown text={block.text} /></Heading>;
        }
        if (block.type === "list") {
          const List = block.ordered ? "ol" : "ul";
          return <List key={index} className={`space-y-2 ps-6 marker:text-muted-foreground ${block.ordered ? "list-decimal" : "list-disc"}`}>
            {block.items.map((item, itemIndex) => <li key={itemIndex} className="ps-1 text-pretty"><InlineMarkdown text={item} /></li>)}
          </List>;
        }
        if (block.type === "table") return <div key={index} className="max-w-full overflow-x-auto rounded-lg border">
          <table className="w-full min-w-[32rem] border-collapse text-left text-sm">
            <thead className="bg-muted/70"><tr>{block.rows[0].map((cell, cellIndex) => <th key={cellIndex} scope="col" className="border-b px-3 py-2.5 font-semibold"><InlineMarkdown text={cell} /></th>)}</tr></thead>
            <tbody>{block.rows.slice(1).map((row, rowIndex) => <tr key={rowIndex} className="odd:bg-background even:bg-muted/25">{block.rows[0].map((_, cellIndex) => <td key={cellIndex} className="border-b px-3 py-2 align-top"><InlineMarkdown text={row[cellIndex] ?? ""} /></td>)}</tr>)}</tbody>
          </table>
        </div>;
        return <MarkdownCode key={index} text={block.text} language={block.language} />;
      })}
    </div>
  );
}

function AnswerContent({ content }: { content: string }) {
  const answer = splitAnswer(content);
  if (!answer) return <section aria-label="Answer"><MarkdownText text={content} /></section>;
  return (
    <div className="space-y-3">
      <section aria-label="Short answer" className="rounded-xl border border-primary/15 border-l-4 border-l-primary bg-primary/[0.045] px-4 py-3.5 sm:px-5">
        <h3 className="mb-2 text-[11px] font-semibold uppercase tracking-[0.14em] text-primary">Short answer</h3>
        <MarkdownText text={answer.summary} />
      </section>
      {answer.details && (
        <details className="group/details rounded-xl border bg-background/70 px-4 py-3 sm:px-5">
          <summary className="cursor-pointer list-none text-sm font-semibold text-foreground marker:hidden focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring">
            <span className="inline-flex items-center gap-2">Details <ChevronDown className="size-4 transition-transform group-open/details:rotate-180" /></span>
          </summary>
          <div className="mt-3 border-t pt-4"><MarkdownText text={answer.details} /></div>
        </details>
      )}
    </div>
  );
}

const feedbackReasons: { value: ChatAnswerFeedbackReason; label: string }[] = [
  { value: "MISSING_CONTEXT", label: "Missing context" },
  { value: "INCORRECT", label: "Incorrect" },
  { value: "HARD_TO_FOLLOW", label: "Hard to follow" },
];

function AnswerFeedback({
  message,
  onSaved,
}: {
  message: ChatMessage;
  onSaved: (updated: ChatMessage) => void;
}) {
  const [rating, setRating] = useState<ChatAnswerFeedbackRating | null>(
    message.answerFeedbackRating ?? null,
  );
  const [reason, setReason] = useState<ChatAnswerFeedbackReason | null>(
    message.answerFeedbackReason ?? null,
  );
  const [editing, setEditing] = useState(!message.answerFeedbackRating);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const save = async (
    nextRating: ChatAnswerFeedbackRating,
    nextReason?: ChatAnswerFeedbackReason,
  ) => {
    setSaving(true);
    setError(null);
    try {
      const updated = await api.submitAnswerFeedback(message.id, nextRating, nextReason);
      setRating(nextRating);
      setReason(nextReason ?? null);
      setEditing(false);
      onSaved(updated);
    } catch (feedbackError) {
      setError(feedbackError instanceof Error ? feedbackError.message : "Could not save feedback.");
    } finally {
      setSaving(false);
    }
  };

  if (!editing && rating) {
    const reasonLabel = feedbackReasons.find((item) => item.value === reason)?.label;
    return (
      <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
        <span role="status">Thanks for your feedback{reasonLabel ? ` · ${reasonLabel}` : ""}.</span>
        <Button type="button" size="sm" variant="ghost" onClick={() => setEditing(true)}>Change</Button>
      </div>
    );
  }

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-xs text-muted-foreground">Was this answer helpful?</span>
        <Button type="button" size="sm" variant="outline" disabled={saving}
          onClick={() => void save("HELPFUL")}>
          <ThumbsUp /> Helpful
        </Button>
        <Button type="button" size="sm" variant="outline" disabled={saving}
          onClick={() => { setRating("NOT_HELPFUL"); setReason(null); }}>
          <ThumbsDown /> Not helpful
        </Button>
      </div>
      {rating === "NOT_HELPFUL" && (
        <div className="flex flex-wrap items-center gap-2" aria-label="Choose a feedback reason">
          <span className="text-xs text-muted-foreground">What should improve?</span>
          {feedbackReasons.map((item) => (
            <Button key={item.value} type="button" size="sm" variant="outline" disabled={saving}
              onClick={() => void save("NOT_HELPFUL", item.value)}>
              {item.label}
            </Button>
          ))}
        </div>
      )}
      {error && <p className="text-xs text-destructive" role="alert">{error}</p>}
    </div>
  );
}

type FailedMessage = {
  content: string;
  clientMessageId: string;
  sessionId: string | null;
};

function CitationCard({
  repository,
  messageId,
  citation,
  citationIndex,
  onFlagged,
}: {
  repository: Repository;
  messageId: string;
  citation: Citation;
  citationIndex: number;
  onFlagged: () => void;
}) {
  const [isFlagged, setIsFlagged] = useState(Boolean(citation.flaggedIrrelevant));
  const [isFlagging, setIsFlagging] = useState(false);
  const [flagError, setFlagError] = useState<string | null>(null);
  const href = getCitationUrl(repository, citation);
  const lines = citation.startLine
    ? `:${citation.startLine}${citation.endLine && citation.endLine !== citation.startLine ? `-${citation.endLine}` : ""}`
    : "";
  const code = citation.code ?? "";
  const highlightedLines = useHighlightedCode(
    code,
    citation.language ?? "text",
  );
  const flagAsIrrelevant = async () => {
    setIsFlagging(true);
    setFlagError(null);
    try {
      await api.flagCitationIrrelevant(messageId, citationIndex);
      setIsFlagged(true);
      onFlagged();
    } catch (error) {
      setFlagError(
        error instanceof Error ? error.message : "Could not save citation feedback.",
      );
    } finally {
      setIsFlagging(false);
    }
  };

  return (
    <li className="min-w-0">
      <div className="flex min-w-0 items-start gap-2">
        <details className="group/citation min-w-0 flex-1 rounded-md border bg-background">
          <summary className="flex min-w-0 cursor-pointer list-none items-center gap-2 p-2 text-xs">
            <span className="min-w-0 flex-1 break-all font-mono">
              {citation.filePath}
              {lines}
            </span>
            <span className="shrink-0 text-muted-foreground">Preview</span>
            <ChevronDown className="size-3 shrink-0 text-muted-foreground transition-transform group-open/citation:rotate-180" />
          </summary>
          <div className="space-y-2 border-t p-2">
            {code ? (
              <CodeBlock size="sm">
                <CodeBlockContent
                  lineNumbers
                  startLine={citation.startLine ?? 1}
                  className="max-h-72"
                >
                  {highlightedLines.map((line, index) => (
                    <CodeBlockLine key={index} variant="highlighted">
                      {line}
                    </CodeBlockLine>
                  ))}
                </CodeBlockContent>
              </CodeBlock>
            ) : (
              <p className="text-xs text-muted-foreground">
                Source preview is unavailable for this citation.
              </p>
            )}
            <div className="flex flex-wrap items-center justify-between gap-2">
              {href && (
                <a
                  className="inline-flex items-center gap-1 text-xs underline underline-offset-4"
                  href={href}
                  target="_blank"
                  rel="noreferrer"
                >
                  Open on GitHub
                  <ExternalLink className="size-3" />
                </a>
              )}
              {!href && (
                <span className="text-xs text-muted-foreground">
                  Commit link unavailable for this citation.
                </span>
              )}
              <Button
                type="button"
                size="sm"
                variant={isFlagged ? "secondary" : "outline"}
                onClick={flagAsIrrelevant}
                disabled={isFlagged || isFlagging}
              >
                {isFlagged ? <Check /> : <Flag />}
                {isFlagged ? "Marked irrelevant" : "Flag as irrelevant"}
              </Button>
            </div>
          </div>
        </details>
        {href && (
          <a
            className="shrink-0 rounded-md p-2 text-muted-foreground hover:bg-muted hover:text-foreground"
            href={href}
            target="_blank"
            rel="noreferrer"
            aria-label={`Open ${citation.filePath}${lines} on GitHub`}
            title="Open on GitHub"
          >
            <ExternalLink className="size-4" />
          </a>
        )}
      </div>
      {flagError && (
        <p className="mt-1 text-xs text-destructive" role="alert">
          {flagError}
        </p>
      )}
    </li>
  );
}

function CopyAnswerButton({
  message,
  repository,
}: {
  message: ChatMessage;
  repository: Repository;
}) {
  const [copied, setCopied] = useState(false);
  const [copyError, setCopyError] = useState<string | null>(null);

  useEffect(() => {
    if (!copied) {
      return;
    }
    const timeout = window.setTimeout(() => setCopied(false), 1800);
    return () => window.clearTimeout(timeout);
  }, [copied]);

  const copyAnswer = async () => {
    const sources = message.citations.map((citation) => {
      const lines = citation.startLine
        ? `:${citation.startLine}${citation.endLine && citation.endLine !== citation.startLine ? `-${citation.endLine}` : ""}`
        : "";
      const label = `${citation.filePath}${lines}`;
      const href = getCitationUrl(repository, citation);
      return href ? `- [${label}](${href})` : `- ${label}`;
    });
    const text = `${message.content}${
      sources.length > 0 ? `\n\nSources:\n${sources.join("\n")}` : ""
    }`;

    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      setCopyError(null);
    } catch (error) {
      setCopyError(
        error instanceof Error ? error.message : "Could not copy the answer.",
      );
    }
  };

  return (
    <div className="flex flex-col items-end gap-1">
      <Button
        type="button"
        size="sm"
        variant="ghost"
        onClick={copyAnswer}
        aria-label={copied ? "Answer and citations copied" : "Copy answer with citations"}
      >
        {copied ? <Check /> : <Copy />}
        {copied ? "Copied" : "Copy answer"}
      </Button>
      {copyError && (
        <p className="text-xs text-destructive" role="alert">
          {copyError}
        </p>
      )}
    </div>
  );
}

function useRepository(repositoryId: string) {
  return useQuery({
    queryKey: queryKeys.repos.detail(repositoryId),
    queryFn: () => api.getRepo(repositoryId),
    retry: false,
  });
}

function ChatWorkspace({ repositoryId }: { repositoryId: string }) {
  const queryClient = useQueryClient();
  const repositoryQuery = useRepository(repositoryId);
  const sessionsKey = queryKeys.chat.sessions(repositoryId);
  const sessionsQuery = useQuery({
    queryKey: sessionsKey,
    queryFn: () => api.listSessions(repositoryId),
    enabled: Boolean(repositoryQuery.data),
    retry: false,
  });

  const [selectedSessionId, setSelectedSessionId] = useState<
    string | null | undefined
  >(undefined);
  const activeSessionId =
    selectedSessionId === undefined
      ? (sessionsQuery.data?.[0]?.id ?? null)
      : selectedSessionId;
  const activeSession = sessionsQuery.data?.find(
    (session) => session.id === activeSessionId,
  );
  const messagesKey = queryKeys.chat.messages(activeSessionId ?? "new");
  const messagesQuery = useInfiniteQuery({
    queryKey: messagesKey,
    queryFn: ({ pageParam }) => api.getMessages(activeSessionId!, pageParam),
    enabled: Boolean(activeSessionId),
    retry: false,
    initialPageParam: 0,
    getNextPageParam: (lastPage) => lastPage.hasMore ? lastPage.page + 1 : undefined,
  });

  const [draft, setDraft] = useState("");
  const [streamedReply, setStreamedReply] = useState("");
  const [interruptedReply, setInterruptedReply] = useState("");
  const [isSending, setIsSending] = useState(false);
  const [sendError, setSendError] = useState<string | null>(null);
  const [failedMessage, setFailedMessage] = useState<FailedMessage | null>(null);
  const [sessionError, setSessionError] = useState<string | null>(null);
  const [isRenaming, setIsRenaming] = useState(false);
  const [renameDraft, setRenameDraft] = useState("");
  const [isDeleting, setIsDeleting] = useState(false);
  const [isDeleteDialogOpen, setIsDeleteDialogOpen] = useState(false);
  const [streamPhase, setStreamPhase] = useState<
    "context" | "response" | "saving" | null
  >(null);
  const [streamStartedAt, setStreamStartedAt] = useState<number | null>(null);
  const [streamElapsedSeconds, setStreamElapsedSeconds] = useState(0);
  const streamedReplyRef = useRef("");
  const messageInputRef = useRef<HTMLTextAreaElement>(null);
  const activeStreamController = useRef<AbortController | null>(null);
  const repository = repositoryQuery.data;
  const messages = messagesQuery.data?.pages
    .slice()
    .reverse()
    .flatMap((page) => page.messages) ?? [];
  const latestAssistantMessageId = [...messages].reverse()
    .find((message) => message.role === "ASSISTANT")?.id;
  const canChat = repository?.indexStatus === "READY";

  useEffect(
    () => () => activeStreamController.current?.abort(),
    [],
  );

  useEffect(() => {
    if (!isSending || streamStartedAt === null) return;
    const timer = window.setInterval(() => {
      setStreamElapsedSeconds(Math.floor((Date.now() - streamStartedAt) / 1000));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [isSending, streamStartedAt]);

  const startNewChat = () => {
    setSelectedSessionId(null);
    setSessionError(null);
    setIsRenaming(false);
    setSendError(null);
    setStreamedReply("");
    streamedReplyRef.current = "";
    setInterruptedReply("");
    setFailedMessage(null);
    setDraft("");
  };

  const selectConversation = (sessionId: string) => {
    setSelectedSessionId(sessionId === "new" ? null : sessionId);
    setSessionError(null);
    setIsRenaming(false);
    setSendError(null);
    setStreamedReply("");
    streamedReplyRef.current = "";
    setInterruptedReply("");
    setFailedMessage(null);
    setDraft("");
  };

  const beginRename = () => {
    if (activeSession) {
      setRenameDraft(activeSession.title);
      setSessionError(null);
      setIsRenaming(true);
    }
  };

  const saveSessionTitle = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!activeSessionId || !renameDraft.trim()) {
      return;
    }

    setSessionError(null);
    try {
      const updated = await api.renameSession(activeSessionId, renameDraft.trim());
      queryClient.setQueryData<ChatSession[]>(sessionsKey, (current) =>
        current?.map((session) => session.id === updated.id ? updated : session),
      );
      setIsRenaming(false);
    } catch (error) {
      setSessionError(
        error instanceof Error ? error.message : "Could not rename this conversation.",
      );
    }
  };

  const deleteCurrentSession = async () => {
    if (!activeSessionId) {
      return;
    }

    setSessionError(null);
    setIsDeleting(true);
    try {
      await api.deleteSession(activeSessionId);
      const remaining = (sessionsQuery.data ?? []).filter(
        (session) => session.id !== activeSessionId,
      );
      queryClient.setQueryData(sessionsKey, remaining);
      queryClient.removeQueries({
        queryKey: queryKeys.chat.messages(activeSessionId),
      });
      setSelectedSessionId(remaining[0]?.id ?? null);
      setSendError(null);
      setFailedMessage(null);
      setDraft("");
      setIsDeleteDialogOpen(false);
    } catch (error) {
      setSessionError(
        error instanceof Error ? error.message : "Could not delete this conversation.",
      );
    } finally {
      setIsDeleting(false);
    }
  };

  const sendMessage = async (
    content: string,
    clientMessageId: string,
    existingSessionId: string | null,
    broaderSearch = false,
  ) => {
    if (!content || !repository || !canChat || isSending) {
      return;
    }

    setIsSending(true);
    setSendError(null);
    setStreamedReply("");
    streamedReplyRef.current = "";
    setInterruptedReply("");
    setStreamElapsedSeconds(0);
    setStreamStartedAt(Date.now());
    setStreamPhase("context");
    const controller = new AbortController();
    activeStreamController.current = controller;

    let sessionId = existingSessionId;
    try {
      if (!sessionId) {
        const session = await api.createSession(repository.id);
        sessionId = session.id;
        setSelectedSessionId(sessionId);
        queryClient.setQueryData<ChatSession[]>(sessionsKey, (current) => [
          session,
          ...(current ?? []),
        ]);
        queryClient.setQueryData<InfiniteData<ChatMessagePage, number>>(queryKeys.chat.messages(sessionId), {
          pages: [{ messages: [], page: 0, pageSize: 50, hasMore: false }],
          pageParams: [0],
        });
      }

      const sessionMessagesKey = queryKeys.chat.messages(sessionId);
      await streamChatMessage(
        sessionId,
        content,
        clientMessageId,
        (streamEvent) => {
          switch (streamEvent.type) {
            case "user_message":
              setStreamPhase("response");
              queryClient.setQueryData<InfiniteData<ChatMessagePage, number>>(
                sessionMessagesKey,
                (current) => appendToNewestPage(current, streamEvent.message),
              );
              break;
            case "token":
              streamedReplyRef.current += streamEvent.token;
              setStreamedReply((current) => current + streamEvent.token);
              break;
            case "saving":
              setStreamPhase("saving");
              break;
            case "assistant_message":
              streamedReplyRef.current = "";
              queryClient.setQueryData<InfiniteData<ChatMessagePage, number>>(
                sessionMessagesKey,
                (current) => appendToNewestPage(current, streamEvent.message),
              );
              setStreamedReply("");
              break;
            case "done":
              setStreamedReply("");
              setStreamPhase(null);
              break;
          }
        },
        controller.signal,
        broaderSearch,
      );

      setDraft((current) => (current.trim() === content ? "" : current));
      setFailedMessage(null);
      await queryClient.invalidateQueries({ queryKey: sessionMessagesKey });
    } catch (error) {
      setSendError(
        controller.signal.aborted
          ? "Reply stopped. You can retry it below."
          : error instanceof Error
            ? error.message
            : "Could not send your message.",
      );
      if (streamedReplyRef.current) {
        setInterruptedReply(streamedReplyRef.current);
      }
      setFailedMessage({ content, clientMessageId, sessionId });
      if (sessionId) {
        await queryClient.invalidateQueries({
          queryKey: queryKeys.chat.messages(sessionId),
        });
      }
    } finally {
      if (activeStreamController.current === controller) {
        activeStreamController.current = null;
      }
      setIsSending(false);
      setStreamedReply("");
      setStreamPhase(null);
      setStreamStartedAt(null);
    }
  };

  const submitMessage = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const content = draft.trim();
    if (!content || !repository || !canChat || isSending) {
      return;
    }

    const retry = failedMessage?.content === content ? failedMessage : null;
    void sendMessage(
      content,
      retry?.clientMessageId ?? crypto.randomUUID(),
      retry ? retry.sessionId : activeSessionId,
    );
  };

  const retryFailedMessage = () => {
    if (failedMessage) {
      void sendMessage(
        failedMessage.content,
        failedMessage.clientMessageId,
        failedMessage.sessionId,
      );
    }
  };

  const title = repository?.fullName ?? "Repository chat";

  return (
    <AppShell
      title={title}
      description="Ask questions about the indexed code."
      actions={
        <div className="flex gap-2">
          <Button
            variant="outline"
            size="sm"
            className="px-2 sm:px-2.5"
            render={<Link href="/dashboard" />}
            aria-label="Repositories"
          >
            <ArrowLeft />
            <span className="hidden sm:inline">Repositories</span>
          </Button>
          <Button
            variant="outline"
            size="sm"
            className="px-2 sm:px-2.5"
            onClick={startNewChat}
            disabled={!canChat || isSending}
            aria-label="New chat"
          >
            <Plus />
            <span className="hidden sm:inline">New chat</span>
          </Button>
        </div>
      }
    >
      <div className="flex min-h-0 flex-1 flex-col">
        {repositoryQuery.isPending ? (
          <p className="p-6 text-sm text-muted-foreground" role="status">
            Loading repository…
          </p>
        ) : repositoryQuery.isError || !repository ? (
          <div
            className="m-6 flex flex-wrap items-center justify-between gap-3 rounded-md border border-destructive/40 bg-destructive/5 p-3 text-sm text-destructive"
            role="alert"
          >
            <p>
              Could not load this repository:{" "}
              {repositoryQuery.error?.message ?? "Repository not found."}
            </p>
            <Button
              type="button"
              size="sm"
              variant="outline"
              onClick={() => void repositoryQuery.refetch()}
            >
              Try again
            </Button>
          </div>
        ) : !canChat ? (
          <Card className="m-4">
            <CardContent className="space-y-2 py-6">
              <h2 className="font-medium">Index this repository first</h2>
              <p className="text-sm text-muted-foreground">
                Chat becomes available when indexing finishes. Current status:{" "}
                {repository.indexStatus}.
              </p>
              {repository.errorMessage && (
                <p className="text-sm text-destructive" role="alert">
                  {repository.errorMessage}
                </p>
              )}
              <Button render={<Link href="/dashboard" />}>
                Back to repositories
              </Button>
            </CardContent>
          </Card>
        ) : (
          <>
            <div className="flex flex-wrap items-center gap-2 border-b px-4 py-2 md:px-6">
              <div className="flex min-w-0 flex-1 basis-full items-center gap-2 sm:basis-auto">
                <label
                  className="shrink-0 text-xs font-medium"
                  htmlFor="chat-session-select"
                >
                  Conversation
                </label>
                <select
                  id="chat-session-select"
                  className="min-w-0 max-w-full flex-1 rounded-md border bg-background px-2 py-1.5 text-sm"
                  value={activeSessionId ?? "new"}
                  onChange={(event) => selectConversation(event.target.value)}
                  disabled={sessionsQuery.isPending || isSending}
                >
                  <option value="new">New conversation</option>
                  {(sessionsQuery.data ?? []).map((session) => (
                    <option key={session.id} value={session.id}>
                      {session.title}
                    </option>
                  ))}
                </select>
              </div>
              {activeSessionId && !isRenaming && (
                <div className="flex basis-full items-center gap-1 sm:basis-auto">
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={beginRename}
                    disabled={isSending}
                  >
                    <Pencil />
                    Rename
                  </Button>
                  <Button
                    type="button"
                    size="sm"
                    variant="destructive"
                    onClick={() => setIsDeleteDialogOpen(true)}
                    disabled={isSending}
                  >
                    <Trash2 />
                    Delete
                  </Button>
                </div>
              )}
              {activeSessionId && isRenaming && (
                <form
                  className="flex min-w-0 flex-1 basis-full flex-wrap items-center gap-2 sm:basis-auto"
                  onSubmit={saveSessionTitle}
                >
                  <label className="sr-only" htmlFor="chat-session-title">
                    Conversation name
                  </label>
                  <input
                    id="chat-session-title"
                    className="min-w-32 flex-1 rounded-md border bg-background px-2 py-1.5 text-sm"
                    value={renameDraft}
                    onChange={(event) => setRenameDraft(event.target.value)}
                    maxLength={200}
                    autoFocus
                  />
                  <Button
                    type="submit"
                    size="sm"
                    disabled={!renameDraft.trim()}
                  >
                    Save
                  </Button>
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() => setIsRenaming(false)}
                  >
                    Cancel
                  </Button>
                </form>
              )}
              <p className="basis-full break-words text-xs text-muted-foreground sm:hidden">
                Repository: {repository.fullName}
                <span aria-hidden="true"> · </span>
                Conversation: {activeSession?.title ?? "New conversation"}
              </p>
            </div>
            {sessionError && (
              <p className="mx-4 mt-2 text-sm text-destructive md:mx-6" role="alert">
                {sessionError}
              </p>
            )}
            <AlertDialog
              open={isDeleteDialogOpen}
              onOpenChange={setIsDeleteDialogOpen}
            >
              <AlertDialogContent>
                <AlertDialogHeader>
                  <AlertDialogTitle>Delete this conversation?</AlertDialogTitle>
                  <AlertDialogDescription>
                    This permanently deletes the conversation and its messages
                    for {repository.fullName}.
                  </AlertDialogDescription>
                </AlertDialogHeader>
                <AlertDialogFooter>
                  <AlertDialogCancel disabled={isDeleting}>
                    Cancel
                  </AlertDialogCancel>
                  <AlertDialogAction
                    variant="destructive"
                    onClick={() => void deleteCurrentSession()}
                    disabled={isDeleting}
                  >
                    {isDeleting ? "Deleting…" : "Delete conversation"}
                  </AlertDialogAction>
                </AlertDialogFooter>
              </AlertDialogContent>
            </AlertDialog>
            <section
              aria-label="Chat messages"
              className="min-h-0 flex-1 space-y-4 overflow-y-auto p-4 md:p-6"
            >
              {messagesQuery.hasNextPage && (
                <div className="flex justify-center">
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    disabled={messagesQuery.isFetchingNextPage}
                    onClick={() => void messagesQuery.fetchNextPage()}
                  >
                    {messagesQuery.isFetchingNextPage ? "Loading older messages…" : "Load older messages"}
                  </Button>
                </div>
              )}
              {sessionsQuery.isError && (
                <div
                  className="flex flex-wrap items-center justify-between gap-3 rounded-md border border-destructive/40 bg-destructive/5 p-3 text-sm text-destructive"
                  role="alert"
                >
                  <p>Could not load chat history: {sessionsQuery.error.message}</p>
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() => void sessionsQuery.refetch()}
                  >
                    Try again
                  </Button>
                </div>
              )}
              {activeSessionId && messagesQuery.isPending ? (
                <p className="text-sm text-muted-foreground" role="status">
                  Loading conversation…
                </p>
              ) : null}
              {activeSessionId && messagesQuery.isError && (
                <div
                  className="flex flex-wrap items-center justify-between gap-3 rounded-md border border-destructive/40 bg-destructive/5 p-3 text-sm text-destructive"
                  role="alert"
                >
                  <p>Could not load this conversation: {messagesQuery.error.message}</p>
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() => void messagesQuery.refetch()}
                  >
                    Try again
                  </Button>
                </div>
              )}
              {messages.map((message, messageIndex) => {
                const precedingUserMessage =
                  message.noRelevantCode && message.role === "ASSISTANT"
                    ? messages
                        .slice(0, messageIndex)
                        .reverse()
                        .find((candidate) => candidate.role === "USER")
                    : undefined;

                return (
                  <article
                    aria-label={message.role === "USER" ? "Your message" : "Assistant answer"}
                    className={`flex w-full min-w-0 ${message.role === "USER" ? "justify-end" : "justify-start"}`}
                    key={message.id}
                  >
                    <div
                      className={`min-w-0 space-y-3 rounded-xl border [overflow-wrap:anywhere] ${
                        message.role === "USER"
                          ? "w-fit max-w-[min(94%,48rem)] border-primary/20 bg-primary/[0.045] px-4 py-3 text-sm leading-6 sm:text-[15px]"
                          : "w-full max-w-4xl bg-card px-4 py-4 text-foreground sm:px-5 sm:py-5"
                      }`}
                    >
                      {message.role === "ASSISTANT" ? (
                        <AnswerContent content={message.content} />
                      ) : (
                        <p className="whitespace-pre-wrap break-words text-sm">
                          {message.content}
                        </p>
                      )}
                      {precedingUserMessage && (
                        <div className="space-y-2 border-t pt-2">
                          <p className="text-xs text-muted-foreground">
                            No chunks passed the relevance threshold. A broader
                            search can include less-confident matches.
                          </p>
                          <Button
                            type="button"
                            size="sm"
                            variant="outline"
                            disabled={isSending}
                            onClick={() =>
                              void sendMessage(
                                precedingUserMessage.content,
                                precedingUserMessage.clientMessageId ??
                                  crypto.randomUUID(),
                                activeSessionId,
                                true,
                              )
                            }
                          >
                            Search more broadly
                          </Button>
                        </div>
                      )}
                      {message.role === "ASSISTANT" && (
                        <div className="space-y-2 border-t pt-2">
                          <p className="text-xs font-medium text-muted-foreground">
                            Sources ({message.citations.length})
                          </p>
                          {message.citations.length > 0 ? (
                            <ul className="grid min-w-0 gap-2 sm:grid-cols-2">
                              {message.citations.map((citation, index) => (
                                <CitationCard
                                  key={`${citation.filePath}-${index}`}
                                  repository={repository}
                                  messageId={message.id}
                                  citation={citation}
                                  citationIndex={index}
                                  onFlagged={() => {
                                    void queryClient.invalidateQueries({
                                      queryKey: messagesKey,
                                    });
                                  }}
                                />
                              ))}
                            </ul>
                          ) : (
                            <p className="text-xs text-muted-foreground">
                              No source citations were attached to this answer.
                            </p>
                          )}
                        </div>
                      )}
                      {message.role === "ASSISTANT" && (
                        <>
                          <div className="flex flex-wrap items-start justify-between gap-2 border-t pt-2">
                            <AnswerFeedback
                              message={message}
                              onSaved={(updated) => {
                                queryClient.setQueryData<InfiniteData<ChatMessagePage, number>>(
                                  messagesKey,
                                  (current) => current && ({
                                    ...current,
                                    pages: current.pages.map((page) => ({
                                      ...page,
                                      messages: page.messages.map((item) =>
                                        item.id === updated.id ? updated : item,
                                      ),
                                    })),
                                  }),
                                );
                              }}
                            />
                            <CopyAnswerButton message={message} repository={repository} />
                          </div>
                          {!message.noRelevantCode && message.id === latestAssistantMessageId && (
                            <div className="flex flex-wrap gap-2" aria-label="Suggested follow-up questions">
                              {suggestedFollowups(message).map((question) => (
                                <Button key={question} type="button" size="sm" variant="outline"
                                  disabled={isSending}
                                  onClick={() => void sendMessage(question, crypto.randomUUID(), activeSessionId)}>
                                  {question}
                                </Button>
                              ))}
                            </div>
                          )}
                        </>
                      )}
                    </div>
                  </article>
                );
              })}
              {isSending && (
                <article className="flex justify-start">
                  <div
                    className="w-full max-w-4xl whitespace-pre-wrap break-words rounded-xl border bg-card px-4 py-4 text-[15px] leading-7 text-foreground sm:px-5"
                    aria-live="polite"
                  >
                    <p className="mb-2 text-xs font-medium text-muted-foreground">
                      {streamPhase === "context"
                        ? `Searching indexed code · ${streamElapsedSeconds}s`
                        : streamPhase === "saving"
                          ? `Saving reply · ${streamElapsedSeconds}s`
                          : `Generating answer · ${streamElapsedSeconds}s`}
                    </p>
                    <div className="min-w-0"><MarkdownText text={streamedReply} /></div>
                  </div>
                </article>
              )}
              {messages.length === 0 && !isSending && !messagesQuery.isError &&
                (!activeSessionId || !messagesQuery.isPending) && (
                <div className="space-y-3 rounded-lg border bg-card p-4">
                  <div>
                    <h2 className="text-sm font-semibold">Explore {repository.name}</h2>
                    <p className="mt-1 text-sm text-muted-foreground">
                      Pick a question to add it to the composer, then edit or send it.
                    </p>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    {repositoryQuestions(repository).map((question) => (
                      <Button key={question} type="button" size="sm" variant="outline"
                        onClick={() => {
                          setDraft(question);
                          window.requestAnimationFrame(() => messageInputRef.current?.focus());
                        }}>
                        {question}
                      </Button>
                    ))}
                  </div>
                </div>
              )}
            </section>

            {sendError && (
              <div
                className="mx-4 rounded-md border border-destructive/40 bg-destructive/5 p-3 text-sm text-destructive md:mx-6"
                role="alert"
              >
                <p>{sendError}</p>
                {interruptedReply && (
                  <div className="mt-2 rounded-md border bg-background p-3">
                    <p className="mb-1 text-xs font-medium text-muted-foreground">Partial answer</p>
                    <p className="whitespace-pre-wrap break-words text-sm">{interruptedReply}</p>
                  </div>
                )}
                {failedMessage && (
                  <Button
                    className="mt-2"
                    type="button"
                    variant="outline"
                    size="sm"
                    onClick={retryFailedMessage}
                    disabled={isSending}
                  >
                    Try again
                  </Button>
                )}
              </div>
            )}

            <form
              className="space-y-2 border-t bg-background p-3 md:px-6 md:py-4"
              onSubmit={submitMessage}
            >
              <label className="sr-only" htmlFor="chat-message">
                Message
              </label>
              <textarea
                id="chat-message"
                ref={messageInputRef}
                className="min-h-24 w-full resize-y rounded-md border bg-background p-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring"
                placeholder={`Ask about ${repository.fullName}…`}
                value={draft}
                onChange={(event) => setDraft(event.target.value)}
                disabled={isSending || sessionsQuery.isPending}
              />
              <div className="flex flex-wrap items-center justify-between gap-3">
                <p className="min-w-0 flex-1 text-xs text-muted-foreground">
                  Answers use the indexed repository and include source links
                  when available.
                </p>
                {isSending ? (
                  <Button
                    type="button"
                    variant="outline"
                    onClick={() => activeStreamController.current?.abort()}
                  >
                    <Square />
                    Stop
                  </Button>
                ) : (
                  <Button
                    type="submit"
                    disabled={sessionsQuery.isPending || !draft.trim()}
                  >
                    <Send />
                    Send
                  </Button>
                )}
              </div>
            </form>
          </>
        )}
      </div>
    </AppShell>
  );
}

export default function RepositoryChatPage() {
  return (
    <Suspense
      fallback={
        <div className="flex min-h-svh items-center justify-center text-sm text-muted-foreground">
          Loading chat…
        </div>
      }
    >
      <RepositoryChatRoute />
    </Suspense>
  );
}

function RepositoryChatRoute() {
  const params = useParams<{ repositoryId: string }>();

  return (
    <RequireAuth>
      <ChatWorkspace repositoryId={params.repositoryId} />
    </RequireAuth>
  );
}
