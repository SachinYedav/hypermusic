import { Download } from "lucide-react";
import type { ReleaseData } from "@/types/release";
import { latestRelease, releaseDate } from "@/lib/release";

export function releaseLabel(release: ReleaseData) {
  if (release.version === latestRelease?.version) {
    return release.channel === "stable" ? "Latest stable" : "Latest preview";
  }
  if (
    release.channel === "preview" &&
    latestRelease?.channel === "stable" &&
    release.versionCode > latestRelease.versionCode
  ) {
    return "Newer preview";
  }
  return release.channel === "stable" ? "Stable" : "Preview";
}

export function ReleaseBadge({ release }: { release: ReleaseData }) {
  const isLatest = release.version === latestRelease?.version;
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-xs font-medium ${
        isLatest
          ? "bg-zinc-900 text-white"
          : "border border-zinc-200 bg-zinc-100 text-zinc-700"
      }`}
    >
      {releaseLabel(release)}
    </span>
  );
}

export function ReleaseMetadata({ release }: { release: ReleaseData }) {
  return (
    <p className="mt-2.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-zinc-500 tabular-nums">
      <time dateTime={release.date}>{releaseDate(release.date)}</time>
      <span aria-hidden="true">·</span>
      <span>{(release.apk.bytes / 1_000_000).toFixed(2)} MB</span>
      <span aria-hidden="true">·</span>
      <span>Android 8.0+</span>
    </p>
  );
}

export function ApkDownloadLink({
  release,
  secondary = false,
  className = "",
}: {
  release: ReleaseData;
  secondary?: boolean;
  className?: string;
}) {
  return (
    <a
      href={release.apk.url}
      className={`inline-flex min-h-11 items-center justify-center gap-2 rounded-full px-5 text-sm font-medium transition-all active:scale-[0.98] ${
        secondary
          ? "border border-zinc-300 bg-white text-zinc-900 hover:bg-zinc-100"
          : "bg-zinc-900 text-white hover:bg-zinc-800"
      } ${className}`}
      aria-label={`Download APK for HyperMusic ${release.version}, ${releaseLabel(release)}, ${(release.apk.bytes / 1_000_000).toFixed(2)} MB`}
    >
      <Download aria-hidden="true" className="size-4" />
      Download APK
    </a>
  );
}
