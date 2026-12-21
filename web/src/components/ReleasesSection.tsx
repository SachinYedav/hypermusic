import Link from "next/link";
import { ArrowUpRight, Download } from "lucide-react";
import { latestRelease, releaseDate } from "@/lib/release";
import { repository } from "@/lib/site";
import { releaseLabel } from "./ReleaseSummary";

export function ReleasesSection() {
  return (
    <section
      id="releases"
      aria-labelledby="releases-cta-heading"
      className="bg-[#f7f7f8] py-12 sm:py-20"
    >
      <div className="mx-auto w-full max-w-7xl px-4 sm:px-6 lg:px-8">
        <div className="flex flex-col justify-between gap-6 rounded-[1.75rem] border border-zinc-200/90 bg-white p-6 shadow-xs sm:rounded-4xl sm:p-10 lg:flex-row lg:items-center lg:gap-10 lg:p-12">
          <div className="max-w-xl">
            <p className="text-xs font-medium text-zinc-500">
              {latestRelease
                ? `${releaseLabel(latestRelease)} · v${latestRelease.version} · ${releaseDate(latestRelease.date)}`
                : "Android releases"}
            </p>
            <h2
              id="releases-cta-heading"
              className="mt-2.5 text-[clamp(1.75rem,3.2vw,2.5rem)] font-semibold leading-[1.08] tracking-[-0.035em] text-zinc-900"
            >
              {latestRelease
                ? "Get HyperMusic for Android."
                : "The first release is on its way."}
            </h2>
            <p className="mt-3 text-sm leading-relaxed text-zinc-600 sm:text-base">
              {latestRelease
                ? "Download the latest signed APK directly or browse previous versions."
                : "Published builds will appear on the Releases page."}
            </p>
          </div>

          <div className="flex flex-col items-stretch gap-3 sm:flex-row sm:items-center lg:shrink-0">
            <Link
              href="/download"
              className="inline-flex min-h-11 items-center justify-center gap-2 rounded-full bg-zinc-900 px-6 text-sm font-medium text-white transition-colors hover:bg-zinc-800 active:scale-[0.98]"
            >
              <Download aria-hidden="true" className="size-4" />
              Download for Android
            </Link>
            <a
              href={`${repository}/releases`}
              className="inline-flex min-h-11 items-center justify-center gap-1.5 rounded-full border border-zinc-300 bg-white px-6 text-sm font-medium text-zinc-900 transition-colors hover:bg-zinc-100 active:scale-[0.98]"
            >
              Releases on GitHub
              <ArrowUpRight aria-hidden="true" className="size-4 text-zinc-500" />
            </a>
          </div>
        </div>
      </div>
    </section>
  );
}
