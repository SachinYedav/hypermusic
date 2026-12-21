"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { ArrowUpRight, Download, Headphones } from "lucide-react";
import { CopyButton } from "./CopyButton";

const TYPE_LABELS = new Map([
  ["track", "track"],
  ["album", "album"],
  ["playlist", "playlist"],
  ["artist", "artist"],
  ["podcast", "podcast"],
  ["episode", "podcast episode"],
  ["user_profile", "creator profile"],
]);

export function OpenInAppCard({ siteOrigin }: { siteOrigin: string }) {
  const searchParams = useSearchParams();

  const rawType = searchParams.get("type")?.trim().toLowerCase() ?? "";
  const id = searchParams.get("id")?.trim() ?? "";
  const label = TYPE_LABELS.get(rawType);
  const isPlayable = rawType === "track" || rawType === "episode";
  const hasValidTarget =
    Boolean(label) &&
    /^[A-Za-z0-9_-]{1,256}$/.test(id) &&
    (!isPlayable || id.length === 11) &&
    searchParams.getAll("type").length === 1 &&
    searchParams.getAll("id").length === 1;

  const shareUrl = hasValidTarget ? new URL("/open", siteOrigin) : null;
  shareUrl?.searchParams.set("type", rawType);
  shareUrl?.searchParams.set("id", id);
  const downloadUrl = new URL("/download", siteOrigin);
  const openAppHref = shareUrl
    ? `intent://${shareUrl.host}${shareUrl.pathname}${shareUrl.search}#Intent;scheme=https;package=com.hypermusic;S.browser_fallback_url=${encodeURIComponent(downloadUrl.href)};end`
    : null;
  const listenHref =
    hasValidTarget && isPlayable ? `https://music.youtube.com/watch?v=${id}` : null;

  return (
    <section className="mx-auto w-full max-w-2xl overflow-hidden rounded-4xl border border-zinc-200/90 bg-white p-7 shadow-xs sm:p-10">
      <div className="inline-flex size-12 items-center justify-center rounded-2xl border border-zinc-200 bg-zinc-50 text-zinc-900">
        <Headphones aria-hidden="true" className="size-5" />
      </div>

      <p className="mt-6 text-xs font-medium text-zinc-500">HyperMusic for Android</p>
      <h1 className="mt-2 text-2xl font-semibold tracking-[-0.03em] text-zinc-900 sm:text-3xl">
        {hasValidTarget
          ? `Open this ${label} in HyperMusic`
          : "Listen on HyperMusic"}
      </h1>
      <p className="mt-3 text-sm leading-relaxed text-zinc-600 sm:text-base">
        {hasValidTarget
          ? "If HyperMusic is installed on your Android device, open the link directly in the app. Otherwise, download the app and tap this link again after installing."
          : "This share link is incomplete or invalid. Ask the sender to share it again."}
      </p>

      <div className="mt-7 flex flex-wrap items-center gap-3">
        {openAppHref && (
          <a
            href={openAppHref}
            className="inline-flex min-h-11 items-center gap-2 rounded-full bg-zinc-900 px-6 text-sm font-medium text-white transition-colors hover:bg-zinc-800"
          >
            Open in HyperMusic
            <ArrowUpRight aria-hidden="true" className="size-4" />
          </a>
        )}
        <Link
          href="/download"
          className={`inline-flex min-h-11 items-center gap-2 rounded-full px-6 text-sm font-medium transition-colors ${
            openAppHref
              ? "border border-zinc-300 bg-white text-zinc-900 hover:bg-zinc-100"
              : "bg-zinc-900 text-white hover:bg-zinc-800"
          }`}
        >
          <Download aria-hidden="true" className="size-4" />
          Download APK
        </Link>
        {listenHref && (
          <a
            href={listenHref}
            className="inline-flex min-h-11 items-center gap-1.5 rounded-full border border-zinc-300 bg-white px-5 text-sm font-medium text-zinc-900 transition-colors hover:bg-zinc-100"
          >
            Listen on YouTube Music
            <ArrowUpRight aria-hidden="true" className="size-3.5" />
          </a>
        )}
        {shareUrl && (
          <CopyButton text={shareUrl.href} label="Copy link" copiedLabel="Link copied" />
        )}
      </div>

      {hasValidTarget && (
        <p className="mt-6 border-t border-zinc-200 pt-4 text-xs text-zinc-500">
          Just installed the app? Tap <span className="font-medium text-zinc-900">Open in HyperMusic</span> or reopen the original link.
        </p>
      )}
    </section>
  );
}
