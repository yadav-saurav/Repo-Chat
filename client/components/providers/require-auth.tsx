"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";

import { useCurrentUser } from "@/hooks/use-auth";
import { Spinner } from "@/components/ui/spinner";
import { ApiError } from "@/lib/api";

export function RequireAuth({ children }: { children: React.ReactNode }) {
  const { data: user, isLoading, isError, error } = useCurrentUser();
  const router = useRouter();

  useEffect(() => {
    if (!isLoading && !user) {
      const needsSessionNotice =
        isError && !(error instanceof ApiError && error.status === 401);
      router.replace(needsSessionNotice ? "/login?error=session_check" : "/login");
    }
  }, [isLoading, user, isError, error, router]);

  if (isLoading) {
    return (
      <div className="flex min-h-svh items-center justify-center">
        <div className="flex flex-col items-center gap-3 text-muted-foreground">
          <Spinner className="size-6" />
          <p className="text-sm">Loading your workspace…</p>
        </div>
      </div>
    );
  }

  if (isError || !user) {
    return null;
  }

  return <>{children}</>;
}