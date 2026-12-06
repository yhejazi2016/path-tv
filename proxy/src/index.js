// Path TV stream proxy (Cloudflare Worker).
//
// Lets the https website play http-only streams (browsers block mixed content) and
// streams that need a specific User-Agent / Referer.
//
//   GET /?url=<stream url>[&ua=<user agent>][&ref=<referer>]
//
// Entry URLs are only accepted when their host is listed in the site's
// data/proxy-hosts.json (written by sync/sync.mjs), so this is not an open proxy.
// HLS playlists are rewritten so every segment / sub-playlist / key also goes through
// the proxy; those rewritten links carry an HMAC signature instead of being allow-listed.

const HOSTS_TTL_MS = 60 * 60 * 1000;
let hostsCache = { at: 0, set: null };

export default {
  async fetch(request, env) {
    const cors = {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
      "Access-Control-Allow-Headers": "Range, Content-Type",
      "Access-Control-Expose-Headers": "Content-Length, Content-Range",
    };
    if (request.method === "OPTIONS") return new Response(null, { headers: cors });
    if (request.method !== "GET" && request.method !== "HEAD") return text("Method not allowed", 405, cors);

    const q = new URL(request.url).searchParams;
    const target = q.get("url");
    if (!target) return text("Path TV proxy", 200, cors);

    let t;
    try {
      t = new URL(target);
    } catch {
      return text("Bad url", 400, cors);
    }
    if (t.protocol !== "http:" && t.protocol !== "https:") return text("Bad scheme", 400, cors);

    const ua = q.get("ua") || "";
    const ref = q.get("ref") || "";

    // Allowed if signed by us (a link from a rewritten playlist) or the host is allow-listed.
    const sig = q.get("s");
    const signedOk = sig && (await verify(env.SIGNING_KEY, sigPayload(target, ua, ref), sig));
    if (!signedOk) {
      const hosts = await allowedHosts(env);
      if (!hosts.has(t.host)) return text("Host not allowed", 403, cors);
    }

    const headers = new Headers();
    headers.set("User-Agent", ua || "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36");
    if (ref) {
      headers.set("Referer", ref);
      headers.set("Origin", new URL(ref).origin);
    }
    const range = request.headers.get("Range");
    if (range) headers.set("Range", range);

    let upstream, finalUrl;
    try {
      ({ res: upstream, url: finalUrl } = await fetchFollow(t.toString(), { method: request.method, headers }));
    } catch (e) {
      return text(`Upstream error: ${e.message}`, 502, cors);
    }

    const type = upstream.headers.get("Content-Type") || "";
    const looksPlaylist = /mpegurl/i.test(type) || /\.m3u8?(\?|$)/i.test(finalUrl) || /\.m3u8?(\?|$)/i.test(target);

    if (upstream.ok && looksPlaylist && request.method === "GET") {
      const body = await upstream.text();
      if (body.trimStart().startsWith("#EXTM3U")) {
        const origin = new URL(request.url).origin;
        const rewritten = await rewritePlaylist(body, finalUrl, { origin, ua, ref, key: env.SIGNING_KEY });
        return new Response(rewritten, {
          status: 200,
          headers: { ...cors, "Content-Type": "application/vnd.apple.mpegurl", "Cache-Control": "no-cache" },
        });
      }
      return new Response(body, { status: upstream.status, headers: { ...cors, "Content-Type": type } });
    }

    // Segments and everything else: stream straight through.
    const out = new Headers(cors);
    for (const h of ["Content-Type", "Content-Length", "Content-Range", "Accept-Ranges", "Cache-Control"]) {
      const v = upstream.headers.get(h);
      if (v) out.set(h, v);
    }
    return new Response(upstream.body, { status: upstream.status, headers: out });
  },
};

// Workers may not fetch bare IP addresses (error 1003), so reach them through sslip.io,
// a public DNS name that resolves "1.2.3.4.sslip.io" to 1.2.3.4. Redirects are followed by
// hand so a redirect to a bare IP gets the same treatment.
const IPV4 = /^\d{1,3}(\.\d{1,3}){3}$/;
function reachable(url) {
  const u = new URL(url);
  if (IPV4.test(u.hostname)) u.hostname = `${u.hostname}.sslip.io`;
  return u.toString();
}

async function fetchFollow(url, init) {
  let current = reachable(url);
  for (let hop = 0; hop < 6; hop++) {
    const res = await fetch(current, { ...init, redirect: "manual" });
    const loc = res.status >= 300 && res.status < 400 && res.headers.get("Location");
    if (!loc) {
      return { res, url: current };
    }
    current = reachable(new URL(loc, current).toString());
  }
  throw new Error("Too many redirects");
}

async function allowedHosts(env) {
  const now = Date.now();
  if (hostsCache.set && now - hostsCache.at < HOSTS_TTL_MS) return hostsCache.set;
  try {
    const res = await fetch(env.HOSTS_URL, { cf: { cacheTtl: 3600 } });
    if (res.ok) hostsCache = { at: now, set: new Set(await res.json()) };
  } catch {
    // keep the previous list on failure
  }
  return hostsCache.set ?? new Set();
}

async function rewritePlaylist(body, base, ctx) {
  const lines = body.split(/\r?\n/);
  const out = [];
  for (const line of lines) {
    if (!line) {
      out.push(line);
    } else if (line.startsWith("#")) {
      // Tags with URI="..." (keys, init segments, alternate renditions, i-frame playlists)
      const m = line.match(/URI="([^"]+)"/);
      if (m) out.push(line.replace(m[0], `URI="${await proxied(m[1], base, ctx)}"`));
      else out.push(line);
    } else {
      out.push(await proxied(line.trim(), base, ctx));
    }
  }
  return out.join("\n");
}

async function proxied(uri, base, { origin, ua, ref, key }) {
  const abs = new URL(uri, base).toString();
  const p = new URLSearchParams({ url: abs });
  if (ua) p.set("ua", ua);
  if (ref) p.set("ref", ref);
  p.set("s", await sign(key, sigPayload(abs, ua, ref)));
  return `${origin}/?${p}`;
}

const sigPayload = (url, ua, ref) => `${url}\n${ua}\n${ref}`;

async function hmacKey(secret) {
  return crypto.subtle.importKey("raw", new TextEncoder().encode(secret), { name: "HMAC", hash: "SHA-256" }, false, [
    "sign",
    "verify",
  ]);
}

async function sign(secret, data) {
  const mac = await crypto.subtle.sign("HMAC", await hmacKey(secret), new TextEncoder().encode(data));
  return b64url(new Uint8Array(mac).slice(0, 16));
}

async function verify(secret, data, sig) {
  if (!secret) return false;
  const expected = await sign(secret, data);
  if (expected.length !== sig.length) return false;
  let diff = 0;
  for (let i = 0; i < sig.length; i++) diff |= expected.charCodeAt(i) ^ sig.charCodeAt(i);
  return diff === 0;
}

function b64url(bytes) {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function text(msg, status, headers) {
  return new Response(msg, { status, headers: { ...headers, "Content-Type": "text/plain; charset=utf-8" } });
}
