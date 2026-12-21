import Image from "next/image";

const widgets = [
  {
    name: "Large Player",
    grid: "4 × 4",
    description: "See full cover art and control playback from a spacious home-screen card.",
    image: "large-player.webp",
    width: 558,
    height: 720,
    span: "lg:col-span-5 lg:row-span-2",
    padClass: "h-60 sm:h-72 lg:h-full lg:min-h-[360px]",
  },
  {
    name: "Search & Play",
    grid: "4 × 2",
    description: "Open search or control what is playing right from your launcher.",
    image: "search-and-play.webp",
    width: 720,
    height: 263,
    span: "lg:col-span-7",
    padClass: "h-40 sm:h-48",
  },
  {
    name: "Recommended",
    grid: "4 × 2",
    description: "Keep playback controls and library shortcuts together in one view.",
    image: "recommended-player.webp",
    width: 720,
    height: 228,
    span: "lg:col-span-4",
    padClass: "h-40 sm:h-48",
  },
  {
    name: "Capsule",
    grid: "4 × 1",
    description: "Play, pause, or skip from a compact single-row pill.",
    image: "capsule.webp",
    width: 674,
    height: 174,
    span: "lg:col-span-3",
    padClass: "h-40 sm:h-48",
  },
] as const;

export function WidgetsShowcase() {
  return (
    <section id="widgets" aria-labelledby="widget-heading" className="bg-[#f7f7f8] py-14 sm:py-28">
      <div className="mx-auto w-full max-w-7xl px-4 sm:px-6 lg:px-8">
        <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-end">
          <div className="max-w-xl">
            <p className="text-sm font-medium text-zinc-500">Home screen widgets</p>
            <h2
              id="widget-heading"
              className="mt-3 text-[clamp(2rem,4vw,3.25rem)] font-semibold leading-[1.08] tracking-[-0.04em] text-zinc-900"
            >
              Four layouts for your Android launcher.
            </h2>
          </div>
          <p className="max-w-sm text-sm leading-relaxed text-zinc-600">
            Instant playback, search, and library shortcuts without opening the app.
          </p>
        </div>

        <div className="mt-8 grid gap-4 sm:mt-12 sm:gap-5 lg:grid-cols-12">
          {widgets.map((widget) => (
            <article
              key={widget.name}
              className={`group flex flex-col justify-between overflow-hidden rounded-[1.75rem] border border-zinc-200/90 bg-white shadow-xs transition-[transform,border-color] duration-200 ease-out motion-safe:hover:-translate-y-0.5 hover:border-zinc-300 sm:rounded-4xl ${widget.span}`}
            >
              <div
                className={`relative flex items-center justify-center overflow-hidden bg-[#18191d] p-5 sm:p-8 ${widget.padClass}`}
              >
                <div
                  aria-hidden="true"
                  className="pointer-events-none absolute inset-0 bg-[radial-gradient(rgba(255,255,255,0.14)_1px,transparent_1px)] bg-size-[20px_20px] mask-[radial-gradient(ellipse_at_center,black_40%,transparent_98%)]"
                />
                <Image
                  src={`/images/widgets/${widget.image}`}
                  alt={`${widget.name} Android widget preview`}
                  width={widget.width}
                  height={widget.height}
                  className="relative z-10 h-auto max-h-[90%] w-auto max-w-full rounded-xl object-contain transition-transform duration-300 ease-out motion-safe:group-hover:scale-[1.02]"
                />
              </div>

              <div className="p-5 sm:p-6">
                <div className="flex items-center justify-between gap-3">
                  <h3 className="text-lg font-semibold tracking-tight text-zinc-900">
                    {widget.name}
                  </h3>
                  <span className="rounded-full border border-zinc-200 bg-zinc-100 px-2.5 py-0.5 font-mono text-xs text-zinc-600 tabular-nums">
                    {widget.grid}
                  </span>
                </div>
                <p className="mt-2 text-sm leading-relaxed text-zinc-600">
                  {widget.description}
                </p>
              </div>
            </article>
          ))}
        </div>
      </div>
    </section>
  );
}
