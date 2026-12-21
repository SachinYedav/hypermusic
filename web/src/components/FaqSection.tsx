import { Plus } from "lucide-react";
import { ResourceText } from "./ResourceText";
import { repository } from "@/lib/site";

const questions = [
  [
    "Do I need an account to use HyperMusic?",
    "No HyperMusic account is required. Your playlists, favorites, Speed Dial pins, listening stats, recaps, and history stay on your phone. See the privacy page for details.",
  ],
  [
    "Is HyperMusic affiliated with YouTube Music?",
    "No. HyperMusic is an independent, open-source client that plays music, podcasts, and videos from YouTube Music with no account required. It is not affiliated with, endorsed by, or sponsored by Google LLC, YouTube, or YouTube Music.",
  ],
  [
    "Can I listen or watch without internet?",
    "Yes. You can play music stored on your phone, listen to downloaded tracks, and watch supported downloaded podcast videos offline. Online search and streaming require an internet connection.",
  ],
  [
    "How does Song Recognition handle my privacy?",
    "When you tap to identify a song playing nearby, HyperMusic only checks a compact audio fingerprint — never raw microphone recordings. Your recognized song history stays on your device and can be cleared anytime.",
  ],
  [
    "Which Android versions are supported?",
    "Android 8.0 and later, including Android 16. A single download works across supported Android devices. Some sound effects depend on your phone.",
  ],
  [
    "How do shared links work?",
    "Links shared from HyperMusic open directly in the app on supported Android devices. In a browser, you can copy the link, download the app, or open playable songs and episodes on YouTube Music.",
  ],
  [
    "Where can I get updates or report a problem?",
    "Check the Download page for the latest build, Releases for previous versions, and Changelog for what changed in each update. You can report bugs on the GitHub issue tracker.",
  ],
] as const;

export function FaqSection() {
  return (
    <section
      id="faq"
      aria-labelledby="faq-heading"
      className="border-t border-zinc-200/90 bg-[#f0f1f3] py-14 sm:py-28"
    >
      <div className="mx-auto grid w-full max-w-7xl grid-cols-1 items-start gap-8 px-4 sm:gap-10 sm:px-6 lg:grid-cols-12 lg:gap-16 lg:px-8">
        <div className="lg:col-span-4">
          <p className="text-sm font-medium text-zinc-500">FAQ</p>
          <h2
            id="faq-heading"
            className="mt-3 text-[clamp(2rem,3.8vw,3rem)] font-semibold leading-[1.08] tracking-[-0.04em] text-zinc-900"
          >
            Common questions.
          </h2>
          <p className="mt-4 text-sm leading-relaxed text-zinc-600 sm:text-base">
            Quick answers on privacy, offline playback, updates, and supported phones.
          </p>
        </div>

        <div className="space-y-3 lg:col-span-8">
          {questions.map(([q, a]) => (
            <details
              key={q}
              className="group rounded-2xl border border-zinc-200/90 bg-white px-4 transition-colors open:border-zinc-300 sm:px-6"
            >
              <summary className="flex min-h-14 cursor-pointer list-none items-center justify-between gap-3 py-4 text-[15px] font-medium tracking-[-0.015em] text-zinc-900 sm:min-h-16 sm:gap-4 sm:text-base [&::-webkit-details-marker]:hidden">
                <span>{q}</span>
                <Plus
                  aria-hidden="true"
                  className="size-4 shrink-0 text-zinc-400 transition-transform duration-200 motion-safe:group-open:rotate-45 group-open:text-zinc-900"
                />
              </summary>
              <p className="pb-5 pr-2 text-sm leading-[1.75] text-zinc-600 sm:pb-6 sm:pr-8 sm:text-[15px]">
                <ResourceText
                  text={a}
                  links={[
                    { text: "privacy page", url: "/privacy" },
                    { text: "Download page", url: "/download" },
                    { text: "Releases", url: "/releases" },
                    { text: "Changelog", url: "/changelog" },
                    { text: "GitHub issue tracker", url: `${repository}/issues` },
                  ]}
                />
              </p>
            </details>
          ))}
        </div>
      </div>
    </section>
  );
}
