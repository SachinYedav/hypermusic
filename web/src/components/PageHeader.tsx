import Link from "next/link";
import { ArrowUpRight } from "lucide-react";

export function PageHeader({
  eyebrow,
  title,
  description,
  actionLabel,
  actionHref,
}: {
  eyebrow?: string;
  title: string;
  description: string;
  actionLabel?: string;
  actionHref?: string;
}) {
  return (
    <header className="mb-7 flex flex-col items-start justify-between gap-5 border-b border-zinc-200/90 pb-7 sm:mb-10 sm:flex-row sm:items-end sm:gap-6 sm:pb-10">
      <div className="max-w-2xl">
        {eyebrow && (
          <p className="mb-3 inline-flex items-center gap-2 rounded-full border border-zinc-200/90 bg-white px-3 py-1 font-mono text-[11px] font-medium text-zinc-600">
            <span aria-hidden="true" className="size-1.5 rounded-full bg-zinc-900" />
            {eyebrow}
          </p>
        )}
        <h1 className="text-[clamp(2.25rem,4.5vw,3.5rem)] font-semibold leading-[1.06] tracking-[-0.04em] text-zinc-900">
          {title}
        </h1>
        <p className="mt-4 max-w-xl text-base leading-relaxed text-zinc-600 sm:text-lg">
          {description}
        </p>
      </div>
      {actionLabel && actionHref && (
        <Link
          href={actionHref}
          className="inline-flex min-h-11 shrink-0 items-center gap-1.5 rounded-full border border-zinc-300 bg-white px-5 text-sm font-medium text-zinc-900 transition-colors hover:bg-zinc-100"
        >
          {actionLabel}
          <ArrowUpRight aria-hidden="true" className="size-4" />
        </Link>
      )}
    </header>
  );
}
