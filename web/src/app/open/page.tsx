import { Suspense } from "react";
import { OpenInAppCard } from "@/components/OpenInAppCard";
import { pageMetadata } from "@/lib/metadata";
import { siteUrl } from "@/lib/site";

export const metadata = pageMetadata(
  "/open",
  "Listen on HyperMusic",
  "Open shared music, podcasts, and creator profiles in HyperMusic for Android."
);

export default function OpenPage() {
  return (
    <main id="main" tabIndex={-1} className="page-shell page-content">
      <Suspense fallback={null}>
        <OpenInAppCard siteOrigin={siteUrl} />
      </Suspense>
    </main>
  );
}
