import type { Metadata } from "next";
import { siteUrl } from "./site";

export function pageMetadata(path: string, title: string, description: string): Metadata {
  const url = siteUrl ? (path === "/" ? siteUrl : new URL(path, siteUrl).href) : undefined;
  const images = siteUrl
    ? [
        {
          url: new URL("/images/og-image.jpg", siteUrl).href,
          width: 1200,
          height: 630,
          alt: "HyperMusic, an independent open-source YouTube Music client for Android, showing Speed Dial, audio and video player, and shareable synced lyrics card",
        },
      ]
    : undefined;

  return {
    title,
    description,
    alternates: url ? { canonical: url } : undefined,
    openGraph: { type: "website", siteName: "HyperMusic", title, description, url, images },
    twitter: { card: "summary_large_image", title, description, images },
  };
}
