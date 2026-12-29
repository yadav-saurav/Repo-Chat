"use client";

import Link from "next/link";
import { useQuery } from "@tanstack/react-query";
import { CircleCheck, FolderGit2, LoaderCircle } from "lucide-react";

import { AppShell } from "@/components/layout/app-shell";
import { RequireAuth } from "@/components/providers/require-auth";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { api } from "@/lib/api";
import { queryKeys } from "@/lib/query-keys";

function OverviewContent() {
  const repositoriesQuery = useQuery({
    queryKey: queryKeys.repos.list(),
    queryFn: () => api.listRepos(true),
    retry: false,
  });
  const repositories = repositoriesQuery.data ?? [];
  const indexedCount = repositories.filter(
    (repository) => repository.indexStatus === "READY",
  ).length;
  const indexingCount = repositories.filter(
    (repository) => repository.indexStatus === "INDEXING",
  ).length;
  const readyRepository = repositories.find(
    (repository) => repository.indexStatus === "READY",
  );

  return (
    <div className="space-y-6 p-4 md:p-6">
      {repositoriesQuery.isError && (
        <div
          className="flex flex-wrap items-center justify-between gap-3 rounded-md border border-destructive/40 bg-destructive/5 p-3 text-sm text-destructive"
          role="alert"
        >
          <p>
            Could not load repository overview: {repositoriesQuery.error.message}
          </p>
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

      {repositoriesQuery.isPending ? (
        <p className="text-sm text-muted-foreground" role="status">
          Loading your workspace…
        </p>
      ) : (
        <>
          <div className="grid gap-3 sm:grid-cols-3">
            <Card>
              <CardHeader>
                <CardTitle className="flex items-center gap-2">
                  <FolderGit2 className="size-4 text-muted-foreground" aria-hidden="true" />
                  Total repositories
                </CardTitle>
              </CardHeader>
              <CardContent className="text-2xl font-semibold">
                {repositories.length}
              </CardContent>
            </Card>
            <Card>
              <CardHeader>
                <CardTitle className="flex items-center gap-2">
                  <CircleCheck className="size-4 text-emerald-600" aria-hidden="true" />
                  Indexed
                </CardTitle>
              </CardHeader>
              <CardContent className="text-2xl font-semibold">
                {indexedCount}
              </CardContent>
            </Card>
            <Card>
              <CardHeader>
                <CardTitle className="flex items-center gap-2">
                  <LoaderCircle className="size-4 animate-spin text-primary" aria-hidden="true" />
                  Indexing
                </CardTitle>
              </CardHeader>
              <CardContent className="text-2xl font-semibold">
                {indexingCount}
              </CardContent>
            </Card>
          </div>

          <Card className="border-primary/25 bg-primary/5">
            <CardContent className="flex flex-col items-start justify-between gap-4 py-5 sm:flex-row sm:items-center">
              <div className="space-y-1">
                <h2 className="font-heading text-base font-semibold">
                  {readyRepository
                    ? "Your code is ready to explore"
                    : "Start with a repository"}
                </h2>
                <p className="text-sm text-muted-foreground">
                  {readyRepository
                    ? `Continue your conversation with ${readyRepository.fullName}.`
                    : "Choose a GitHub repository and index it to start asking questions about your code."}
                </p>
              </div>
              <Button
                size="lg"
                render={
                  <Link
                    href={
                      readyRepository
                        ? `/chat/${readyRepository.id}`
                        : "/dashboard"
                    }
                  />
                }
              >
                {readyRepository ? "Continue chatting" : "Index a repository"}
              </Button>
            </CardContent>
          </Card>

          <section className="space-y-3">
            <div>
              <h2 className="font-heading text-lg font-medium">
                Recently updated repositories
              </h2>
              <p className="text-sm text-muted-foreground">
                Select a repository from the list to start indexing it.
              </p>
            </div>
            {repositories.length === 0 ? (
              <p className="text-sm text-muted-foreground">
                No repositories are available yet.
              </p>
            ) : (
              <ul className="divide-y rounded-md border">
                {repositories.slice(0, 5).map((repository) => (
                  <li
                    className="flex items-center justify-between gap-4 p-3"
                    key={repository.id}
                  >
                    <a
                      className="truncate font-medium underline-offset-4 hover:underline"
                      href={repository.htmlUrl ?? undefined}
                      target="_blank"
                      rel="noreferrer"
                    >
                      <FolderGit2
                        className="mr-2 inline size-4 shrink-0 text-muted-foreground"
                        aria-hidden="true"
                      />
                      {repository.fullName}
                    </a>
                    <span className="inline-flex shrink-0 items-center gap-1.5 text-xs text-muted-foreground">
                      {repository.indexStatus === "READY" ? (
                        <CircleCheck className="size-3.5 text-emerald-600" aria-hidden="true" />
                      ) : repository.indexStatus === "INDEXING" ? (
                        <LoaderCircle className="size-3.5 animate-spin text-primary" aria-hidden="true" />
                      ) : (
                        <FolderGit2 className="size-3.5" aria-hidden="true" />
                      )}
                      {repository.indexStatus === "READY"
                        ? "Indexed"
                        : repository.indexStatus === "INDEXING"
                          ? "Indexing"
                          : repository.indexStatus === "FAILED"
                            ? "Failed"
                            : "Not indexed"}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </section>

        </>
      )}
    </div>
  );
}

export default function OverviewPage() {
  return (
    <RequireAuth>
      <AppShell
        title="Overview"
        description="A summary of your connected GitHub repositories."
      >
        <OverviewContent />
      </AppShell>
    </RequireAuth>
  );
}
