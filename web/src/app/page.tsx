import { Hero } from "@/components/Hero";
import { VideoShowcaseSection } from "@/components/VideoShowcaseSection";
import { FeatureBentoRows } from "@/components/FeatureBentoRows";
import { FeatureHighlightsCarousel } from "@/components/FeatureHighlightsCarousel";
import { WidgetsShowcase } from "@/components/WidgetsShowcase";
import { AboutSection } from "@/components/AboutSection";
import { FaqSection } from "@/components/FaqSection";
import { ReleasesSection } from "@/components/ReleasesSection";
import { pageMetadata } from "@/lib/metadata";
import { latestRelease } from "@/lib/release";
import { repository, siteUrl } from "@/lib/site";

const description =
  "HyperMusic is an independent, open-source YouTube Music client for Android. Stream music and podcasts, switch to video, identify songs nearby, follow synced lyrics, and listen offline — no account and no in-app ads.";

export const metadata = pageMetadata(
  "/",
  "HyperMusic — Open-source YouTube Music client for Android",
  description
);

export default function Home() {
  const schema = siteUrl
    ? {
        "@context": "https://schema.org",
        "@graph": [
          { "@type": "WebSite", name: "HyperMusic", url: siteUrl },
          {
            "@type": "MobileApplication",
            name: "HyperMusic",
            description,
            applicationCategory: "MultimediaApplication",
            operatingSystem: "Android 8.0 or later",
            url: new URL("/releases", siteUrl).href,
            license: `${repository}/blob/main/LICENSE`,
            ...(latestRelease
              ? {
                  downloadUrl: latestRelease.apk.url,
                  softwareVersion: latestRelease.version,
                }
              : {}),
          },
        ],
      }
    : undefined;

  return (
    <main id="main" tabIndex={-1}>
      {schema && (
        <script
          type="application/ld+json"
          dangerouslySetInnerHTML={{
            __html: JSON.stringify(schema).replace(/</g, "\\u003c"),
          }}
        />
      )}
      <Hero version={latestRelease?.version} />
      <VideoShowcaseSection />
      <FeatureBentoRows />
      <FeatureHighlightsCarousel />
      <WidgetsShowcase />
      <AboutSection />
      <FaqSection />
      <ReleasesSection />
    </main>
  );
}
