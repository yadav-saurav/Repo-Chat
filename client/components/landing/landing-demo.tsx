"use client";

import { useState } from "react";
import { ArrowRight, FolderGit2 } from "lucide-react";

const examples = [
  {
    question: "How does a question become a cited answer?",
    answer:
      "RepoChat checks that the repository is indexed, retrieves relevant code, then streams an answer grounded in that context. It saves the finished reply with citations so you can inspect the source.",
    citations: [
      {
        label: "ChatService.java",
        path: "backend/src/main/java/repochat/backend/services/ChatService.java",
      },
      {
        label: "ChatStreamHandler.java",
        path: "backend/src/main/java/repochat/backend/services/ai/ChatStreamHandler.java",
      },
    ],
  },
  {
    question: "What happens when I re-index a repository?",
    answer:
      "RepoChat checks the latest default-branch commit. If the code changed, it rebuilds the index from supported files, reports progress, and makes chat available when indexing finishes.",
    citations: [
      {
        label: "IndexingService.java",
        path: "backend/src/main/java/repochat/backend/services/indexing/IndexingService.java",
      },
      {
        label: "IndexingJobQueue.java",
        path: "backend/src/main/java/repochat/backend/services/indexing/IndexingJobQueue.java",
      },
    ],
  },
  {
    question: "Which files are included in the index?",
    answer:
      "RepoChat indexes supported source code, documentation, and configuration files up to 100 KB each. It skips common dependency and build folders, so generated output does not crowd out the code you want to explore.",
    citations: [
      {
        label: "CodeFileFilter.java",
        path: "backend/src/main/java/repochat/backend/services/indexing/CodeFileFilter.java",
      },
      {
        label: "IndexingService.java",
        path: "backend/src/main/java/repochat/backend/services/indexing/IndexingService.java",
      },
    ],
  },
] as const;

const githubRepo = "https://github.com/Devesh-Yadav-cuj/Repochat";

export function LandingDemo() {
  const [activeExample, setActiveExample] = useState(0);
  const example = examples[activeExample];

  return (
    <section
      aria-labelledby="example-preview-title"
      className="mx-auto w-full max-w-2xl"
    >
      <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
        <h2
          id="example-preview-title"
          className="font-heading text-sm font-medium"
        >
          Explore a real codebase
        </h2>
        <span className="rounded-full border bg-background/80 px-2.5 py-1 text-xs text-muted-foreground">
          RepoChat example
        </span>
      </div>
      <div className="overflow-hidden rounded-2xl border bg-card/90 shadow-lg shadow-primary/5 backdrop-blur">
        <div className="flex flex-wrap items-center justify-between gap-2 border-b bg-muted/40 px-4 py-3">
          <div className="flex min-w-0 items-center gap-2 text-sm">
            <FolderGit2 className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
            <span className="truncate font-medium">RepoChat / backend</span>
          </div>
          <a
            href={githubRepo}
            target="_blank"
            rel="noreferrer"
            className="text-xs text-muted-foreground underline underline-offset-4 hover:text-foreground"
          >
            View repository
          </a>
        </div>
        <div className="space-y-5 p-4 sm:p-6">
          <div className="flex flex-wrap gap-2" aria-label="Try a sample question">
            {examples.map((item, index) => (
              <button
                key={item.question}
                type="button"
                aria-pressed={activeExample === index}
                onClick={() => setActiveExample(index)}
                className={`rounded-full border px-3 py-1.5 text-left text-xs transition-colors hover:bg-muted focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring ${
                  activeExample === index
                    ? "border-primary/40 bg-primary/10 text-foreground"
                    : "bg-background text-muted-foreground"
                }`}
              >
                {item.question}
              </button>
            ))}
          </div>
          <div
            key={example.question}
            className="space-y-4"
            aria-live="polite"
          >
            <div className="ml-auto max-w-[95%] rounded-2xl rounded-br-sm bg-primary px-4 py-3 text-sm text-primary-foreground sm:max-w-[85%]">
              {example.question}
            </div>
            <div className="max-w-[95%] space-y-3 text-sm leading-relaxed sm:max-w-[90%]">
              <p>{example.answer}</p>
              <div
                className="flex flex-wrap gap-2"
                aria-label="Example source citations"
              >
                {example.citations.map((citation) => (
                  <a
                    key={citation.path}
                    href={`${githubRepo}/blob/main/${citation.path}`}
                    target="_blank"
                    rel="noreferrer"
                    className="inline-flex max-w-full items-center gap-2 rounded-lg border bg-background px-3 py-2 text-xs transition-colors hover:bg-muted"
                  >
                    <span
                      className="size-1.5 shrink-0 rounded-full bg-primary"
                      aria-hidden="true"
                    />
                    <span className="truncate font-mono">{citation.label}</span>
                    <ArrowRight
                      className="size-3 shrink-0 text-muted-foreground"
                      aria-hidden="true"
                    />
                  </a>
                ))}
              </div>
            </div>
          </div>
        </div>
        <div className="border-t bg-muted/20 px-4 py-3 text-xs text-muted-foreground">
          Answers cite the files they use, so you can check the code yourself.
        </div>
      </div>
    </section>
  );
}
