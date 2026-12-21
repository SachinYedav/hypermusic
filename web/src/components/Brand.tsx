import React from "react";
import Link from "next/link";
import { BrandIcon } from "./icons";

export function Brand({ className = "" }: { className?: string }) {
  return (
    <Link
      href="/"
      className={`group inline-flex min-h-11 items-center gap-2 text-zinc-900 ${className}`}
      aria-label="HyperMusic home"
    >
      <BrandIcon
        className="size-6 shrink-0 transition-transform duration-200 motion-safe:group-hover:scale-105"
        color="#DC143C"
        strokeWidth={2.3}
      />
      <span className="flex items-baseline text-[18px] tracking-[-0.03em]">
        <span className="font-semibold text-zinc-900">Hyper</span>
        <span className="font-normal text-zinc-500">Music</span>
      </span>
    </Link>
  );
}
