import Link from "next/link";

import { BrandMark } from "@/components/layout/app-shell";
import { buttonVariants } from "@/components/ui/button";
import { cn } from "@/lib/utils";

export default function PrivacyPage() {
  return (
    <div className="min-h-svh">
      <header className="mx-auto flex h-14 w-full max-w-4xl items-center justify-between px-4">
        <Link href="/" aria-label="RepoChat home">
          <BrandMark />
        </Link>
        <Link
          href="/"
          className={cn(buttonVariants({ variant: "ghost", size: "sm" }))}
        >
          Back to home
        </Link>
      </header>
      <main className="mx-auto max-w-3xl space-y-8 px-4 py-10 md:py-16">
        <div className="space-y-3">
          <p className="text-sm font-medium text-primary">Privacy</p>
          <h1 className="font-heading text-3xl font-semibold tracking-tight sm:text-4xl">
            What RepoChat handles
          </h1>
          <p className="text-muted-foreground">
            This page describes the data used by the current RepoChat application.
          </p>
        </div>

        <section className="space-y-3">
          <h2 className="font-heading text-xl font-semibold">GitHub account</h2>
          <p className="text-sm leading-relaxed text-muted-foreground">
            When you connect GitHub, RepoChat stores your GitHub account ID,
            username, display name, avatar URL, and authorization scopes. It
            stores the OAuth access token encrypted so it can list and read
            repositories you have access to.
          </p>
        </section>

        <section className="space-y-3">
          <h2 className="font-heading text-xl font-semibold">Repository index</h2>
          <p className="text-sm leading-relaxed text-muted-foreground">
            RepoChat stores metadata for repositories it lists and creates an
            index for repositories you choose. The index contains supported
            source, documentation, and configuration file chunks and their
            search embeddings. Files larger than 100 KB and common dependency
            or build folders are skipped.
          </p>
        </section>

        <section className="space-y-3">
          <h2 className="font-heading text-xl font-semibold">Chats and AI processing</h2>
          <p className="text-sm leading-relaxed text-muted-foreground">
            Chat messages and source citations are saved so they can appear in
            your conversation history. To answer a question, RepoChat sends the
            question and relevant indexed code to the AI provider configured for
            the service.
          </p>
        </section>

        <section className="space-y-3">
          <h2 className="font-heading text-xl font-semibold">Disconnecting and removal</h2>
          <p className="text-sm leading-relaxed text-muted-foreground">
            Sign out in RepoChat settings, then revoke RepoChat under GitHub&apos;s{" "}
            <a
              className="underline underline-offset-4 hover:text-foreground"
              href="https://github.com/settings/applications"
              target="_blank"
              rel="noreferrer"
            >
              authorized applications
            </a>. Revoking access prevents future GitHub API requests but does
            not delete repository indexes or chat history already stored by
            RepoChat. This version does not provide a self-service data deletion
            control. For help, open a{" "}
            <a
              className="underline underline-offset-4 hover:text-foreground"
              href="https://github.com/Devesh-Yadav-cuj/Repochat/issues"
              target="_blank"
              rel="noreferrer"
            >
              GitHub issue
            </a>; do not include credentials, private code, or other sensitive
            information in a public issue.
          </p>
        </section>
      </main>
    </div>
  );
}
