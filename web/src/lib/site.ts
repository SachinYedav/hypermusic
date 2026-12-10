export const repository = "https://github.com/SachinYedav/hypermusic";

function readSiteUrl(origin: string) {
  const url = URL.canParse(origin) ? new URL(origin) : undefined;
  if (!/^https:\/\/[^/\\?#@\s]+\/?$/i.test(origin) || !url || url.port) {
    throw new Error("NEXT_PUBLIC_SITE_URL must be an HTTPS origin without a port, path, credentials, query, or fragment.");
  }
  return url.origin;
}

export const siteUrl = readSiteUrl(process.env.NEXT_PUBLIC_SITE_URL?.trim() || "https://gethypermusic.vercel.app");
