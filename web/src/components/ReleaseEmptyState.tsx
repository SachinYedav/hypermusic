import { repository } from "@/lib/site";

export function ReleaseEmptyState() {
  return (
    <section
      aria-labelledby="no-releases"
      className="rounded-3xl border border-zinc-200/90 bg-white p-10 text-center"
    >
      <h2 id="no-releases" className="text-xl font-semibold tracking-tight text-zinc-900">
        No published APK yet
      </h2>
      <p className="mx-auto mt-2 max-w-md text-sm leading-relaxed text-zinc-600">
        Check GitHub Releases for upcoming Android builds and release notes.
      </p>
      <a
        href={`${repository}/releases`}
        className="mt-6 inline-flex min-h-11 items-center rounded-full border border-zinc-300 bg-white px-6 text-sm font-medium text-zinc-900 transition-colors hover:bg-zinc-100"
      >
        View GitHub Releases
      </a>
    </section>
  );
}
