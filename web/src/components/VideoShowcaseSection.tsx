"use client";

import { useEffect, useRef, useState } from "react";
import { Pause, Play } from "lucide-react";

export function VideoShowcaseSection() {
  const sectionRef = useRef<HTMLElement>(null);
  const frameRef = useRef<HTMLDivElement>(null);
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const videoRef = useRef<HTMLVideoElement>(null);
  const pausedRef = useRef(false);
  const elapsedRef = useRef(0);
  const syncCanvasRef = useRef<(() => void) | null>(null);
  const [paused, setPaused] = useState(false);

  // Scroll-scrubbed scale-in moment confined to this section, written directly via ref.
  useEffect(() => {
    const section = sectionRef.current;
    const frame = frameRef.current;
    if (!section || !frame) return;

    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      frame.style.transform = "scale(1)";
      return;
    }

    let raf = 0;

    const update = () => {
      raf = 0;
      const rect = section.getBoundingClientRect();
      const vh = window.innerHeight || 1;
      const raw = (vh - rect.top) / (vh * 0.88);
      const t = Math.max(0, Math.min(1, raw));
      const eased = 1 - (1 - t) * (1 - t);
      const scale = 0.91 + eased * 0.09;
      frame.style.transform = `scale(${scale.toFixed(4)})`;
    };

    const onScroll = () => {
      if (!raf) raf = window.requestAnimationFrame(update);
    };

    update();
    window.addEventListener("scroll", onScroll, { passive: true });
    window.addEventListener("resize", onScroll, { passive: true });

    return () => {
      if (raf) window.cancelAnimationFrame(raf);
      window.removeEventListener("scroll", onScroll);
      window.removeEventListener("resize", onScroll);
    };
  }, []);

  useEffect(() => {
    const canvas = canvasRef.current;
    const ctx = canvas?.getContext("2d");
    if (!canvas || !ctx) return;

    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    const blooms = [
      { rgb: "84, 82, 222", offset: -2.3 },
      { rgb: "168, 66, 130", offset: -0.35 },
      { rgb: "209, 69, 88", offset: 0.85 },
    ] as const;
    let visible = false;
    let raf = 0;
    let lastFrame = 0;
    let activeStart = performance.now();

    const resize = () => {
      const rect = canvas.getBoundingClientRect();
      if (!rect.width || !rect.height) return;
      const dpr = Math.min(window.devicePixelRatio || 1, 1.5);
      const width = Math.round(rect.width * dpr);
      const height = Math.round(rect.height * dpr);
      if (canvas.width === width && canvas.height === height) return;
      canvas.width = width;
      canvas.height = height;
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };

    const draw = (elapsed: number) => {
      const rect = canvas.getBoundingClientRect();
      const w = rect.width;
      const h = rect.height;
      if (!w || !h) return;

      const angle = (elapsed / 18000) * Math.PI * 2;
      const cx = w * 0.5;
      const cy = h * 0.5;
      const rx = w * 0.28;
      const ry = h * 0.24;
      const radius = Math.max(w, h) * 0.86;

      ctx.fillStyle = "#63366f";
      ctx.fillRect(0, 0, w, h);
      for (const bloom of blooms) {
        const bx = cx + Math.cos(angle + bloom.offset) * rx;
        const by = cy + Math.sin(angle + bloom.offset) * ry;
        const gradient = ctx.createRadialGradient(bx, by, 0, bx, by, radius);
        gradient.addColorStop(0, `rgba(${bloom.rgb}, 0.62)`);
        gradient.addColorStop(0.55, `rgba(${bloom.rgb}, 0.28)`);
        gradient.addColorStop(1, `rgba(${bloom.rgb}, 0)`);
        ctx.fillStyle = gradient;
        ctx.beginPath();
        ctx.arc(bx, by, radius, 0, Math.PI * 2);
        ctx.fill();
      }
    };

    const animate = (now: number) => {
      raf = 0;
      if (!visible || reduced || pausedRef.current) return;
      if (now - lastFrame >= 1000 / 30) {
        elapsedRef.current += now - activeStart;
        activeStart = now;
        lastFrame = now;
        draw(elapsedRef.current);
      }
      raf = window.requestAnimationFrame(animate);
    };

    const sync = () => {
      window.cancelAnimationFrame(raf);
      raf = 0;
      if (!visible) return;
      resize();
      if (reduced || pausedRef.current) {
        draw(elapsedRef.current);
      } else {
        activeStart = performance.now();
        lastFrame = 0;
        draw(elapsedRef.current);
        raf = window.requestAnimationFrame(animate);
      }
    };
    syncCanvasRef.current = sync;

    const resizeObserver = new ResizeObserver(() => {
      resize();
      if (visible && (reduced || pausedRef.current)) draw(elapsedRef.current);
    });
    resizeObserver.observe(canvas);

    const intersectionObserver = new IntersectionObserver(([entry]) => {
      visible = entry.isIntersecting;
      sync();
    });
    intersectionObserver.observe(canvas);

    return () => {
      syncCanvasRef.current = null;
      window.cancelAnimationFrame(raf);
      resizeObserver.disconnect();
      intersectionObserver.disconnect();
    };
  }, []);

  useEffect(() => {
    pausedRef.current = paused;
    syncCanvasRef.current?.();
  }, [paused]);

  useEffect(() => {
    const video = videoRef.current;
    if (!video) return;
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      video.pause();
      setPaused(true);
      return;
    }
    video.play().catch(() => {
      setPaused(true);
    });
  }, []);

  const togglePlayback = () => {
    const video = videoRef.current;
    if (!video) return;
    if (video.paused) {
      video.play().then(() => setPaused(false)).catch(() => setPaused(true));
    } else {
      video.pause();
      setPaused(true);
    }
  };

  return (
    <section
      ref={sectionRef}
      data-moment="showcase-expand"
      aria-label="Product showcase"
      className="bg-[#f7f7f8] px-3 pb-14 sm:px-6 sm:pb-24 lg:px-8"
    >
      <div className="mx-auto w-full max-w-345">
        <div
          ref={frameRef}
          className="relative flex min-h-[68vh] origin-center flex-col items-center justify-center overflow-hidden rounded-[1.75rem] border border-white/15 bg-[#63366f] px-5 pb-20 pt-10 shadow-2xl shadow-zinc-950/20 sm:min-h-[82vh] sm:rounded-[2.5rem] sm:px-10 sm:py-14 lg:min-h-[88vh]"
        >
          <canvas
            ref={canvasRef}
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 block size-full"
          />
          <div
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 bg-linear-to-t from-black/25 via-transparent to-black/15"
          />

          <div className="relative z-10 flex w-full max-w-5xl flex-col items-center justify-center gap-10 lg:flex-row lg:justify-between lg:gap-14">
            <div className="max-w-md text-center lg:text-left">
              <p className="inline-flex items-center gap-2 rounded-full border border-white/25 bg-black/15 px-3.5 py-1 text-xs font-medium text-white backdrop-blur-md">
                <span aria-hidden="true" className="size-1.5 rounded-full bg-white" />
                Now playing
              </p>
              <h2 className="mt-5 text-[clamp(1.9rem,3.6vw,3rem)] font-semibold leading-[1.06] tracking-[-0.035em] text-white">
                Everything you need while a song plays.
              </h2>
              <p className="mt-4 text-sm leading-relaxed text-white/85 sm:text-base">
                Read synced lyrics over the artwork, shape what plays next, and keep the track going without jumping between screens.
              </p>
            </div>

            <div className="relative mx-auto w-full max-w-65 overflow-hidden rounded-[1.6rem] border-4 border-white/15 bg-black shadow-[0_32px_90px_-18px_rgba(0,0,0,0.65)] sm:max-w-77.5 sm:rounded-4xl sm:border-[5px] lg:mx-0">
              <video
                ref={videoRef}
                src="/videos/hero-main-loop.mp4"
                poster="/videos/hero-main-poster.webp"
                muted
                loop
                playsInline
                preload="metadata"
                width={720}
                height={1642}
                aria-label="HyperMusic Android app walkthrough showing the player, synced lyrics, and queue filters"
                className="block aspect-720/1642 h-auto w-full object-cover"
              />
            </div>
          </div>

          <button
            type="button"
            onClick={togglePlayback}
            aria-label={paused ? "Play preview" : "Pause preview"}
            className="absolute bottom-5 right-5 z-20 inline-flex min-h-10 items-center gap-2 rounded-full border border-white/25 bg-black/30 px-4 text-xs font-medium text-white backdrop-blur-md transition-colors hover:bg-black/45 sm:bottom-7 sm:right-7"
          >
            {paused ? (
              <Play aria-hidden="true" className="size-3.5" fill="currentColor" />
            ) : (
              <Pause aria-hidden="true" className="size-3.5" fill="currentColor" />
            )}
            <span>{paused ? "Play" : "Pause"}</span>
          </button>
        </div>
      </div>
    </section>
  );
}
