"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useState } from "react";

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
  const [copyStatus, setCopyStatus] = useState("");

  const rawType = searchParams.get("type")?.trim().toLowerCase() ?? "";
  const id = searchParams.get("id")?.trim() ?? "";
  const label = TYPE_LABELS.get(rawType);
  const isPlayable = rawType === "track" || rawType === "episode";
  const hasValidTarget = Boolean(label) && /^[A-Za-z0-9_-]{1,256}$/.test(id) &&
    (!isPlayable || id.length === 11) &&
    searchParams.getAll("type").length === 1 && searchParams.getAll("id").length === 1;

  const shareUrl = hasValidTarget ? new URL("/open", siteOrigin) : null;
  shareUrl?.searchParams.set("type", rawType);
  shareUrl?.searchParams.set("id", id);
  const downloadUrl = new URL("/download", siteOrigin);
  const openAppHref = shareUrl
    ? `intent://${shareUrl.host}${shareUrl.pathname}${shareUrl.search}#Intent;scheme=https;package=com.hypermusic;S.browser_fallback_url=${encodeURIComponent(downloadUrl.href)};end`
    : null;
  const listenHref = hasValidTarget && isPlayable ? `https://music.youtube.com/watch?v=${id}` : null;

  async function handleCopy() {
    if (!shareUrl) return;
    try {
      await navigator.clipboard.writeText(shareUrl.href);
      setCopyStatus("Link copied");
    } catch {
      setCopyStatus("Copy the link from your browser’s address bar.");
    }
  }

  return (
    <section className="panel max-w-2xl p-6 sm:p-8">
      <p className="text-sm font-medium text-metadata">HyperMusic for Android</p>
      <h1 className="mt-2 text-2xl font-semibold tracking-tight text-ink sm:text-3xl">
        {hasValidTarget
          ? `Open this ${label} in HyperMusic`
          : "Listen on HyperMusic"}
      </h1>
      <p className="mt-3 text-base leading-relaxed text-muted">
        {hasValidTarget
          ? "If HyperMusic is installed on your Android device, open the link directly in the app. Otherwise, download the APK and tap this link again after installing."
          : "This share link is incomplete or invalid. Ask the sender to share it again."}
      </p>

      <div className="mt-6 flex flex-wrap gap-3">
        <Link href="/download" className="button button-primary">
          Download HyperMusic
        </Link>
        {openAppHref && (
          <a href={openAppHref} className="button button-secondary">
            Open in HyperMusic
          </a>
        )}
        {listenHref && (
          <a href={listenHref} className="button button-secondary">
            Listen on YouTube Music
          </a>
        )}
        {shareUrl && (
          <button type="button" onClick={handleCopy} className="button button-secondary">
            Copy link
          </button>
        )}
      </div>
      <p className="mt-2 text-sm text-metadata empty:hidden" role="status">{copyStatus}</p>

      {hasValidTarget && (
        <p className="mt-5 text-sm text-metadata">
          Installed the APK just now? Tap{" "}
          <span className="font-medium text-ink">Open in HyperMusic</span> or
          reopen the original link.
        </p>
      )}
    </section>
  );
}
