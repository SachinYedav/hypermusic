import Link from "next/link";
import { ArrowUpRight } from "lucide-react";
import { repository } from "@/lib/site";

export function Footer() {
  return (
    <footer className="border-t border-zinc-200/90 bg-[#f7f7f8] pb-6 pt-12 sm:pb-8 sm:pt-20">
      <div className="mx-auto w-full max-w-7xl px-4 sm:px-6 lg:px-8">
        <div className="flex flex-col justify-between gap-10 md:flex-row md:gap-12">
          <div className="max-w-sm">
            <p className="text-base font-semibold tracking-tight text-zinc-900">HyperMusic</p>
            <p className="mt-3 text-sm leading-relaxed text-zinc-600">
              An independent, open-source YouTube Music client for Android. Built for everyday listening with no account and no in-app ads.
            </p>
          </div>

          <div className="grid grid-cols-2 gap-x-8 gap-y-7 text-sm sm:grid-cols-3 sm:gap-x-16 sm:gap-y-8">
            <nav aria-label="Downloads and releases" className="flex flex-col gap-1.5">
              <p className="mb-1.5 font-medium text-zinc-900">Downloads</p>
              <Link className="py-1 text-zinc-600 transition-colors hover:text-zinc-900" href="/download">Download</Link>
              <Link className="py-1 text-zinc-600 transition-colors hover:text-zinc-900" href="/releases">Releases</Link>
              <Link className="py-1 text-zinc-600 transition-colors hover:text-zinc-900" href="/changelog">Changelog</Link>
            </nav>

            <nav aria-label="Explore" className="flex flex-col gap-1.5">
              <p className="mb-1.5 font-medium text-zinc-900">Explore</p>
              <Link className="py-1 text-zinc-600 transition-colors hover:text-zinc-900" href="/#features">Features</Link>
              <Link className="py-1 text-zinc-600 transition-colors hover:text-zinc-900" href="/#highlights">What&apos;s new</Link>
              <Link className="py-1 text-zinc-600 transition-colors hover:text-zinc-900" href="/#widgets">Widgets</Link>
              <Link className="py-1 text-zinc-600 transition-colors hover:text-zinc-900" href="/#about">About</Link>
              <Link className="py-1 text-zinc-600 transition-colors hover:text-zinc-900" href="/#faq">FAQ</Link>
            </nav>

            <nav aria-label="Project" className="flex flex-col gap-1.5">
              <p className="mb-1.5 font-medium text-zinc-900">Project</p>
              <a className="inline-flex items-center gap-1 py-1 text-zinc-600 transition-colors hover:text-zinc-900" href={repository}>
                GitHub
                <ArrowUpRight aria-hidden="true" className="size-3.5" />
              </a>
              <a className="py-1 text-zinc-600 transition-colors hover:text-zinc-900" href={`${repository}/issues`}>Report an issue</a>
              <a className="py-1 text-zinc-600 transition-colors hover:text-zinc-900" href="/THIRD_PARTY_NOTICES.txt">Notices</a>
            </nav>
          </div>
        </div>

        <div aria-hidden="true" className="@container mx-auto mt-10 w-full max-w-6xl select-none sm:mt-20">
          <div className="whitespace-nowrap pb-[0.22em] pt-[0.2em] text-center text-[clamp(2.2rem,19.2cqw,15.5rem)] font-semibold leading-[1.04] tracking-[-0.055em] text-zinc-900">
            HyperMus<span className="relative top-[-0.12em] inline-block">i</span>c
          </div>
        </div>

        <div className="mt-8 flex flex-col justify-between gap-4 border-t border-zinc-200/90 pt-6 text-xs text-zinc-500 sm:flex-row sm:items-center">
          <p>Independent open-source project. Not affiliated with Google LLC, YouTube, or YouTube Music.</p>
          <nav aria-label="Legal" className="flex flex-wrap gap-x-6 gap-y-2">
            <Link className="transition-colors hover:text-zinc-900" href="/privacy">Privacy</Link>
            <Link className="transition-colors hover:text-zinc-900" href="/terms">Terms</Link>
            <Link className="transition-colors hover:text-zinc-900" href="/copyright">Copyright &amp; contact</Link>
          </nav>
        </div>
      </div>
    </footer>
  );
}
