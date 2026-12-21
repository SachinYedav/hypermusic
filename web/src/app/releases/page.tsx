import { releases } from "@/lib/release";
import { pageMetadata } from "@/lib/metadata";
import { PageHeader } from "@/components/PageHeader";
import { ProductVersionsTable } from "@/components/ProductVersionsTable";

export const metadata = pageMetadata(
  "/releases",
  "Releases | HyperMusic",
  "Browse previous HyperMusic versions — an independent YouTube Music client for Android — download APKs, and read release notes."
);

export default function ReleasesPage() {
  return (
    <main id="main" tabIndex={-1} className="mx-auto min-h-[65vh] w-full max-w-7xl px-4 pb-16 pt-24 sm:px-6 sm:pb-20 sm:pt-32 lg:px-8">
      <PageHeader
        eyebrow="Archive"
        title="Releases"
        description="Browse published versions of HyperMusic for Android, download any APK, or open its changelog."
        actionLabel="View changelog"
        actionHref="/changelog"
      />
      <section aria-label="Available HyperMusic versions">
        <ProductVersionsTable releases={releases} />
      </section>
    </main>
  );
}
