"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { Download, Menu, X } from "lucide-react";
import { Brand } from "./Brand";

const links = [
  ["Features", "/#features"],
  ["Highlights", "/#highlights"],
  ["Widgets", "/#widgets"],
  ["About", "/#about"],
  ["Releases", "/releases"],
  ["Changelog", "/changelog"],
  ["FAQ", "/#faq"],
] as const;

export function Navbar() {
  const pathname = usePathname();
  const [open, setOpen] = useState(false);
  const [scrolled, setScrolled] = useState(false);
  const [hash, setHash] = useState("");
  const toggleRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    const onScroll = () => setScrolled(window.scrollY > 12);
    onScroll();
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, []);

  useEffect(() => {
    setOpen(false);
    const update = () => {
      setHash(window.location.hash);
      setOpen(false);
    };
    update();
    window.addEventListener("hashchange", update);
    window.addEventListener("popstate", update);
    const desktop = window.matchMedia("(min-width: 1024px)");
    const closeDesktop = () => {
      if (desktop.matches) setOpen(false);
    };
    desktop.addEventListener("change", closeDesktop);
    return () => {
      window.removeEventListener("hashchange", update);
      window.removeEventListener("popstate", update);
      desktop.removeEventListener("change", closeDesktop);
    };
  }, [pathname]);

  useEffect(() => {
    document.body.style.overflow = open ? "hidden" : "";
    return () => {
      document.body.style.overflow = "";
    };
  }, [open]);

  const navigate = (href: string) => {
    setHash(href.includes("#") ? href.slice(href.indexOf("#")) : "");
    setOpen(false);
  };

  const current = (href: string) =>
    href.includes("#") ? pathname === "/" && href === `/${hash}` : pathname === href;

  return (
    <header
      className={`fixed inset-x-0 top-0 z-50 transition-all duration-200 ${
        scrolled || open
          ? "border-b border-zinc-200/90 bg-[#f7f7f8]/88 backdrop-blur-xl"
          : "border-b border-transparent bg-[#f7f7f8]/60 backdrop-blur-md"
      }`}
      onKeyDown={(event) => {
        if (event.key === "Escape" && open) {
          setOpen(false);
          toggleRef.current?.focus();
        }
      }}
    >
      <div className="mx-auto flex h-16 w-full max-w-7xl items-center justify-between gap-2 px-4 sm:gap-4 sm:px-6 lg:px-8">
        <Brand />

        <nav aria-label="Primary" className="hidden items-center gap-1 lg:flex">
          {links.map(([label, href]) => {
            const isActive = current(href);
            return (
              <Link
                key={href}
                href={href}
                onNavigate={() => navigate(href)}
                aria-current={isActive ? (href.includes("#") ? "location" : "page") : undefined}
                className={`relative flex min-h-10 items-center rounded-full px-3.5 text-sm font-medium transition-colors ${
                  isActive
                    ? "bg-zinc-200/75 text-zinc-900"
                    : "text-zinc-600 hover:bg-zinc-200/50 hover:text-zinc-900"
                }`}
              >
                {label}
              </Link>
            );
          })}
        </nav>

        <div className="flex items-center gap-1.5 sm:gap-2">
          <Link
            href="/download"
            aria-current={pathname === "/download" ? "page" : undefined}
            className="hidden min-h-10 items-center gap-2 rounded-full bg-zinc-900 px-5 text-sm font-medium text-white transition-all hover:bg-zinc-800 active:scale-[0.98] sm:inline-flex"
          >
            <Download aria-hidden="true" className="size-4" />
            Download
          </Link>

          <button
            ref={toggleRef}
            type="button"
            onClick={() => setOpen(!open)}
            aria-label={open ? "Close menu" : "Open menu"}
            aria-expanded={open}
            aria-controls="mobile-navigation"
            className="flex size-11 items-center justify-center rounded-full text-zinc-900 transition-colors hover:bg-zinc-200/60 lg:hidden"
          >
            {open ? <X aria-hidden="true" className="size-5" /> : <Menu aria-hidden="true" className="size-5" />}
          </button>
        </div>
      </div>

      <nav
        id="mobile-navigation"
        aria-label="Mobile"
        hidden={!open}
        className="mx-auto flex max-h-[calc(100dvh-4rem)] w-full flex-col overflow-y-auto border-t border-zinc-200 bg-[#f7f7f8] px-4 pb-8 pt-3 transition-[opacity,transform] duration-200 ease-out starting:opacity-0 starting:-translate-y-2 sm:px-6 lg:hidden"
      >
        <div className="divide-y divide-zinc-200/70">
          {links.map(([label, href]) => {
            const isActive = current(href);
            return (
              <Link
                key={href}
                href={href}
                onNavigate={() => navigate(href)}
                aria-current={isActive ? (href.includes("#") ? "location" : "page") : undefined}
                className={`flex min-h-12 items-center text-base font-medium ${
                  isActive
                    ? "text-zinc-900"
                    : "text-zinc-600 hover:text-zinc-900"
                }`}
              >
                {label}
              </Link>
            );
          })}
        </div>
        <Link
          href="/download"
          onClick={() => setOpen(false)}
          className="mt-5 inline-flex min-h-12 w-full items-center justify-center gap-2 rounded-full bg-zinc-900 px-5 text-sm font-medium text-white transition-colors hover:bg-zinc-800"
        >
          <Download aria-hidden="true" className="size-4" />
          Download for Android
        </Link>
      </nav>
    </header>
  );
}
