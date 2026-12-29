import Link from "next/link";
import {
  ArrowRight,
  Bug,
  Check,
  ChevronDown,
  Compass,
  ExternalLink,
  FolderGit2,
  LoaderCircle,
  MessageSquareCode,
  GraduationCap,
} from "lucide-react";

import { GitHubIcon } from "@/components/icons/github-icon";
import { LandingDemo } from "@/components/landing/landing-demo";
import { BrandMark } from "@/components/layout/app-shell";
import { ModeToggle } from "@/components/ui/mode-togler";
import { buttonVariants } from "@/components/ui/button";

import { cn } from "@/lib/utils";
import { getGithubLoginUrl } from "@/lib/api";

export default function HomePage() {
  return (
    <div className="relative min-h-svh overflow-hidden">
      <div className="pointer-events-none absolute inset-0 bg-[radial-gradient(ellipse_at_top,oklch(from_var(--primary)_l_c_h/0.12),transparent_55%)]" />
      <header className="relative z-10 mx-auto flex h-14 w-full max-w-5xl items-center justify-between px-4">
        <BrandMark />
        <div className="flex items-center gap-2">
          <ModeToggle />
          <Link
            href="/login"
            className={cn(buttonVariants({ variant: "ghost", size: "sm" }))}
          >
            Sign in
          </Link>
        </div>
      </header>

      <main className="relative z-10 mx-auto flex w-full max-w-5xl flex-col gap-10 px-4 py-10 sm:gap-12 md:py-16">
        <section className="mx-auto max-w-3xl space-y-5 text-center">
          <div className="space-y-3">
            <h1 className="font-heading text-3xl font-semibold tracking-tight text-balance sm:text-5xl">
              Understand any codebase by asking questions.
            </h1>
            <p className="mx-auto max-w-2xl text-base text-muted-foreground text-balance sm:text-lg">
              Find your way around a repository faster. Ask in plain language
              and get answers grounded in the code, with source citations.
            </p>
          </div>
          <div className="flex flex-wrap items-center justify-center gap-3">
            <a
              href={getGithubLoginUrl()}
              className={cn(
                buttonVariants({ size: "lg" }),
                "inline-flex items-center gap-1.5"
              )}
            >
              <GitHubIcon className="size-4" />
              Continue with GitHub
              <ArrowRight className="size-4" />
            </a>
            <Link
              href="#how-it-works"
              className={cn(buttonVariants({ variant: "outline", size: "lg" }))}
            >
              See how it works
            </Link>
          </div>
          <p className="mx-auto flex max-w-xl items-start justify-center gap-2 text-left text-xs text-muted-foreground sm:text-center">
            <Check className="mt-0.5 size-4 shrink-0 text-primary" aria-hidden="true" />
            RepoChat requests access to list your GitHub repositories. Indexing
            starts only for repositories you choose, and answers cite source files.
          </p>
        </section>

        <LandingDemo />

        <section
          aria-label="Before and after using RepoChat"
          className="grid items-stretch gap-3 rounded-2xl border bg-card/70 p-4 sm:grid-cols-[1fr_auto_1fr] sm:items-center sm:p-6"
        >
          <div className="space-y-1">
            <p className="text-xs font-medium uppercase tracking-wide text-muted-foreground">
              New to a codebase?
            </p>
            <p className="text-sm text-muted-foreground">
              Finding a feature can mean searching folders and tracing files by hand.
            </p>
          </div>
          <ArrowRight className="hidden size-5 text-primary sm:block" aria-hidden="true" />
          <div className="space-y-1 border-t pt-3 sm:border-l sm:border-t-0 sm:pl-5 sm:pt-0">
            <p className="text-xs font-medium uppercase tracking-wide text-primary">
              Ask RepoChat
            </p>
            <p className="text-sm font-medium">
              Ask where a feature lives, then follow citations to the files.
            </p>
          </div>
        </section>

        <section
          id="how-it-works"
          aria-labelledby="how-it-works-title"
          className="scroll-mt-8 space-y-4"
        >
          <div className="mx-auto max-w-xl space-y-2 text-center">
            <h2
              id="how-it-works-title"
              className="font-heading text-2xl font-semibold tracking-tight"
            >
              From GitHub to an answer in four steps
            </h2>
            <p className="text-sm text-muted-foreground">
              Connect GitHub, choose a repository, index it, and start chatting.
            </p>
          </div>
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {[
              {
                title: "Connect GitHub",
                body: "Sign in to list the repositories your GitHub account can access.",
                icon: GitHubIcon,
              },
              {
                title: "Choose a repository",
                body: "Pick the repository you want to understand.",
                icon: FolderGit2,
              },
              {
                title: "Index its code",
                body: "Start indexing and follow file-by-file progress. Larger repositories can take longer.",
                icon: LoaderCircle,
              },
              {
                title: "Open a chat",
                body: "Ask in plain language and follow citations back to the source files.",
                icon: MessageSquareCode,
              },
            ].map((item) => (
              <div
                key={item.title}
                className="rounded-2xl border bg-card/80 p-5 shadow-xs backdrop-blur"
              >
                <div className="mb-4 flex size-10 items-center justify-center rounded-xl bg-muted">
                  <item.icon className="size-5 text-foreground" />
                </div>
                <h2 className="font-medium">{item.title}</h2>
                <p className="mt-1.5 text-sm text-muted-foreground">{item.body}</p>
              </div>
            ))}
          </div>
        </section>

        <section aria-labelledby="use-cases-title" className="space-y-4">
          <div className="mx-auto max-w-xl space-y-2 text-center">
            <h2 id="use-cases-title" className="font-heading text-2xl font-semibold tracking-tight">
              Useful when you need to find your way around
            </h2>
          </div>
          <div className="grid gap-4 md:grid-cols-3">
            {[
              {
                title: "Onboard to a codebase",
                body: "Learn where features live and how the main parts connect.",
                icon: GraduationCap,
              },
              {
                title: "Debug an unfamiliar flow",
                body: "Trace behavior across files and inspect the cited implementation.",
                icon: Bug,
              },
              {
                title: "Explore before you change",
                body: "Find likely entry points and tests before editing code.",
                icon: Compass,
              },
            ].map((item) => (
              <div key={item.title} className="rounded-2xl border bg-card/80 p-5">
                <item.icon className="mb-3 size-5 text-primary" aria-hidden="true" />
                <h3 className="font-medium">{item.title}</h3>
                <p className="mt-1.5 text-sm text-muted-foreground">{item.body}</p>
              </div>
            ))}
          </div>
        </section>

        <section id="faq" aria-labelledby="faq-title" className="mx-auto w-full max-w-3xl scroll-mt-8 space-y-4">
          <div className="space-y-2 text-center">
            <h2 id="faq-title" className="font-heading text-2xl font-semibold tracking-tight">
              Common questions
            </h2>
          </div>
          <div className="divide-y rounded-2xl border bg-card/70 px-4 sm:px-5">
            <details className="group py-4">
              <summary className="flex cursor-pointer list-none items-center justify-between gap-4 font-medium marker:hidden [&::-webkit-details-marker]:hidden">
                What GitHub access does RepoChat request?
                <ChevronDown className="size-4 shrink-0 text-muted-foreground transition-transform group-open:rotate-180" aria-hidden="true" />
              </summary>
              <p className="mt-2 text-sm leading-relaxed text-muted-foreground">
                RepoChat requests permission to read your profile and repositories, including private repositories your account can access. It lists repositories so you can choose which ones to index.
              </p>
            </details>
            <details className="group py-4">
              <summary className="flex cursor-pointer list-none items-center justify-between gap-4 font-medium marker:hidden [&::-webkit-details-marker]:hidden">
                What gets indexed?
                <ChevronDown className="size-4 shrink-0 text-muted-foreground transition-transform group-open:rotate-180" aria-hidden="true" />
              </summary>
              <p className="mt-2 text-sm leading-relaxed text-muted-foreground">
                Supported source code, documentation, and configuration files up to 100 KB each. Common dependency and build folders are skipped. The repository page shows indexing progress.
              </p>
            </details>
            <details className="group py-4">
              <summary className="flex cursor-pointer list-none items-center justify-between gap-4 font-medium marker:hidden [&::-webkit-details-marker]:hidden">
                Are the answers always correct?
                <ChevronDown className="size-4 shrink-0 text-muted-foreground transition-transform group-open:rotate-180" aria-hidden="true" />
              </summary>
              <p className="mt-2 text-sm leading-relaxed text-muted-foreground">
                Answers are generated from relevant indexed code and include citations to help you verify them. They can miss context or make mistakes, so check the cited files before relying on an answer.
              </p>
            </details>
            <details className="group py-4">
              <summary className="flex cursor-pointer list-none items-center justify-between gap-4 font-medium marker:hidden [&::-webkit-details-marker]:hidden">
                How do I disconnect GitHub?
                <ChevronDown className="size-4 shrink-0 text-muted-foreground transition-transform group-open:rotate-180" aria-hidden="true" />
              </summary>
              <p className="mt-2 text-sm leading-relaxed text-muted-foreground">
                Sign out in RepoChat settings, then revoke the app from GitHub&apos;s{" "}
                <a className="underline underline-offset-4 hover:text-foreground" href="https://github.com/settings/applications" target="_blank" rel="noreferrer">authorized applications</a>.
                Revoking access stops future GitHub API access; it does not delete data already stored by RepoChat. See the{" "}
                <Link className="underline underline-offset-4 hover:text-foreground" href="/privacy">privacy page</Link>{" "}
                for data details.
              </p>
            </details>
          </div>
        </section>
      </main>

      <footer className="relative z-10 border-t bg-background/70">
        <div className="mx-auto flex w-full max-w-5xl flex-col gap-3 px-4 py-6 text-sm text-muted-foreground sm:flex-row sm:items-center sm:justify-between">
          <span>RepoChat · Ask your codebase.</span>
          <nav aria-label="Footer" className="flex flex-wrap items-center gap-x-5 gap-y-2">
            <Link className="hover:text-foreground" href="/privacy">Privacy</Link>
            <a className="inline-flex items-center gap-1 hover:text-foreground" href="https://github.com/Devesh-Yadav-cuj/Repochat" target="_blank" rel="noreferrer">
              GitHub <ExternalLink className="size-3" aria-hidden="true" />
            </a>
            <a className="inline-flex items-center gap-1 hover:text-foreground" href="https://github.com/Devesh-Yadav-cuj/Repochat/issues" target="_blank" rel="noreferrer">
              Report an issue <ExternalLink className="size-3" aria-hidden="true" />
            </a>
          </nav>
        </div>
      </footer>
    </div>
  );
}
