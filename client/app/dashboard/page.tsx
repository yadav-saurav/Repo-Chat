"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import {
  useIsFetching,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import { formatDistanceStrict } from "date-fns";
import {
  ExternalLink,
  CircleCheck,
  FolderGit2,
  GitBranch,
  LoaderCircle,
  RefreshCw,
  Search,
  X,
} from "lucide-react";

import { AppShell } from "@/components/layout/app-shell";
import { RequireAuth } from "@/components/providers/require-auth";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { LanguageIcon } from "@/components/icons/language-icon";
import {
  api,
  getCitationUrl,
  type CitationFeedback,
  type Repository,
} from "@/lib/api";
import { queryKeys } from "@/lib/query-keys";

function RepositoryList() {
  const [search, setSearch] = useState("");
  const [statusFilter, setStatusFilter] = useState<
    "ALL" | "READY" | "INDEXING" | "FAILED"
  >("ALL");
  const queryClient = useQueryClient();
  const repositoriesQuery = useQuery({
    queryKey: queryKeys.repos.list(),
    queryFn: () => api.listRepos(true),
    retry: false,
    refetchInterval: (query) =>
      query.state.data?.some(
        (repository) => repository.indexStatus === "INDEXING",
      )
        ? 3000
        : false,
  });

  const indexMutation = useMutation({
    mutationFn: (repositoryId: string) => api.startIndex(repositoryId),
    onSuccess: (updatedRepository) => {
      queryClient.setQueryData<Repository[]>(
        queryKeys.repos.list(),
        (repositories) =>
          repositories?.map((repository) =>
            repository.id === updatedRepository.id
              ? updatedRepository
              : repository,
          ),
      );
    },
  });

  const repositories = repositoriesQuery.data ?? [];
  const normalizedSearch = search.trim().toLocaleLowerCase();
  const filteredRepositories = repositories.filter((repository) => {
    const matchesStatus =
      statusFilter === "ALL" || repository.indexStatus === statusFilter;
    const searchableText = [
      repository.fullName,
      repository.description,
      repository.language,
      repository.defaultBranch,
    ]
      .filter(Boolean)
      .join(" ")
      .toLocaleLowerCase();

    return matchesStatus && searchableText.includes(normalizedSearch);
  });
  const filterOptions = [
    { value: "ALL", label: "All", count: repositories.length },
    {
      value: "READY",
      label: "Ready",
      count: repositories.filter((repository) => repository.indexStatus === "READY").length,
    },
    {
      value: "INDEXING",
      label: "Indexing",
      count: repositories.filter((repository) => repository.indexStatus === "INDEXING").length,
    },
    {
      value: "FAILED",
      label: "Failed",
      count: repositories.filter((repository) => repository.indexStatus === "FAILED").length,
    },
  ] as const;

  return (
    <div className="space-y-4 p-4 md:p-6">
      {repositoriesQuery.isError && repositories.length > 0 && (
        <div
          className="flex flex-wrap items-center justify-between gap-3 rounded-md border border-destructive/40 bg-destructive/5 p-3 text-sm text-destructive"
          role="alert"
        >
          <p>Could not load repositories: {repositoriesQuery.error.message}</p>
          <Button
            type="button"
            size="sm"
            variant="outline"
            onClick={() => void repositoriesQuery.refetch()}
          >
            Try again
          </Button>
        </div>
      )}

      {indexMutation.isError && (
        <div
          className="flex flex-wrap items-center justify-between gap-3 rounded-md border border-destructive/40 bg-destructive/5 p-3 text-sm text-destructive"
          role="alert"
        >
          <p>Could not start indexing: {indexMutation.error.message}</p>
          {indexMutation.variables && (
            <Button
              type="button"
              size="sm"
              variant="outline"
              onClick={() => indexMutation.mutate(indexMutation.variables)}
            >
              Try again
            </Button>
          )}
        </div>
      )}

      {repositoriesQuery.isPending ? (
        <p className="text-sm text-muted-foreground" role="status">
          Loading your GitHub repositories…
        </p>
      ) : repositoriesQuery.isError && repositories.length === 0 ? (
        <Card>
          <CardContent className="flex flex-col items-center gap-4 py-10 text-center sm:py-12">
            <div className="flex size-12 items-center justify-center rounded-2xl bg-destructive/10 text-destructive">
              <RefreshCw className="size-5" aria-hidden="true" />
            </div>
            <div className="max-w-md space-y-2">
              <h2 className="font-heading text-lg font-semibold">
                Couldn’t load your repositories
              </h2>
              <p className="text-sm text-muted-foreground">
                {repositoriesQuery.error.message ||
                  "We couldn’t reach GitHub. Check your connection and try again."}
              </p>
              <p className="text-sm text-muted-foreground">
                If this keeps happening, reconnect GitHub and confirm RepoChat
                has permission to view your repositories.
              </p>
            </div>
            <Button
              type="button"
              disabled={repositoriesQuery.isFetching}
              onClick={() => void repositoriesQuery.refetch()}
            >
              <RefreshCw
                className={`size-4 ${repositoriesQuery.isFetching ? "animate-spin" : ""}`}
                aria-hidden="true"
              />
              {repositoriesQuery.isFetching ? "Trying again…" : "Try again"}
            </Button>
          </CardContent>
        </Card>
      ) : repositories.length === 0 && !repositoriesQuery.isError ? (
        <Card>
          <CardContent className="flex flex-col items-center gap-4 py-10 text-center sm:py-12">
            <div className="flex size-12 items-center justify-center rounded-2xl bg-muted text-muted-foreground">
              <FolderGit2 className="size-5" aria-hidden="true" />
            </div>
            <div className="max-w-md space-y-2">
              <h2 className="font-heading text-lg font-semibold">
                No repositories available
              </h2>
              <p className="text-sm text-muted-foreground">
                There are no repositories to show for this GitHub account. If
                you expected to see private repositories, reconnect GitHub and
                grant RepoChat repository access.
              </p>
            </div>
            <Button
              type="button"
              variant="outline"
              disabled={repositoriesQuery.isFetching}
              onClick={() => void repositoriesQuery.refetch()}
            >
              <RefreshCw
                className={`size-4 ${repositoriesQuery.isFetching ? "animate-spin" : ""}`}
                aria-hidden="true"
              />
              {repositoriesQuery.isFetching ? "Refreshing…" : "Refresh repositories"}
            </Button>
          </CardContent>
        </Card>
      ) : (
        <>
          <section aria-label="Search and filter repositories" className="space-y-3">
            <div className="relative max-w-lg">
              <Search
                className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground"
                aria-hidden="true"
              />
              <Input
                type="search"
                value={search}
                onChange={(event) => setSearch(event.target.value)}
                placeholder="Search repositories"
                aria-label="Search repositories by name, description, language, or branch"
                className="h-10 pl-9 pr-9 text-sm appearance-none [&::-webkit-search-cancel-button]:hidden [&::-webkit-search-decoration]:hidden"
              />
              {search && (
                <Button
                  type="button"
                  size="icon-sm"
                  variant="ghost"
                  aria-label="Clear repository search"
                  className="absolute right-1 top-1/2 -translate-y-1/2"
                  onClick={() => setSearch("")}
                >
                  <X className="size-4" />
                </Button>
              )}
            </div>
            <div className="flex flex-wrap gap-2" aria-label="Filter by indexing status">
              {filterOptions.map((option) => (
                <Button
                  key={option.value}
                  type="button"
                  size="sm"
                  variant={statusFilter === option.value ? "secondary" : "outline"}
                  aria-pressed={statusFilter === option.value}
                  onClick={() => setStatusFilter(option.value)}
                >
                  {option.label}
                  <span className="ml-1 text-muted-foreground">{option.count}</span>
                </Button>
              ))}
            </div>
          </section>

          {filteredRepositories.length === 0 ? (
            <Card>
              <CardContent className="flex flex-col items-center gap-3 py-8 text-center">
                <h2 className="font-medium">No matching repositories</h2>
                <p className="text-sm text-muted-foreground">
                  Try a different search or status filter.
                </p>
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  onClick={() => {
                    setSearch("");
                    setStatusFilter("ALL");
                  }}
                >
                  Clear search and filters
                </Button>
              </CardContent>
            </Card>
          ) : (
          <div className="grid gap-3">
          {filteredRepositories.map((repository) => (
            <Card key={repository.id}>
              <CardContent className="flex flex-col gap-4 py-4 sm:flex-row sm:items-center sm:justify-between">
                <div className="min-w-0 space-y-2">
                  <div className="flex flex-wrap items-center gap-2">
                    <FolderGit2
                      className="size-4 shrink-0 text-muted-foreground"
                      aria-hidden="true"
                    />
                    <h2 className="truncate font-medium">
                      {repository.fullName}
                    </h2>
                    <Badge variant="outline">
                      {repository.isPrivate ? "Private" : "Public"}
                    </Badge>
                    <Badge
                      variant={
                        repository.indexStatus === "READY"
                          ? "secondary"
                          : repository.indexStatus === "FAILED"
                            ? "destructive"
                            : "outline"
                      }
                    >
                      {repository.indexStatus === "READY" ? (
                        <CircleCheck className="mr-1 size-3.5" aria-hidden="true" />
                      ) : repository.indexStatus === "INDEXING" ? (
                        <LoaderCircle className="mr-1 size-3.5 animate-spin" aria-hidden="true" />
                      ) : null}
                      {repository.indexStatus === "READY"
                        ? "Ready"
                        : repository.indexStatus === "INDEXING"
                          ? repository.rebuildingIndex
                            ? "Rebuilding"
                            : "Indexing"
                          : repository.indexStatus === "FAILED"
                            ? "Failed"
                            : "Not indexed"}
                    </Badge>
                  </div>
                  {repository.indexStatus !== "READY" && (
                    <p className="text-sm text-muted-foreground">
                      {repository.indexStatus === "INDEXING"
                        ? repository.indexRetryAvailable
                          ? "Indexing has stalled. Retry to rebuild from the current snapshot."
                          : repository.rebuildingIndex
                            ? "Clearing partial chunks and rebuilding the index. Chat will be available when it finishes."
                            : "Indexing is in progress. Chat will be available when it finishes."
                        : repository.indexStatus === "FAILED"
                          ? "Indexing stopped. Retry to rebuild from the current repository snapshot."
                          : "Start indexing to make this repository available for chat."}
                    </p>
                  )}
                  {repository.indexStatus === "READY" && (
                    <p className="text-xs text-muted-foreground">
                      Re-index checks the current commit and reuses the index
                      when the source has not changed.
                    </p>
                  )}
                  <div className="flex flex-wrap items-center gap-x-4 gap-y-2 text-sm text-muted-foreground">
                    {repository.language && (
                      <span className="inline-flex items-center gap-2">
                        <LanguageIcon
                          language={repository.language}
                          size="sm"
                          className="rounded-md shadow-none"
                        />
                        <span>{repository.language}</span>
                      </span>
                    )}
                    {repository.defaultBranch && (
                      <span className="inline-flex items-center gap-1.5">
                        <GitBranch className="size-4" aria-hidden="true" />
                        <span>{repository.defaultBranch}</span>
                      </span>
                    )}
                    {!repository.language && !repository.defaultBranch && (
                      <span>No repository details</span>
                    )}
                  </div>
                  {(repository.indexStatus === "INDEXING" ||
                    repository.indexStatus === "READY" ||
                    repository.indexStatus === "FAILED") && (
                    <IndexingProgress repository={repository} />
                  )}
                  {repository.description && (
                    <p className="line-clamp-2 text-sm text-muted-foreground">
                      {repository.description}
                    </p>
                  )}
                  {repository.indexStatus === "FAILED" && (
                    <div className="space-y-1">
                      <p className="text-sm text-destructive" role="alert">
                        Indexing failed:{" "}
                        {repository.errorMessage ??
                          "No failure details were provided. Please retry indexing."}
                      </p>
                      <p className="text-xs text-muted-foreground">
                        Retry removes partial chunks and rebuilds from scratch;
                        completed files are not resumed.
                      </p>
                    </div>
                  )}
                  {repository.indexedAt && (
                    <div className="space-y-1 text-xs text-muted-foreground">
                      <p>
                        Last indexed{" "}
                        <time dateTime={repository.indexedAt}>
                          {new Date(repository.indexedAt)
                            .toISOString()
                            .replace("T", " ")
                            .replace(/\.\d{3}Z$/, " UTC")}
                        </time>
                      </p>
                      {repository.indexedCommitSha && (
                        <p>
                          Indexed commit{" "}
                          {repository.htmlUrl ? (
                            <a
                              className="font-mono underline underline-offset-2"
                              href={`${repository.htmlUrl.replace(/\/$/, "")}/commit/${encodeURIComponent(repository.indexedCommitSha)}`}
                              target="_blank"
                              rel="noreferrer"
                            >
                              {repository.indexedCommitSha.slice(0, 7)}
                            </a>
                          ) : (
                            <code>{repository.indexedCommitSha.slice(0, 7)}</code>
                          )}
                        </p>
                      )}
                    </div>
                  )}
                  {repository.indexedCommitSha &&
                    repository.indexStatus !== "INDEXING" && (
                      <RepositoryFreshnessCheck
                        key={`${repository.id}:${repository.indexedCommitSha}`}
                        repository={repository}
                      />
                    )}
                  <CitationFeedbackReview repository={repository} />
                  {repository.htmlUrl && (
                    <a
                      className="inline-flex items-center gap-1 text-sm underline underline-offset-4"
                      href={repository.htmlUrl}
                      target="_blank"
                      rel="noreferrer"
                    >
                      View on GitHub <ExternalLink className="size-3" />
                    </a>
                  )}
                </div>
                <div className="flex shrink-0 flex-wrap gap-2">
                  {repository.indexStatus === "READY" && (
                    <Button render={<Link href={`/chat/${repository.id}`} />}>
                      Open chat
                    </Button>
                  )}
                  <Button
                    variant={repository.indexStatus === "READY" ? "outline" : "default"}
                    disabled={
                      indexMutation.isPending ||
                      (repository.indexStatus === "INDEXING" &&
                        !repository.indexRetryAvailable) ||
                      (repository.indexStatus === "FAILED" &&
                        !repository.indexRetryAvailable)
                    }
                    onClick={() => indexMutation.mutate(repository.id)}
                  >
                    {repository.indexStatus === "INDEXING"
                      ? repository.indexRetryAvailable
                        ? "Retry (rebuild)"
                        : repository.rebuildingIndex
                          ? "Rebuilding…"
                          : "Indexing…"
                      : repository.indexStatus === "FAILED"
                        ? "Retry indexing"
                      : repository.indexStatus === "READY"
                        ? "Re-index"
                        : "Index repository"}
                  </Button>
                </div>
              </CardContent>
            </Card>
          ))}
          </div>
          )}
        </>
      )}
    </div>
  );
}

function RepositoryFreshnessCheck({
  repository,
}: {
  repository: Repository;
}) {
  const freshnessMutation = useMutation({
    mutationFn: () => api.checkRepoFreshness(repository.id),
  });
  const freshness = freshnessMutation.data;

  return (
    <div className="space-y-1">
      <Button
        type="button"
        size="sm"
        variant="outline"
        disabled={freshnessMutation.isPending}
        onClick={() => freshnessMutation.mutate()}
      >
        {freshnessMutation.isPending
          ? "Checking freshness…"
          : freshnessMutation.isError
            ? "Try freshness check again"
            : freshness
              ? "Check again"
              : "Check freshness"}
      </Button>
      {freshness && (
        <p
          className="break-words text-xs text-muted-foreground"
          role="status"
        >
          {freshness.upToDate
            ? `Default branch matches indexed commit ${freshness.indexedCommitSha.slice(0, 7)}.`
            : `Repository changed since indexing. Answers reflect ${freshness.indexedCommitSha.slice(0, 7)}; the current branch is at ${freshness.currentCommitSha.slice(0, 7)}. Re-index to refresh.`}
          {" Checked "}
          {formatDistanceStrict(
            new Date(freshness.checkedAt),
            new Date(),
            { addSuffix: true },
          )}
          .
          {!freshness.upToDate && repository.htmlUrl && (
            <>
              {" "}
              <a
                className="underline underline-offset-2"
                href={`${repository.htmlUrl.replace(/\/$/, "")}/commit/${encodeURIComponent(freshness.currentCommitSha)}`}
                target="_blank"
                rel="noreferrer"
              >
                View current commit
              </a>
            </>
          )}
        </p>
      )}
      {freshnessMutation.isError && (
        <p className="text-xs text-destructive" role="alert">
          Could not check repository freshness:{" "}
          {freshnessMutation.error.message}
        </p>
      )}
    </div>
  );
}

function CitationFeedbackReview({ repository }: { repository: Repository }) {
  const [isOpen, setIsOpen] = useState(false);
  const feedbackQuery = useQuery({
    queryKey: queryKeys.chat.citationFeedback(repository.id),
    queryFn: () => api.listCitationFeedback(repository.id),
    enabled: isOpen,
    retry: false,
  });
  const feedback = feedbackQuery.data ?? [];
  const countsByPath = new Map<string, number>();
  feedback.forEach(({ filePath }) =>
    countsByPath.set(filePath, (countsByPath.get(filePath) ?? 0) + 1),
  );

  return (
    <details
      className="rounded-md border px-3 py-2"
      onToggle={(event) => setIsOpen(event.currentTarget.open)}
    >
      <summary className="cursor-pointer text-sm font-medium">
        Review flagged citations
        {feedbackQuery.data && ` (${feedbackQuery.data.length})`}
      </summary>
      {isOpen && (
        <div className="mt-3 space-y-3">
          <p className="text-xs text-muted-foreground">
            Latest flags from up to 200 recent answers. This review is
            read-only and does not change repository data.
          </p>
          {feedbackQuery.isPending ? (
            <p className="text-sm text-muted-foreground" role="status">
              Loading citation feedback…
            </p>
          ) : feedbackQuery.isError ? (
            <div className="flex flex-wrap items-center justify-between gap-2">
              <p className="text-sm text-destructive" role="alert">
                Could not load citation feedback: {feedbackQuery.error.message}
              </p>
              <Button
                type="button"
                size="sm"
                variant="outline"
                onClick={() => void feedbackQuery.refetch()}
              >
                Try again
              </Button>
            </div>
          ) : feedback.length === 0 ? (
            <p className="text-sm text-muted-foreground">
              No flagged citations were found in the recent answers.
            </p>
          ) : (
            <ul className="max-h-80 space-y-3 overflow-y-auto">
              {feedback.map((item, index) => (
                <CitationFeedbackItem
                  key={`${item.filePath}-${item.flaggedAt}-${index}`}
                  item={item}
                  repository={repository}
                  repeatCount={countsByPath.get(item.filePath) ?? 1}
                />
              ))}
            </ul>
          )}
        </div>
      )}
    </details>
  );
}

function CitationFeedbackItem({
  item,
  repository,
  repeatCount,
}: {
  item: CitationFeedback;
  repository: Repository;
  repeatCount: number;
}) {
  const href = getCitationUrl(repository, item);
  const lineRange = item.startLine
    ? `:${item.startLine}${item.endLine && item.endLine !== item.startLine ? `-${item.endLine}` : ""}`
    : "";

  return (
    <li className="space-y-1 border-t pt-2 text-sm">
      <p className="break-all font-mono">
        {item.filePath}
        {lineRange}
      </p>
      <p className="text-xs text-muted-foreground">
        {repeatCount > 1
          ? `Flagged ${repeatCount} times among recent answers`
          : "Flagged once among recent answers"}
        {" · "}
        {formatDistanceStrict(new Date(item.flaggedAt), new Date(), {
          addSuffix: true,
        })}
      </p>
      {item.answerExcerpt && (
        <p className="break-words text-xs text-muted-foreground">
          “{item.answerExcerpt}”
        </p>
      )}
      {href && (
        <a
          className="inline-flex items-center gap-1 text-xs underline underline-offset-4"
          href={href}
          target="_blank"
          rel="noreferrer"
        >
          Review at indexed commit <ExternalLink className="size-3" />
        </a>
      )}
    </li>
  );
}

function IndexingProgress({ repository }: { repository: Repository }) {
  const isComplete = repository.indexStatus === "READY";
  const isIndexing = repository.indexStatus === "INDEXING";
  const isFailed = repository.indexStatus === "FAILED";
  const [now, setNow] = useState<number | null>(null);
  useEffect(() => {
    const updateTime = () => setNow(Date.now());
    updateTime();
    if (!isIndexing) {
      return;
    }
    const timer = window.setInterval(updateTime, 1000);
    return () => window.clearInterval(timer);
  }, [isIndexing]);

  const filesTotal = repository.filesTotal;
  const filesProcessed = Math.max(
    0,
    Math.min(repository.filesProcessed, filesTotal),
  );
  const startedAt = repository.indexStartedAt
    ? Date.parse(repository.indexStartedAt)
    : null;
  const updatedAt = repository.indexProgressUpdatedAt
    ? Date.parse(repository.indexProgressUpdatedAt)
    : null;
  const isChecking =
    isIndexing &&
    (startedAt === null || updatedAt === null || updatedAt <= startedAt);
  const stageText = isChecking
    ? "Checking repository changes"
    : isFailed
      ? "Indexing stopped"
      : isComplete
        ? "Index ready"
        : repository.rebuildingIndex
          ? "Rebuilding index"
          : "Indexing files";
  const percentage =
    isComplete
      ? 100
      : !isChecking && filesTotal > 0
        ? Math.round((filesProcessed / filesTotal) * 100)
        : null;
  const progressText = isChecking
    ? "Checking repository changes…"
    : isComplete
      ? `Indexed ${filesProcessed} of ${filesTotal} files · ${repository.chunkCount} code chunks`
      : isFailed
        ? `Stopped after ${filesProcessed} of ${filesTotal} files · ${repository.chunkCount} chunks created`
        : percentage === null
          ? `Finding repository files… · ${repository.chunkCount} chunks processed`
          : `${filesProcessed} of ${filesTotal} files · ${repository.chunkCount} chunks processed`;
  const elapsedEnd = isIndexing ? now : updatedAt;
  const elapsed =
    startedAt !== null &&
    elapsedEnd !== null &&
    Number.isFinite(startedAt) &&
    Number.isFinite(elapsedEnd)
      ? Math.max(0, Math.floor((elapsedEnd - startedAt) / 1000))
      : null;
  const elapsedText =
    elapsed === null
      ? null
      : elapsed >= 3600
        ? `${Math.floor(elapsed / 3600)}h ${Math.floor((elapsed % 3600) / 60)}m`
        : elapsed >= 60
          ? `${Math.floor(elapsed / 60)}m ${elapsed % 60}s`
          : `${elapsed}s`;
  const lastUpdateText =
    now !== null &&
    updatedAt !== null &&
    Number.isFinite(updatedAt)
      ? formatDistanceStrict(new Date(updatedAt), new Date(now), {
          addSuffix: true,
        })
      : null;

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1 text-xs">
        <span className="font-medium text-foreground">{stageText}</span>
        <span className="text-muted-foreground">
          {percentage !== null ? `${percentage}%` : progressText}
        </span>
      </div>
      <div
        className="h-2 w-full overflow-hidden rounded-full bg-muted"
        role="progressbar"
        aria-label="Repository indexing progress"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={percentage ?? undefined}
        aria-valuetext={progressText}
      >
        <div
          className={`h-full rounded-full ${
            isFailed ? "bg-destructive" : "bg-primary"
          } transition-[width] duration-300 ease-out ${
            percentage === null ? "w-1/3 animate-pulse" : ""
          }`}
          style={percentage === null ? undefined : { width: `${percentage}%` }}
        />
      </div>
      <p className="text-xs text-muted-foreground">{progressText}</p>
      {(elapsedText || lastUpdateText || isIndexing) && (
        <div className="flex flex-wrap gap-x-3 text-xs text-muted-foreground">
          {elapsedText && <span>Elapsed {elapsedText}</span>}
          {isChecking ? (
            <span>Waiting for the first progress update</span>
          ) : lastUpdateText ? (
            <span>Last progress update {lastUpdateText}</span>
          ) : isIndexing ? (
            <span>Waiting for the first progress update</span>
          ) : null}
        </div>
      )}
    </div>
  );
}

export default function DashboardPage() {
  return (
    <RequireAuth>
      <AppShell
        title="Repositories"
        description="Choose a GitHub repository to index and chat with."
        actions={
          <RefreshButton />
        }
      >
        <RepositoryList />
      </AppShell>
    </RequireAuth>
  );
}

function RefreshButton() {
  const queryClient = useQueryClient();
  const isFetching = useIsFetching({
    queryKey: queryKeys.repos.list(),
  }) > 0;

  return (
    <Button
      variant="outline"
      size="sm"
      disabled={isFetching}
      onClick={() =>
        queryClient.invalidateQueries({ queryKey: queryKeys.repos.list() })
      }
    >
      <RefreshCw className="size-4" />
      Refresh
    </Button>
  );
}
