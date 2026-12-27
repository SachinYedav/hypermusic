"use client";

import { useRef } from "react";
import Link from "next/link";
import { ArrowLeft, ArrowRight, ArrowUpRight } from "lucide-react";

const highlights = [
  {
    tag: "v0.7",
    title: "Word-Synced Lyrics",
    body: "Words highlight in time with playback when timing is available, staying in sync across seeks, pauses, and speed changes.",
    tone: "bg-zinc-100 text-zinc-950 border-zinc-200",
  },
  {
    tag: "v0.7",
    title: "Custom Mixes",
    body: "Create mixes from artists and songs with variety, discovery, and mood filters, saved to your library and pinnable to Speed Dial.",
    tone: "bg-zinc-950 text-white border-zinc-800",
  },
  {
    tag: "v0.7",
    title: "Explore Tab",
    body: "Browse new releases, podcasts, charts by country, and moods and genres directly from the bottom bar.",
    tone: "bg-zinc-100 text-zinc-950 border-zinc-200",
  },
  {
    tag: "v0.6",
    title: "Speed Dial",
    body: "Pin favorite songs, videos, albums, playlists, artists, and podcasts on Home alongside Quick Mix.",
    tone: "bg-zinc-950 text-white border-zinc-800",
  },
  {
    tag: "v0.6",
    title: "Listening Stats",
    body: "Explore plays, listening time, streaks, daily activity, peak hours, and top lists over any range.",
    tone: "bg-zinc-100 text-zinc-950 border-zinc-200",
  },
  {
    tag: "v0.6",
    title: "Yearly Recaps",
    body: "Story-style annual summaries with track previews, playback controls, and shareable recap cards.",
    tone: "bg-zinc-950 text-white border-zinc-800",
  },
  {
    tag: "v0.6",
    title: "Song Recognition",
    body: "Identify music playing nearby straight from Search, play matches instantly, or save them for later.",
    tone: "bg-zinc-100 text-zinc-950 border-zinc-200",
  },
  {
    tag: "v0.5",
    title: "Playback Speed",
    body: "Adjust music and video from 0.75× to 2×. Podcast playback speeds are remembered automatically.",
    tone: "bg-zinc-950 text-white border-zinc-800",
  },
  {
    tag: "v0.5",
    title: "Search Filters",
    body: "Narrow results cleanly while your previous results remain visible during loading.",
    tone: "bg-zinc-100 text-zinc-950 border-zinc-200",
  },
  {
    tag: "v0.4",
    title: "Shared Links",
    body: "Share tracks, videos, albums, playlists, creators, and podcasts that open directly in HyperMusic.",
    tone: "bg-zinc-950 text-white border-zinc-800",
  },
  {
    tag: "v0.3",
    title: "Audio & Video Switch",
    body: "Toggle between listening and watching on supported tracks and podcast episodes, even offline.",
    tone: "bg-zinc-100 text-zinc-950 border-zinc-200",
  },
  {
    tag: "v0.3",
    title: "Smart Queue & Mixes",
    body: "Keep your added tracks ahead of recommendations and save your queue order into a playlist.",
    tone: "bg-zinc-950 text-white border-zinc-800",
  },
  {
    tag: "v0.2",
    title: "Ringtone Editor",
    body: "Trim and preview up to 40 seconds from supported downloads or phone audio and set as your ringtone.",
    tone: "bg-zinc-100 text-zinc-950 border-zinc-200",
  },
] as const;

export function FeatureHighlightsCarousel() {
  const railRef = useRef<HTMLDivElement>(null);

  const scrollByCard = (direction: -1 | 1) => {
    const rail = railRef.current;
    if (!rail) return;
    const firstCard = rail.querySelector<HTMLElement>("article");
    const gap = Number.parseFloat(window.getComputedStyle(rail).columnGap) || 0;
    const distance = firstCard
      ? firstCard.getBoundingClientRect().width + gap
      : Math.round(rail.clientWidth * 0.72);
    rail.scrollBy({
      left: direction * distance,
      behavior: window.matchMedia("(prefers-reduced-motion: reduce)").matches
        ? "auto"
        : "smooth",
    });
  };

  return (
    <section
      id="highlights"
      aria-labelledby="highlights-heading"
      className="border-y border-zinc-200/90 bg-[#f0f1f3] py-14 sm:py-28"
    >
      <div className="mx-auto w-full max-w-7xl px-4 sm:px-6 lg:px-8">
        <div className="flex flex-col justify-between gap-6 sm:flex-row sm:items-end">
          <div className="max-w-2xl">
            <p className="text-sm font-medium text-zinc-500">What&apos;s new since v0.1.0</p>
            <h2
              id="highlights-heading"
              className="mt-3 text-[clamp(2rem,4vw,3.25rem)] font-semibold leading-[1.08] tracking-[-0.04em] text-zinc-900"
            >
              Swipe through every major addition.
            </h2>
          </div>

          <div className="flex items-center gap-2">
            <Link
              href="/changelog"
              className="mr-2 inline-flex min-h-11 items-center gap-1 rounded-full px-4 text-sm font-medium text-zinc-700 transition-colors hover:bg-zinc-200/80 hover:text-zinc-900"
            >
              Full changelog
              <ArrowUpRight aria-hidden="true" className="size-4" />
            </Link>
            <button
              type="button"
              onClick={() => scrollByCard(-1)}
              aria-label="Scroll highlights left"
              className="flex size-11 items-center justify-center rounded-full border border-zinc-300 bg-white text-zinc-900 transition-colors hover:bg-zinc-100 active:scale-95"
            >
              <ArrowLeft aria-hidden="true" className="size-4" />
            </button>
            <button
              type="button"
              onClick={() => scrollByCard(1)}
              aria-label="Scroll highlights right"
              className="flex size-11 items-center justify-center rounded-full border border-zinc-900 bg-zinc-900 text-white transition-colors hover:bg-zinc-800 active:scale-95"
            >
              <ArrowRight aria-hidden="true" className="size-4" />
            </button>
          </div>
        </div>
      </div>

      <div
        ref={railRef}
        tabIndex={0}
        role="region"
        aria-label="Feature highlights carousel"
        className="mx-auto mt-10 flex w-full max-w-360 snap-x snap-proximity gap-5 overflow-x-auto px-4 pb-4 pt-2 [scrollbar-width:none] sm:px-6 lg:px-10 [&::-webkit-scrollbar]:hidden"
      >
        {highlights.map((item) => {
          const isDark = item.tone.includes("bg-zinc-950");
          return (
            <article
              key={item.title}
              className={`group relative flex min-h-65 w-[82vw] max-w-90 shrink-0 snap-start flex-col justify-between overflow-hidden rounded-[1.75rem] border p-6 transition-transform duration-200 motion-safe:hover:-translate-y-0.5 sm:min-h-75 sm:w-90 sm:rounded-4xl sm:p-7 ${
                isDark
                  ? "border-white/8 bg-[#1e2026] text-zinc-100"
                  : "border-zinc-200/90 bg-white text-zinc-900"
              }`}
            >
              <div className="relative z-10 flex items-center justify-between">
                <span
                  className={`rounded-full border px-3 py-1 font-mono text-[11px] font-medium ${
                    isDark
                      ? "border-white/14 bg-white/8 text-zinc-200"
                      : "border-zinc-200 bg-zinc-100 text-zinc-700"
                  }`}
                >
                  {item.tag}
                </span>
              </div>

              <div className="relative z-10 mt-10 sm:mt-14">
                <h3 className="text-2xl font-semibold tracking-[-0.03em]">
                  {item.title}
                </h3>
                <p
                  className={`mt-3 text-sm leading-relaxed ${
                    isDark ? "text-zinc-300" : "text-zinc-600"
                  }`}
                >
                  {item.body}
                </p>
              </div>
            </article>
          );
        })}
      </div>
    </section>
  );
}
