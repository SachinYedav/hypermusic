import Link from "next/link";
import { ArrowUpRight } from "lucide-react";
import type { ReleaseData } from "@/types/release";
import { ApkDownloadLink, ReleaseBadge, ReleaseMetadata } from "./ReleaseSummary";
import { ReleaseEmptyState } from "./ReleaseEmptyState";

export function ProductVersionsTable({ releases }: { releases: ReleaseData[] }) {
  if (!releases.length) return <ReleaseEmptyState />;

  return (
    <div className="space-y-3">
      {releases.map((release) => (
        <article
          id={`v${release.version}`}
          key={release.version}
          className="scroll-mt-24 flex flex-col justify-between gap-4 rounded-3xl border border-zinc-200/90 bg-white p-5 shadow-xs transition-colors hover:border-zinc-300 sm:flex-row sm:items-center sm:gap-5 sm:p-7"
        >
          <div className="min-w-0 max-w-2xl">
            <div className="flex flex-wrap items-center gap-2.5">
              <h2 className="font-mono text-xl font-semibold tracking-tight text-zinc-900 tabular-nums">
                v{release.version}
              </h2>
              <ReleaseBadge release={release} />
            </div>
            <p className="mt-2.5 text-sm leading-relaxed text-zinc-600">{release.summary}</p>
            <ReleaseMetadata release={release} />
          </div>

          <div className="flex shrink-0 flex-wrap items-center gap-3">
            <Link
              href={`/changelog#v${release.version}`}
              aria-label={`Release notes for HyperMusic ${release.version}`}
              className="inline-flex min-h-11 items-center gap-1 rounded-full px-4 text-sm font-medium text-zinc-700 transition-colors hover:bg-zinc-200/70 hover:text-zinc-900"
            >
              Release notes
              <ArrowUpRight aria-hidden="true" className="size-4" />
            </Link>
            <ApkDownloadLink release={release} secondary />
          </div>
        </article>
      ))}
    </div>
  );
}
