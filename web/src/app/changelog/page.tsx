import { releases } from "@/lib/release";
import { pageMetadata } from "@/lib/metadata";
import { PageHeader } from "@/components/PageHeader";
import { ProductCatalog } from "@/components/ProductCatalog";

export const metadata = pageMetadata(
  "/changelog",
  "Changelog | HyperMusic",
  "Expand each HyperMusic release to see new features, improvements, and fixes."
);

export default function ChangelogPage() {
  return (
    <main id="main" tabIndex={-1} className="mx-auto min-h-[65vh] w-full max-w-7xl px-4 pb-16 pt-24 sm:px-6 sm:pb-20 sm:pt-32 lg:px-8">
      <PageHeader
        eyebrow="Updates"
        title="Changelog"
        description="Expand any version to see new features, improvements, and fixes."
        actionLabel="Browse releases"
        actionHref="/releases"
      />
      <section aria-label="HyperMusic release notes">
        <ProductCatalog releases={releases} />
      </section>
    </main>
  );
}
