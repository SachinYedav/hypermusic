import Link from "next/link";

export default function NotFound() {
  return (
    <main id="main" tabIndex={-1} className="flex min-h-[75vh] items-center bg-[#f7f7f8] pt-16">
      <div className="mx-auto w-full max-w-7xl px-4 py-20 text-center sm:px-6 lg:px-8">
        <p className="text-xs font-medium text-zinc-500">404 · Page not found</p>
        <h1 className="mt-3 text-[clamp(2.25rem,5vw,3.75rem)] font-semibold tracking-[-0.04em] text-zinc-900">
          That page is not here.
        </h1>
        <p className="mx-auto mt-4 max-w-md text-sm leading-relaxed text-zinc-600 sm:text-base">
          Return to HyperMusic or browse published Android releases.
        </p>
        <div className="mt-8 flex flex-wrap justify-center gap-3">
          <Link
            href="/"
            className="inline-flex min-h-11 items-center rounded-full bg-zinc-900 px-6 text-sm font-medium text-white transition-colors hover:bg-zinc-800"
          >
            Back to HyperMusic
          </Link>
          <Link
            href="/releases"
            className="inline-flex min-h-11 items-center rounded-full border border-zinc-300 bg-white px-6 text-sm font-medium text-zinc-900 transition-colors hover:bg-zinc-100"
          >
            Browse releases
          </Link>
        </div>
      </div>
    </main>
  );
}
