import { ArrowUpRight, Users } from "lucide-react";
import { repository } from "@/lib/site";
import { GithubIcon } from "./icons";

const authorProfile = "https://github.com/SachinYedav";

export function AboutSection() {
  return (
    <section
      id="about"
      aria-labelledby="about-heading"
      className="relative overflow-hidden border-t border-zinc-200/90 bg-[#f7f7f8] py-14 sm:py-28"
    >
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 bg-[linear-gradient(to_right,rgba(24,24,27,0.06)_1px,transparent_1px),linear-gradient(to_bottom,rgba(24,24,27,0.06)_1px,transparent_1px)] bg-size-[48px_48px] mask-[radial-gradient(ellipse_at_center,transparent_28%,black_90%)]"
      />
      <div className="relative z-10 mx-auto w-full max-w-7xl px-4 sm:px-6 lg:px-8">
        <div className="grid items-center gap-6 rounded-[1.75rem] border border-zinc-200/90 bg-white p-5 shadow-xs sm:gap-8 sm:rounded-4xl sm:p-10 lg:grid-cols-12 lg:gap-12">
          <div className="lg:col-span-6">
            <p className="text-sm font-medium text-zinc-500">About</p>
            <h2
              id="about-heading"
              className="mt-3 text-[clamp(2rem,3.8vw,3rem)] font-semibold leading-[1.08] tracking-[-0.04em] text-zinc-900"
            >
              Built independently. Open to everyone.
            </h2>
            <p className="mt-4 max-w-xl text-sm leading-relaxed text-zinc-600 sm:text-base">
              HyperMusic is an independent, open-source YouTube Music client for Android. It keeps your library, favorites, and listening history on your phone — with no HyperMusic account and no in-app ads.
            </p>
            <p className="mt-3 max-w-xl text-xs leading-relaxed text-zinc-500">
              Released under GPL-3.0-or-later. HyperMusic is not affiliated with, endorsed by, or sponsored by Google LLC, YouTube, or YouTube Music.
            </p>
          </div>

          <div className="grid gap-4 sm:grid-cols-2 lg:col-span-6">
            <article className="flex flex-col justify-between rounded-[1.25rem] border border-zinc-200/90 bg-[#f7f7f8] p-5 transition-colors hover:border-zinc-300 sm:rounded-3xl sm:p-6">
              <div>
                <p className="text-xs font-medium text-zinc-500">Developer</p>
                <h3 className="mt-2 text-xl font-semibold tracking-tight text-zinc-900">
                  Sachin Yadav
                </h3>
                <p className="mt-2 text-sm leading-relaxed text-zinc-600">
                  Creator and maintainer of HyperMusic for Android.
                </p>
              </div>
              <a
                href={authorProfile}
                className="mt-6 inline-flex min-h-10 w-fit items-center gap-2 rounded-full border border-zinc-300 bg-white px-4 text-xs font-medium text-zinc-900 transition-colors hover:bg-zinc-100"
              >
                <GithubIcon className="size-3.5" />
                GitHub profile
                <ArrowUpRight aria-hidden="true" className="size-3.5 text-zinc-500" />
              </a>
            </article>

            <article className="flex flex-col justify-between rounded-[1.25rem] border border-zinc-200/90 bg-[#f7f7f8] p-5 transition-colors hover:border-zinc-300 sm:rounded-3xl sm:p-6">
              <div>
                <p className="inline-flex items-center gap-1.5 text-xs font-medium text-zinc-500">
                  <Users aria-hidden="true" className="size-3.5" />
                  Contributors
                </p>
                <h3 className="mt-2 text-xl font-semibold tracking-tight text-zinc-900">
                  Open source on GitHub
                </h3>
                <p className="mt-2 text-sm leading-relaxed text-zinc-600">
                  Follow updates, report reproducible issues, or explore everyone contributing.
                </p>
              </div>
              <div className="mt-6 flex flex-wrap items-center gap-2">
                <a
                  href={`${repository}/graphs/contributors`}
                  className="inline-flex min-h-10 items-center gap-1.5 rounded-full bg-zinc-900 px-4 text-xs font-medium text-white transition-colors hover:bg-zinc-800"
                >
                  Contributors
                  <ArrowUpRight aria-hidden="true" className="size-3.5" />
                </a>
                <a
                  href={repository}
                  className="inline-flex min-h-10 items-center gap-1.5 rounded-full px-3 text-xs font-medium text-zinc-700 transition-colors hover:bg-zinc-200/70 hover:text-zinc-900"
                >
                  Source
                </a>
              </div>
            </article>
          </div>
        </div>
      </div>
    </section>
  );
}
