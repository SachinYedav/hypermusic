import Link from "next/link";
import { ArrowUpRight, Download } from "lucide-react";
import { repository } from "@/lib/site";
import { GithubIcon } from "./icons";
import { AmbientOrbField } from "./AmbientOrbField";

export function Hero({ version }: { version?: string }) {
  return (
    <section
      id="intro"
      className="relative flex min-h-[80svh] items-center overflow-hidden bg-[#f7f7f8] pb-12 pt-24 sm:min-h-[86vh] sm:pb-20 sm:pt-28"
    >
      <AmbientOrbField />

      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-x-0 bottom-0 h-28 bg-linear-to-t from-[#f7f7f8] to-transparent"
      />

      <div className="relative z-10 mx-auto w-full max-w-7xl px-4 text-center sm:px-6 lg:px-8">
        <div className="mb-6 inline-flex motion-safe:transition-[opacity,transform] motion-safe:duration-500 motion-safe:ease-out motion-safe:starting:translate-y-2 motion-safe:starting:opacity-0">
          <Link
            href={version ? `/changelog#v${version}` : "/releases"}
            className="group inline-flex min-h-9 items-center gap-2 rounded-full border border-zinc-200/90 bg-white/85 px-4 py-1.5 text-xs font-medium text-zinc-700 shadow-xs backdrop-blur-md transition-colors hover:border-zinc-300 hover:text-zinc-900"
          >
            <span aria-hidden="true" className="size-1.5 rounded-full bg-zinc-900" />
            <span>{version ? `v${version}` : "Android release"}</span>
            <span aria-hidden="true" className="text-zinc-300">·</span>
            <span>See what&apos;s new</span>
            <ArrowUpRight
              aria-hidden="true"
              className="size-3.5 text-zinc-400 transition-transform group-hover:text-zinc-900 motion-safe:group-hover:-translate-y-0.5 motion-safe:group-hover:translate-x-0.5"
            />
          </Link>
        </div>

        <h1 className="mx-auto max-w-4xl text-[clamp(2.4rem,6vw,4.9rem)] font-semibold leading-[1.03] tracking-[-0.045em] text-zinc-900 motion-safe:transition-[opacity,transform] motion-safe:duration-700 motion-safe:ease-out motion-safe:starting:translate-y-4 motion-safe:starting:opacity-0">
          An independent YouTube Music client.{" "}
          <span className="block text-zinc-500">
            No account. No ads.
          </span>
        </h1>

        <p className="mx-auto mt-6 max-w-2xl text-base leading-relaxed text-zinc-600 motion-safe:transition-[opacity,transform] motion-safe:duration-700 motion-safe:delay-75 motion-safe:ease-out motion-safe:starting:translate-y-3 motion-safe:starting:opacity-0 sm:text-lg md:text-xl">
          Stream music and podcasts, switch to video, identify songs playing nearby, and follow synced lyrics — free and open source for Android.
        </p>

        <div className="mt-8 flex flex-col items-stretch justify-center gap-3 motion-safe:transition-[opacity,transform] motion-safe:duration-700 motion-safe:delay-150 motion-safe:ease-out motion-safe:starting:translate-y-3 motion-safe:starting:opacity-0 sm:mt-10 sm:flex-row sm:flex-wrap sm:items-center">
          <Link
            href="/download"
            className="inline-flex min-h-12 items-center justify-center gap-2 rounded-full bg-zinc-900 px-7 text-sm font-medium text-white shadow-sm transition-colors hover:bg-zinc-800 active:scale-[0.98]"
          >
            <Download aria-hidden="true" className="size-4" />
            Download for Android
          </Link>
          <a
            href={repository}
            className="inline-flex min-h-12 items-center justify-center gap-2 rounded-full border border-zinc-300 bg-white/90 px-7 text-sm font-medium text-zinc-900 backdrop-blur-sm transition-colors hover:border-zinc-400 hover:bg-white active:scale-[0.98]"
          >
            <GithubIcon className="size-4" />
            View on GitHub
          </a>
        </div>

        <p className="mt-6 text-xs text-zinc-500">
          Android 8.0 and later · Free under GPL-3.0
        </p>
      </div>
    </section>
  );
}
