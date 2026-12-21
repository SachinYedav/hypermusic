"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { ArrowUpRight, ChevronDown } from "lucide-react";
import { releaseDate } from "@/lib/release";
import type { ReleaseData } from "@/types/release";
import { ReleaseEmptyState } from "./ReleaseEmptyState";
import { ReleaseBadge } from "./ReleaseSummary";

const GROUPS = [
  { key: "features", label: "New features", badge: "bg-zinc-900 text-white" },
  { key: "improvements", label: "Improvements", badge: "bg-zinc-200 text-zinc-900" },
  { key: "fixes", label: "Fixes", badge: "bg-zinc-100 text-zinc-700 border border-zinc-200" },
] as const;

export function ProductCatalog({ releases }: { releases: ReleaseData[] }) {
  const [openVersions, setOpenVersions] = useState<string[]>(() =>
    releases[0] ? [releases[0].version] : []
  );

  // Auto-open the release targeted by a URL hash like /changelog#v0.3.0
  useEffect(() => {
    const syncHash = () => {
      const hash = window.location.hash;
      if (!hash.startsWith("#v")) return;
      const version = hash.slice(2);
      if (releases.some((r) => r.version === version)) {
        setOpenVersions((prev) => (prev.includes(version) ? prev : [...prev, version]));
      }
    };
    syncHash();
    window.addEventListener("hashchange", syncHash);
    return () => window.removeEventListener("hashchange", syncHash);
  }, [releases]);

  if (!releases.length) return <ReleaseEmptyState />;

  const toggleVersion = (version: string) => {
    setOpenVersions((prev) =>
      prev.includes(version) ? prev.filter((v) => v !== version) : [...prev, version]
    );
  };

  const allExpanded =
    releases.length > 0 && releases.every((r) => openVersions.includes(r.version));

  const toggleAll = () => {
    if (allExpanded) {
      setOpenVersions([]);
    } else {
      setOpenVersions(releases.map((r) => r.version));
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex justify-end">
        <button
          type="button"
          onClick={toggleAll}
          aria-expanded={allExpanded}
          className="inline-flex min-h-10 w-fit items-center justify-center rounded-full border border-zinc-300 bg-white px-4 text-xs font-medium text-zinc-900 transition-colors hover:bg-zinc-100"
        >
          {allExpanded ? "Collapse all releases" : "Expand all releases"}
        </button>
      </div>

      <div className="space-y-4">
        {releases.map((release) => {
          const isOpen = openVersions.includes(release.version);
          const featureCount = release.details.features?.length ?? 0;
          const improvementCount = release.details.improvements?.length ?? 0;
          const fixCount = release.details.fixes?.length ?? 0;

          return (
            <article
              id={`v${release.version}`}
              key={release.version}
              className="scroll-mt-24 overflow-hidden rounded-3xl border border-zinc-200/90 bg-white shadow-xs transition-colors hover:border-zinc-300"
            >
              <h2 className="m-0">
                <button
                  type="button"
                  aria-expanded={isOpen}
                  onClick={() => toggleVersion(release.version)}
                  className="flex w-full items-start justify-between gap-3 p-5 text-left transition-colors hover:bg-zinc-50/80 sm:gap-4 sm:p-7"
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2.5">
                      <span className="font-mono text-xl font-semibold tracking-tight text-zinc-900 tabular-nums sm:text-2xl">
                        v{release.version}
                      </span>
                      <ReleaseBadge release={release} />
                      <span className="text-xs text-zinc-500">
                        <time dateTime={release.date}>{releaseDate(release.date)}</time>
                      </span>
                    </div>

                    <p className="mt-3 max-w-3xl text-sm leading-relaxed text-zinc-600 sm:text-base">
                      {release.summary}
                    </p>

                    <div className="mt-4 flex flex-wrap items-center gap-2">
                      {featureCount > 0 && (
                        <span className="rounded-full bg-zinc-900 px-2.5 py-0.5 text-xs font-medium text-white">
                          {featureCount} {featureCount === 1 ? "feature" : "features"}
                        </span>
                      )}
                      {improvementCount > 0 && (
                        <span className="rounded-full bg-zinc-200 px-2.5 py-0.5 text-xs font-medium text-zinc-900">
                          {improvementCount} {improvementCount === 1 ? "improvement" : "improvements"}
                        </span>
                      )}
                      {fixCount > 0 && (
                        <span className="rounded-full border border-zinc-200 bg-zinc-100 px-2.5 py-0.5 text-xs font-medium text-zinc-700">
                          {fixCount} {fixCount === 1 ? "fix" : "fixes"}
                        </span>
                      )}
                    </div>
                  </div>

                  <span className="mt-1 flex size-9 shrink-0 items-center justify-center rounded-full border border-zinc-200 bg-zinc-50 text-zinc-600">
                    <ChevronDown
                      aria-hidden="true"
                      className={`size-4 transition-transform duration-200 ${
                        isOpen ? "rotate-180 text-zinc-900" : ""
                      }`}
                    />
                  </span>
                </button>
              </h2>

              <div
                aria-hidden={!isOpen}
                className={`grid transition-[grid-template-rows,opacity] duration-300 ease-out ${
                  isOpen ? "grid-rows-[1fr] opacity-100" : "grid-rows-[0fr] opacity-0"
                }`}
              >
                <div className="overflow-hidden" inert={!isOpen}>
                  <div className="space-y-4 border-t border-zinc-200/90 bg-[#f7f7f8] p-4 sm:p-7">
                    {release.advisory && (
                      <aside
                        aria-label={`Advisory for version ${release.version}`}
                        className="rounded-2xl border border-zinc-300 bg-white p-4"
                      >
                        <p className="text-sm font-semibold text-zinc-900">
                          {release.advisory.title}
                        </p>
                        <p className="mt-1 text-sm leading-relaxed text-zinc-600">
                          {release.advisory.description}
                        </p>
                      </aside>
                    )}

                    {GROUPS.map(({ key, label, badge }) => {
                      const items = release.details[key] ?? [];
                      if (!items.length) return null;

                      return (
                        <details
                          key={key}
                          open={
                            key === "features" ||
                            (featureCount === 0 && key === "improvements") ||
                            (featureCount === 0 && improvementCount === 0)
                          }
                          className="group rounded-2xl border border-zinc-200/90 bg-white"
                        >
                          <summary className="flex min-h-12 cursor-pointer list-none items-center justify-between gap-3 px-5 py-3 text-sm font-medium text-zinc-900 [&::-webkit-details-marker]:hidden">
                            <span className="inline-flex items-center gap-2.5">
                              <span className={`rounded-full px-2.5 py-0.5 text-xs font-medium ${badge}`}>
                                {label}
                              </span>
                              <span className="text-xs text-zinc-500 tabular-nums">
                                {items.length} {items.length === 1 ? "item" : "items"}
                              </span>
                            </span>
                            <ChevronDown
                              aria-hidden="true"
                              className="size-4 text-zinc-400 transition-transform duration-200 group-open:rotate-180 group-open:text-zinc-900"
                            />
                          </summary>

                          <ul className="space-y-2 border-t border-zinc-100 px-5 pb-5 pt-4">
                            {items.map((change, idx) => {
                              const split = change.indexOf(". ");
                              const head = split > 0 ? change.slice(0, split) : "";
                              const rest = split > 0 ? change.slice(split + 2) : change;
                              return (
                                <li
                                  key={idx}
                                  className="flex items-start gap-2.5 text-sm leading-relaxed text-zinc-600"
                                >
                                  <span
                                    aria-hidden="true"
                                    className="mt-2 size-1.5 shrink-0 rounded-full bg-zinc-400"
                                  />
                                  <span>
                                    {head && <strong className="font-semibold text-zinc-900">{head}. </strong>}
                                    {rest}
                                  </span>
                                </li>
                              );
                            })}
                          </ul>
                        </details>
                      );
                    })}

                    <div className="flex flex-wrap items-center justify-between gap-3 pt-2 text-xs text-zinc-500">
                      <span className="tabular-nums">
                        Download size: {(release.apk.bytes / 1_000_000).toFixed(2)} MB
                      </span>
                      <Link
                        href={`/releases#v${release.version}`}
                        className="inline-flex items-center gap-1 font-medium text-zinc-900 transition-colors hover:text-zinc-600"
                      >
                        Download v{release.version}
                        <ArrowUpRight aria-hidden="true" className="size-3.5" />
                      </Link>
                    </div>
                  </div>
                </div>
              </div>
            </article>
          );
        })}
      </div>
    </div>
  );
}
