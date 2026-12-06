// Path TV — data sync
// Pulls the public iptv-org API, joins channels/streams/logos, drops blocked/NSFW/closed
// channels, and writes small per-country JSON files the web and Android apps read.
//
// Usage:  node sync/sync.mjs [outDir]        (default: web/public/data)
//         node sync/sync.mjs --check         (also probe each stream, slow)

import { mkdir, writeFile, rm, readdir } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { isPaidRestream } from "./blocklist.mjs";

const API = "https://iptv-org.github.io/api";
const here = path.dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const CHECK = args.includes("--check");
const outDir = path.resolve(args.find((a) => !a.startsWith("--")) ?? path.join(here, "..", "web", "public", "data"));

async function get(name) {
  const res = await fetch(`${API}/${name}.json`);
  if (!res.ok) throw new Error(`${name}: HTTP ${res.status}`);
  return res.json();
}

// Probe a stream URL. Returns true only when the link is certainly dead (gone, wrong
// address, refused). 403s, timeouts and TLS errors are kept: they are often geo-blocks
// or quirks of the checking machine, and the players fall back to the next source anyway.
const DEAD_STATUS = new Set([400, 404, 410]);
const DEAD_CODES = new Set(["ENOTFOUND", "ECONNREFUSED"]);
async function isDead(url, ua, referrer) {
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), 10000);
  try {
    const headers = {};
    if (ua) headers["user-agent"] = ua;
    if (referrer) headers.referer = referrer;
    const res = await fetch(url, { signal: ctrl.signal, headers, redirect: "follow" });
    if (DEAD_STATUS.has(res.status)) return true;
    if (res.ok && /\.m3u8?(\?|$)/i.test(url)) {
      const head = (await res.text()).slice(0, 1024);
      return !head.includes("#EXT"); // an HTML error page instead of a playlist
    }
    res.body?.cancel();
    return false;
  } catch (e) {
    return DEAD_CODES.has(e?.cause?.code);
  } finally {
    clearTimeout(t);
  }
}

async function pool(items, size, fn) {
  let i = 0;
  const workers = Array.from({ length: size }, async () => {
    while (i < items.length) {
      const idx = i++;
      await fn(items[idx], idx);
    }
  });
  await Promise.all(workers);
}

const QUALITY = (q) => parseInt(q ?? "0", 10) || 0;

async function main() {
  console.log("Downloading iptv-org API…");
  const [channels, streams, countries, categories, logos, blocklist] = await Promise.all(
    ["channels", "streams", "countries", "categories", "logos", "blocklist"].map(get),
  );

  const blocked = new Set(blocklist.map((b) => b.channel));
  const chById = new Map();
  for (const c of channels) {
    if (c.is_nsfw || c.closed || blocked.has(c.id)) continue;
    chById.set(c.id, c);
  }

  // Best logo per channel: prefer in-use, channel-level (no feed), then widest.
  const logoBy = new Map();
  for (const l of logos) {
    if (!l.url) continue;
    const prev = logoBy.get(l.channel);
    const score = (x) => (x.in_use ? 2 : 0) + (x.feed ? 0 : 1) + Math.min(x.width ?? 0, 1000) / 10000;
    if (!prev || score(l) > score(prev)) logoBy.set(l.channel, l);
  }

  // Group streams per channel; keep up to 3 sources ordered by quality (https first).
  const byChannel = new Map();
  for (const s of streams) {
    if (!s.channel || !chById.has(s.channel) || !s.url) continue;
    if (!byChannel.has(s.channel)) byChannel.set(s.channel, []);
    byChannel.get(s.channel).push(s);
  }

  let list = [];
  let paid = 0;
  for (const [id, ss] of byChannel) {
    const c = chById.get(id);
    // Skip unofficial restreams of subscription networks (see blocklist.mjs).
    if (isPaidRestream(c.name, ss.map((s) => s.url))) {
      paid++;
      continue;
    }
    ss.sort(
      (a, b) =>
        Number(b.url.startsWith("https")) - Number(a.url.startsWith("https")) || QUALITY(b.quality) - QUALITY(a.quality),
    );
    const sources = ss.slice(0, 3).map((s) => {
      const o = { url: s.url };
      if (s.quality) o.q = s.quality;
      if (s.user_agent) o.ua = s.user_agent;
      if (s.referrer) o.ref = s.referrer;
      if (s.labels?.length) o.labels = s.labels;
      return o;
    });
    list.push({
      id,
      name: c.name,
      country: c.country,
      categories: c.categories ?? [],
      logo: logoBy.get(id)?.url ?? null,
      website: c.website ?? null,
      sources,
    });
  }

  if (CHECK) {
    console.log(`Checking ${list.length} channels…`);
    let done = 0;
    let dropped = 0;
    await pool(list, 48, async (ch) => {
      const ok = [];
      for (const s of ch.sources) if (!(await isDead(s.url, s.ua, s.ref))) ok.push(s);
      if (ok.length < ch.sources.length) dropped += ch.sources.length - ok.length;
      ch.sources = ok;
      if (++done % 500 === 0) console.log(`  ${done}/${list.length}`);
    });
    const before = list.length;
    list = list.filter((c) => c.sources.length);
    console.log(`Dropped ${dropped} dead links; ${before - list.length} channels had none left.`);
  }

  list.sort((a, b) => a.name.localeCompare(b.name));

  // Write per-country files + index files.
  // Clear old files but keep the folders (on Windows a folder in use cannot be removed).
  await mkdir(path.join(outDir, "countries"), { recursive: true });
  for (const dir of [outDir, path.join(outDir, "countries")])
    for (const f of await readdir(dir, { withFileTypes: true }))
      if (f.isFile()) await rm(path.join(dir, f.name), { force: true });

  const byCountry = new Map();
  for (const ch of list) {
    if (!byCountry.has(ch.country)) byCountry.set(ch.country, []);
    byCountry.get(ch.country).push(ch);
  }

  const countryIndex = countries
    .filter((c) => byCountry.has(c.code))
    .map((c) => ({ code: c.code, name: c.name, flag: c.flag, count: byCountry.get(c.code).length }))
    .sort((a, b) => a.name.localeCompare(b.name));

  for (const [code, chs] of byCountry) {
    await writeFile(path.join(outDir, "countries", `${code}.json`), JSON.stringify(chs));
  }

  // Lightweight search index: id, name, country, logo, categories (no stream URLs).
  const search = list.map((c) => [c.id, c.name, c.country, c.logo, c.categories]);

  const usedCats = new Set(list.flatMap((c) => c.categories));
  await writeFile(path.join(outDir, "countries.json"), JSON.stringify(countryIndex));
  await writeFile(
    path.join(outDir, "categories.json"),
    JSON.stringify(categories.filter((c) => usedCats.has(c.id)).map((c) => ({ id: c.id, name: c.name }))),
  );
  await writeFile(path.join(outDir, "search.json"), JSON.stringify(search));

  // Hosts the stream proxy (proxy/) may fetch: sources a browser cannot play directly,
  // i.e. plain http, or needing a custom User-Agent / Referer.
  const proxyHosts = new Set();
  for (const ch of list)
    for (const s of ch.sources)
      if (s.url.startsWith("http:") || s.ua || s.ref) {
        try {
          proxyHosts.add(new URL(s.url).host);
        } catch {}
      }
  await writeFile(path.join(outDir, "proxy-hosts.json"), JSON.stringify([...proxyHosts].sort()));

  await writeFile(
    path.join(outDir, "meta.json"),
    JSON.stringify({ updated: new Date().toISOString(), channels: list.length, countries: countryIndex.length, checked: CHECK }),
  );

  console.log(`Skipped ${paid} restreams of paid networks.`);
  console.log(`Done: ${list.length} channels in ${countryIndex.length} countries → ${outDir}`);
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});
