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
    <main id="main" tabIndex={-1} className="mx-auto flex min-h-[70vh] w-full max-w-7xl items-center px-4 pb-20 pt-28 sm:px-6 lg:px-8">
      <Suspense fallback={null}>
        <OpenInAppCard siteOrigin={siteUrl} />
      </Suspense>
    </main>
  );
}
