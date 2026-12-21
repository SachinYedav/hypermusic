import { access, readFile } from "node:fs/promises";

const pages = [
  "index.html",
  "open.html",
  "download.html",
  "releases.html",
  "changelog.html",
  "privacy.html",
  "terms.html",
  "copyright.html",
  "404.html",
  "robots.txt",
  "sitemap.xml",
  "images/hypermusic-cover.jpg",
  "images/og-image.jpg",
  "images/apple-touch-icon.png",
  "images/icon-192.png",
  "images/icon-512.png",
  "site.webmanifest",
];

for (const page of pages) {
  await access(new URL("../out/" + page, import.meta.url));
}

const html = await readFile(new URL("../out/index.html", import.meta.url), "utf8");
if (!html.includes("An independent YouTube Music client.")) {
  throw new Error("Home hero content missing from exported HTML");
}
if (!html.includes("Designed for the way you actually listen.")) {
  throw new Error("Home features section missing from exported HTML");
}

const associations = JSON.parse(
  await readFile(new URL("../out/.well-known/assetlinks.json", import.meta.url), "utf8")
);
const releaseFeed = JSON.parse(
  await readFile(new URL("../../public/releases.json", import.meta.url), "utf8")
);
const signer = releaseFeed.releases[0]?.signerSha256?.match(/../g)?.join(":").toUpperCase();
const hasReleaseAssociation =
  signer &&
  associations.some(
    ({ relation, target }) =>
      relation?.includes("delegate_permission/common.handle_all_urls") &&
      target?.namespace === "android_app" &&
      target.package_name === "com.hypermusic" &&
      target.sha256_cert_fingerprints?.includes(signer)
  );
if (!hasReleaseAssociation) {
  throw new Error("Exported App Links must match the published Android signing certificate");
}

console.log("Verified static export: all public pages, homepage sections, and App Links exist.");
