import Image from "next/image";

interface Shot {
  src: string;
  alt: string;
  width: number;
  height: number;
}

const rows: ReadonlyArray<{
  eyebrow: string;
  title: string;
  description: string;
  points: readonly string[];
  theme: "light" | "dark";
  shots: readonly Shot[];
}> = [
  {
    eyebrow: "Discovery & Home",
    title: "Built around what you actually listen to.",
    description:
      "Browse YouTube Music tracks and podcasts with personalized recommendations, Speed Dial pins, and Quick Mix. Resume unfinished episodes right where you paused and revisit recent albums or playlists in a tap.",
    points: [
      "Pin songs, videos, albums, playlists, artists, and podcasts to Speed Dial",
      "Explore Daily Discover, Home mixes, recent collections, and artist shelves",
      "Keep listening to unfinished podcast episodes from Home",
    ],
    theme: "light",
    shots: [
      {
        src: "/images/features/home-podcasts.webp",
        alt: "HyperMusic Home screen showing unfinished podcast episodes and saved podcasts",
        width: 720,
        height: 1640,
      },
      {
        src: "/images/features/home-speed-dial.webp",
        alt: "HyperMusic Home screen with Speed Dial pins, 2026 Recap banner, and song mixes",
        width: 720,
        height: 1640,
      },
      {
        src: "/images/features/home-recent-collections.webp",
        alt: "HyperMusic Home screen showing recent albums, playlists, and new releases",
        width: 720,
        height: 1640,
      },
    ],
  },
  {
    eyebrow: "Playback & Video",
    title: "Listen or watch without losing your place.",
    description:
      "Switch smoothly between audio and video when a track or podcast episode supports it. Start a mix from anything you love, keep your picks ahead of suggestions, and save your queue as a playlist.",
    points: [
      "Audio and video playback with double-tap forward and back gestures",
      "Playback speed from 0.75× to 2×, remembered automatically for podcasts",
      "Sleep timer, equalizer controls, and original-language audio preference",
    ],
    theme: "dark",
    shots: [
      {
        src: "/videos/hero-main-poster.webp",
        alt: "HyperMusic audio player screen with Audio and Video switcher, artwork glow, and playback controls",
        width: 720,
        height: 1642,
      },
      {
        src: "/images/features/podcast-video-player.webp",
        alt: "HyperMusic video podcast player with Video mode active, playback speed control, show shortcut, and sleep timer",
        width: 720,
        height: 1640,
      },
    ],
  },
  {
    eyebrow: "Search & Recognition",
    title: "Find the song playing around you.",
    description:
      "Identify nearby music directly from Search, speak your query with in-app voice search, and narrow results using smart filters — all while keeping your current results visible as you browse.",
    points: [
      "Song recognition to identify, play, like, or save matched tracks",
      "Dedicated search and sound search history screens",
      "Spotlight top results, rich suggestions, and quick filters as you type",
    ],
    theme: "light",
    shots: [
      {
        src: "/images/features/song-recognition.webp",
        alt: "HyperMusic song recognition listening screen",
        width: 720,
        height: 1640,
      },
      {
        src: "/images/features/voice-search.webp",
        alt: "HyperMusic in-app voice search sheet",
        width: 720,
        height: 1640,
      },
    ],
  },
  {
    eyebrow: "Lyrics, Stats & Sharing",
    title: "Follow every line. See your year in music.",
    description:
      "Read line-synced lyrics over a blurred artwork view, translate on demand, and share lyric cards or links that open right inside HyperMusic. Explore listening statistics, streaks, and annual recap stories.",
    points: [
      "Plays, listening time, streaks, daily activity, and peak hours on your phone",
      "Story-style yearly recaps with track previews and shareable cards",
      "Song credits with artist links and date-grouped History screens",
    ],
    theme: "dark",
    shots: [
      {
        src: "/images/features/lyrics-select.webp",
        alt: "Selecting up to five lyric lines to share in HyperMusic",
        width: 720,
        height: 1640,
      },
      {
        src: "/images/features/lyrics-card.webp",
        alt: "HyperMusic shareable lyric card with theme swatches",
        width: 720,
        height: 1640,
      },
      {
        src: "/images/features/recap-track.webp",
        alt: "HyperMusic annual recap card highlighting most played track",
        width: 720,
        height: 1640,
      },
    ],
  },
  {
    eyebrow: "Offline & Extras",
    title: "Take it offline. Trim your own ringtone.",
    description:
      "Download songs and supported video podcasts for offline playback, play music already stored on your device, and turn up to 40 seconds from a supported track into a phone ringtone.",
    points: [
      "Pause, resume, or manage downloads with a Wi-Fi-only option",
      "Built-in Ringtone editor with preview and save to Ringtones",
      "Clear storage controls for downloads, cache, and history",
    ],
    theme: "light",
    shots: [
      {
        src: "/images/features/library-downloads.webp",
        alt: "HyperMusic Library Downloads view listing saved songs and video podcast episodes for offline playback",
        width: 720,
        height: 1640,
      },
      {
        src: "/images/features/ringtone-editor.webp",
        alt: "HyperMusic Ringtone editor with waveform trim handles up to 40 seconds, preview, and Set as ringtone action",
        width: 720,
        height: 1640,
      },
    ],
  },
];

export function FeatureBentoRows() {
  return (
    <section id="features" aria-labelledby="features-heading" className="bg-[#f7f7f8] py-12 sm:py-24">
      <div className="mx-auto w-full max-w-7xl px-4 sm:px-6 lg:px-8">
        <div className="max-w-2xl">
          <p className="text-sm font-medium text-zinc-500">Features</p>
          <h2
            id="features-heading"
            className="mt-3 text-[clamp(2rem,4.2vw,3.5rem)] font-semibold leading-[1.06] tracking-[-0.04em] text-zinc-900"
          >
            Designed for the way you actually listen.
          </h2>
          <p className="mt-4 text-base leading-relaxed text-zinc-600 sm:text-lg">
            Every core experience inside HyperMusic, shown with fresh Android captures.
          </p>
        </div>

        <div className="mt-10 space-y-6 sm:mt-20 sm:space-y-16">
          {rows.map((row, idx) => {
            const isDark = row.theme === "dark";
            const reversed = idx % 2 === 1;
            const count = row.shots.length;

            return (
              <article
                key={row.eyebrow}
                className="group grid items-center gap-6 rounded-[1.75rem] border border-zinc-200/90 bg-white p-5 shadow-xs transition-colors duration-300 hover:border-zinc-300 sm:gap-8 sm:rounded-4xl sm:p-8 lg:grid-cols-12 lg:gap-12 lg:p-10"
              >
                <div className={`lg:col-span-5 ${reversed ? "lg:order-2" : "lg:order-1"}`}>
                  <p className="inline-flex items-center gap-2 rounded-full border border-zinc-200 bg-zinc-50 px-3 py-1 text-xs font-medium text-zinc-600">
                    <span className="font-mono text-zinc-400">0{idx + 1}</span>
                    {row.eyebrow}
                  </p>

                  <h3 className="mt-5 text-2xl font-semibold leading-[1.12] tracking-[-0.03em] text-zinc-900 sm:text-3xl">
                    {row.title}
                  </h3>

                  <p className="mt-4 text-sm leading-relaxed text-zinc-600 sm:text-base">
                    {row.description}
                  </p>

                  <ul className="mt-6 space-y-2.5 border-t border-zinc-200/80 pt-5 text-sm text-zinc-700">
                    {row.points.map((point) => (
                      <li key={point} className="flex items-start gap-2.5">
                        <span
                          aria-hidden="true"
                          className="mt-2 size-1.5 shrink-0 rounded-full bg-zinc-900"
                        />
                        <span>{point}</span>
                      </li>
                    ))}
                  </ul>
                </div>

                <div className={`lg:col-span-7 ${reversed ? "lg:order-1" : "lg:order-2"}`}>
                  <div
                    className={`@container relative flex border-t-2 w-full items-center justify-center overflow-hidden rounded-[1.25rem] border px-3 pt-4 sm:aspect-16/10 sm:rounded-3xl sm:px-10 sm:pt-8 ${
                      isDark
                        ? "border-zinc-800 bg-[#18191d]"
                        : "border-zinc-200/90 bg-[#f0f1f3]"
                    }`}
                  >
                    <div
                      className={`relative z-10 flex h-full w-full items-start justify-center ${
                        count === 1 ? "" : count === 2 ? "gap-3 sm:gap-6" : "gap-2 sm:gap-4"
                      }`}
                    >
                      {row.shots.map((shot, sIdx) => {
                        const isCenter = count === 3 && sIdx === 1;
                        return (
                          <div
                            key={shot.src}
                            className={`overflow-hidden border-x-2 border-t-2 bg-black shadow-2xl transition-transform duration-300 ease-out sm:border-x-[3px] sm:border-t-[3px] lg:border-x-4 lg:border-t-4 ${
                              isDark ? "border-zinc-800" : "border-zinc-900"
                            } ${
                              count === 1
                                ? "w-[56%] max-w-67.5 rounded-t-[clamp(8px,5cqw,22px)] sm:w-[46%] motion-safe:group-hover:-translate-y-0.5"
                                : count === 2
                                ? `w-[44%] max-w-56.25 rounded-t-[clamp(7px,3.8cqw,20px)] sm:w-[40%] ${
                                    sIdx === 0
                                      ? "translate-y-2 motion-safe:group-hover:translate-y-1"
                                      : "translate-y-5 motion-safe:group-hover:translate-y-4 sm:translate-y-6 sm:motion-safe:group-hover:translate-y-5"
                                  }`
                                : `w-[32%] max-w-48.75 rounded-t-[clamp(5px,2.8cqw,16px)] sm:w-[31%] ${
                                    isCenter
                                      ? "z-10 translate-y-1 motion-safe:group-hover:translate-y-0"
                                      : "translate-y-5 opacity-90 motion-safe:group-hover:translate-y-4 sm:translate-y-7 sm:motion-safe:group-hover:translate-y-6"
                                  }`
                            }`}
                          >
                            <Image
                              src={shot.src}
                              alt={shot.alt}
                              width={shot.width}
                              height={shot.height}
                              sizes="(min-width: 1024px) 260px, 42vw"
                              className="block h-auto w-full object-cover object-top"
                            />
                          </div>
                        );
                      })}
                    </div>
                  </div>
                </div>
              </article>
            );
          })}
        </div>
      </div>
    </section>
  );
}
