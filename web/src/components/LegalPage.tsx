import Link from "next/link";
import { ArrowUpRight, ChevronDown } from "lucide-react";
import { ResourceText, type ResourceLink } from "./ResourceText";
import references from "../../../legal/references.json";

const LEGAL_DOCS = [
  { href: "/privacy", label: "Privacy Policy" },
  { href: "/terms", label: "Terms of Use" },
  { href: "/copyright", label: "Copyright & Contact" },
] as const;

type LegalPath = (typeof LEGAL_DOCS)[number]["href"];

interface LegalPageProps {
  activePath: LegalPath;
  document: {
    title: string;
    lastUpdated: string;
    sections: { title: string; paragraphs: string[] }[];
  };
  description: string;
}

export function LegalPage({ activePath, document, description }: LegalPageProps) {
  const links = (references as Record<string, ResourceLink[]>)[document.title] ?? [];
  const otherDocs = LEGAL_DOCS.filter((doc) => doc.href !== activePath);

  return (
    <main
      id="main"
      tabIndex={-1}
      className="mx-auto min-h-[65vh] w-full max-w-7xl px-4 pb-16 pt-24 sm:px-6 sm:pb-24 sm:pt-32 lg:px-8"
    >
      <header className="mb-8 border-b border-zinc-200/90 pb-8 sm:mb-12 sm:pb-10">
        <p className="font-mono text-xs text-zinc-500">Updated {document.lastUpdated}</p>
        <h1 className="mt-3 text-[clamp(2.25rem,4.5vw,3.5rem)] font-semibold leading-[1.06] tracking-[-0.04em] text-zinc-900">
          {document.title}
        </h1>
        <p className="mt-4 max-w-2xl text-base leading-relaxed text-zinc-600 sm:text-lg">
          {description}
        </p>
      </header>

      <div className="grid gap-8 lg:grid-cols-[15rem_minmax(0,1fr)] lg:items-start lg:gap-16">
        <aside className="lg:sticky lg:top-24">
          <details className="group border-b border-zinc-200/90 pb-4 lg:hidden">
            <summary className="flex min-h-10 cursor-pointer list-none items-center justify-between text-xs font-semibold text-zinc-900 [&::-webkit-details-marker]:hidden">
              <span>On this page</span>
              <ChevronDown
                aria-hidden="true"
                className="size-4 text-zinc-400 transition-transform duration-200 motion-safe:group-open:rotate-180"
              />
            </summary>
            <ol className="mt-3 space-y-2 text-sm text-zinc-600">
              {document.sections.map((section, index) => (
                <li key={section.title}>
                  <a
                    href={`#legal-${index + 1}`}
                    className="block py-0.5 leading-snug transition-colors hover:text-zinc-900"
                  >
                    {section.title}
                  </a>
                </li>
              ))}
            </ol>
          </details>

          <nav aria-label={`${document.title} sections`} className="hidden lg:block">
            <p className="mb-3 text-xs font-semibold text-zinc-900">On this page</p>
            <ol className="space-y-2 border-l border-zinc-200/90 pl-4 text-xs text-zinc-600">
              {document.sections.map((section, index) => (
                <li key={section.title}>
                  <a
                    href={`#legal-${index + 1}`}
                    className="block py-0.5 leading-snug transition-colors hover:text-zinc-900"
                  >
                    {section.title}
                  </a>
                </li>
              ))}
            </ol>
          </nav>
        </aside>

        <article className="max-w-[70ch]">
          <div className="space-y-9 sm:space-y-11">
            {document.sections.map((section, index) => (
              <section
                key={section.title}
                aria-labelledby={`legal-${index + 1}`}
                className={`scroll-mt-24 ${index === 0 ? "" : "border-t border-zinc-200/80 pt-9 sm:pt-11"}`}
              >
                <h2
                  id={`legal-${index + 1}`}
                  className="text-xl font-semibold tracking-tight text-zinc-900 sm:text-2xl"
                >
                  {section.title}
                </h2>
                <div className="mt-4 space-y-4">
                  {section.paragraphs.map((paragraph) => (
                    <p key={paragraph} className="text-[15px] leading-[1.78] text-zinc-600">
                      <ResourceText text={paragraph} links={links} />
                    </p>
                  ))}
                </div>
              </section>
            ))}
          </div>

          <nav
            aria-label="Related legal documents"
            className="mt-12 flex flex-wrap items-center gap-x-6 gap-y-3 border-t border-zinc-200/90 pt-8 text-sm"
          >
            <span className="text-xs font-medium text-zinc-500">Related documents</span>
            {otherDocs.map((doc) => (
              <Link
                key={doc.href}
                href={doc.href}
                className="inline-flex items-center gap-1 font-medium text-zinc-900 transition-colors hover:text-zinc-600"
              >
                {doc.label}
                <ArrowUpRight aria-hidden="true" className="size-3.5 text-zinc-500" />
              </Link>
            ))}
          </nav>
        </article>
      </div>
    </main>
  );
}
