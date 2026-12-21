import Image from "next/image";
import Link from "next/link";
import { ArrowUpRight, ChevronDown, ShieldCheck, Smartphone } from "lucide-react";
import { PageHeader } from "@/components/PageHeader";
import { ReleaseEmptyState } from "@/components/ReleaseEmptyState";
import { ApkDownloadLink, ReleaseBadge, ReleaseMetadata } from "@/components/ReleaseSummary";
import { CopyButton } from "@/components/CopyButton";
import { pageMetadata } from "@/lib/metadata";
import { latestRelease as latest } from "@/lib/release";

export const metadata = pageMetadata(
  "/download",
  "Download HyperMusic for Android",
  "Download the latest HyperMusic APK — an independent, open-source YouTube Music client for Android 8.0 and later — with install steps and checksum verification."
);

export default function DownloadPage() {
  return (
    <main id="main" tabIndex={-1} className="mx-auto min-h-[65vh] w-full max-w-7xl px-4 pb-16 pt-24 sm:px-6 sm:pb-24 sm:pt-32 lg:px-8">
      <PageHeader
        eyebrow="Android"
        title="Download HyperMusic"
        description="Get the latest signed APK for Android phones and tablets, with install steps and checksum verification."
        actionLabel="All releases"
        actionHref="/releases"
      />

      {latest ? (
        <div className="space-y-8">
          <section
            aria-labelledby="android-download"
            className="grid items-center gap-6 overflow-hidden rounded-[1.75rem] border border-zinc-200/90 bg-white p-5 shadow-xs sm:gap-8 sm:rounded-4xl sm:p-8 lg:grid-cols-12 lg:gap-10 lg:p-10"
          >
            <div className="lg:col-span-6">
              <div className="flex flex-wrap items-center gap-3">
                <h2
                  id="android-download"
                  className="font-mono text-3xl font-semibold tracking-tight text-zinc-900 tabular-nums"
                >
                  v{latest.version}
                </h2>
                <ReleaseBadge release={latest} />
              </div>

              <p className="mt-4 max-w-lg text-base leading-relaxed text-zinc-600">
                {latest.summary}
              </p>

              <ReleaseMetadata release={latest} />

              <div className="mt-7 flex flex-wrap items-center gap-3">
                <ApkDownloadLink release={latest} className="min-h-12! px-7!" />
                <Link
                  href={`/changelog#v${latest.version}`}
                  className="inline-flex min-h-12 items-center gap-1.5 rounded-full border border-zinc-300 bg-white px-6 text-sm font-medium text-zinc-900 transition-colors hover:bg-zinc-100"
                >
                  What&apos;s new
                  <ArrowUpRight aria-hidden="true" className="size-4" />
                </Link>
              </div>

              <p className="mt-5 break-all font-mono text-xs text-zinc-500">
                {latest.apk.name}
              </p>

              <details className="group mt-6 border-t border-zinc-200 pt-2">
                <summary className="flex min-h-11 cursor-pointer list-none items-center justify-between gap-3 text-sm font-medium text-zinc-900 [&::-webkit-details-marker]:hidden">
                  <span className="inline-flex items-center gap-2">
                    <ShieldCheck aria-hidden="true" className="size-4 text-zinc-600" />
                    Verify this download
                  </span>
                  <ChevronDown
                    aria-hidden="true"
                    className="size-4 text-zinc-400 transition-transform duration-200 group-open:rotate-180 group-open:text-zinc-900"
                  />
                </summary>
                <div className="pb-2 pt-2">
                  <p className="text-xs leading-relaxed text-zinc-600">
                    Compare the checksum of your downloaded file with this published value.
                  </p>
                  <div className="mt-3 flex flex-col gap-3 rounded-2xl border border-zinc-200 bg-zinc-50 p-3.5 sm:flex-row sm:items-center sm:justify-between">
                    <code className="select-all break-all font-mono text-xs text-zinc-900">
                      {latest.apk.sha256}
                    </code>
                    <CopyButton text={latest.apk.sha256} label="Copy" copiedLabel="Copied" className="shrink-0" />
                  </div>
                  <a
                    href={latest.url}
                    className="mt-3 inline-flex items-center gap-1 text-xs font-medium text-zinc-900 underline underline-offset-4 hover:text-zinc-600"
                  >
                    View this release on GitHub
                    <ArrowUpRight aria-hidden="true" className="size-3.5" />
                  </a>
                </div>
              </details>
            </div>

            <div className="lg:col-span-6">
              <div className="group relative flex aspect-16/10 w-full items-center justify-center overflow-hidden rounded-3xl border border-zinc-800 bg-[#18191d] p-4 sm:p-6">
                <Image
                  src="/images/hypermusic-cover.jpg"
                  alt="HyperMusic for Android screens preview"
                  width={1440}
                  height={670}
                  priority
                  sizes="(min-width: 1024px) 540px, 92vw"
                  className="h-auto w-full rounded-xl object-cover transition-transform duration-300 ease-out motion-safe:group-hover:scale-[1.02]"
                />
              </div>
            </div>
          </section>

          {latest.advisory && (
            <aside
              aria-labelledby="download-advisory"
              className="rounded-3xl border border-zinc-300 bg-zinc-100 p-6"
            >
              <h2 id="download-advisory" className="text-base font-semibold text-zinc-900">
                {latest.advisory.title}
              </h2>
              <p className="mt-2 text-sm leading-relaxed text-zinc-700">
                {latest.advisory.description}
              </p>
            </aside>
          )}

          <section
            aria-labelledby="install-android"
            className="rounded-[1.75rem] border border-zinc-200/90 bg-white p-5 shadow-xs sm:rounded-4xl sm:p-8 lg:p-10"
          >
            <p className="text-sm font-medium text-zinc-500">How to install</p>
            <h2 id="install-android" className="mt-2 text-2xl font-semibold tracking-[-0.03em] text-zinc-900 sm:text-3xl">
              Ready in three quick steps.
            </h2>

            <div className="mt-7 grid items-start gap-6 lg:grid-cols-12 lg:gap-10">
              <ol className="space-y-4 lg:col-span-7">
                {[
                  [
                    "Download the APK",
                    "Tap the Download APK button above. Once finished, open the file from your browser Downloads or file manager.",
                  ],
                  [
                    "Allow installing from this source",
                    "If Android asks for permission, allow Install unknown apps for the browser or file manager you used.",
                  ],
                  [
                    "Complete installation",
                    "Follow the prompts on screen, then open HyperMusic and start listening. Future updates can be checked right from Settings.",
                  ],
                ].map(([title, body], idx) => (
                  <li
                    key={title}
                    className="flex gap-4 rounded-2xl border border-zinc-200/90 bg-[#f7f7f8] p-4"
                  >
                    <span className="flex size-8 shrink-0 items-center justify-center rounded-full bg-zinc-900 text-xs font-semibold text-white tabular-nums">
                      {idx + 1}
                    </span>
                    <div>
                      <h3 className="text-sm font-semibold text-zinc-900">{title}</h3>
                      <p className="mt-1 text-sm leading-relaxed text-zinc-600">{body}</p>
                    </div>
                  </li>
                ))}
              </ol>

              <div className="grid gap-4 sm:grid-cols-2 lg:col-span-5 lg:grid-cols-1">
                <div className="rounded-2xl border border-zinc-200/90 bg-[#f7f7f8] p-5">
                  <div className="flex items-center gap-2 text-sm font-semibold text-zinc-900">
                    <Smartphone aria-hidden="true" className="size-4 text-zinc-600" />
                    Supported devices
                  </div>
                  <p className="mt-2 text-sm leading-relaxed text-zinc-600">
                    Android 8.0 and later. One download works across supported phones and tablets.
                  </p>
                </div>
                <div className="rounded-2xl border border-zinc-200/90 bg-[#f7f7f8] p-5">
                  <h3 className="text-sm font-semibold text-zinc-900">Other platforms</h3>
                  <p className="mt-2 text-sm leading-relaxed text-zinc-600">
                    HyperMusic is built for Android. Native iOS, Windows, and macOS apps are unavailable.
                  </p>
                </div>
              </div>
            </div>
          </section>
        </div>
      ) : (
        <ReleaseEmptyState />
      )}
    </main>
  );
}
