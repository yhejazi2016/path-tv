"use client";

import Hls from "hls.js";
import { useEffect, useRef, useState } from "react";
import type { Channel } from "@/lib/data";

type Status = "loading" | "playing" | "error" | "insecure";

// Mount with key={channel.id} so source state resets per channel.
export default function Player({ channel, onClose }: { channel: Channel; onClose: () => void }) {
  const videoRef = useRef<HTMLVideoElement>(null);
  const [idx, setIdx] = useState(0);
  const [playingAt, setPlayingAt] = useState<number | null>(null);

  // Browsers block http media on https pages (mixed content): skip those sources.
  const secure = typeof location !== "undefined" && location.protocol === "https:";
  const playable = (url: string) => !(secure && url.startsWith("http:"));
  const n = channel.sources.length;
  let eff = idx;
  while (eff < n && !playable(channel.sources[eff].url)) eff++;

  const status: Status =
    eff >= n
      ? channel.sources.every((s) => !playable(s.url)) && n > 0
        ? "insecure"
        : "error"
      : playingAt === eff
        ? "playing"
        : "loading";

  useEffect(() => {
    const video = videoRef.current;
    const src = channel.sources[eff];
    if (!video || !src) return;

    let hls: Hls | null = null;
    let failed = false;
    const fail = () => {
      if (failed) return;
      failed = true;
      setIdx(eff + 1);
    };
    const onPlaying = () => setPlayingAt(eff);
    video.addEventListener("playing", onPlaying);
    video.addEventListener("error", fail);

    // Give up on a source that never starts.
    const timer = setTimeout(() => {
      if (video.readyState < 2) fail();
    }, 20000);

    const isHls = /\.m3u8(\?|$)/i.test(src.url) || !/\.(mp4|webm|mp3|aac)(\?|$)/i.test(src.url);
    if (isHls && Hls.isSupported()) {
      hls = new Hls({ enableWorker: true, lowLatencyMode: true, manifestLoadingMaxRetry: 2 });
      hls.on(Hls.Events.ERROR, (_e, data) => {
        if (data.fatal) fail();
      });
      hls.loadSource(src.url);
      hls.attachMedia(video);
    } else {
      video.src = src.url; // Safari plays HLS natively
    }
    video.play().catch(() => {
      /* autoplay may be blocked; user can press play */
    });

    return () => {
      clearTimeout(timer);
      video.removeEventListener("playing", onPlaying);
      video.removeEventListener("error", fail);
      hls?.destroy();
      video.removeAttribute("src");
      video.load();
    };
  }, [channel, eff]);

  return (
    <div className="relative aspect-video w-full overflow-hidden rounded-2xl bg-black shadow-2xl ring-1 ring-white/10">
      <video ref={videoRef} className="h-full w-full" controls playsInline autoPlay />

      {status === "loading" && (
        <Overlay>
          <div className="h-10 w-10 animate-spin rounded-full border-4 border-white/20 border-t-emerald-400" />
          <p className="mt-3 text-sm text-white/70">جاري التحميل…</p>
        </Overlay>
      )}
      {status === "error" && (
        <Overlay>
          <p className="text-lg font-semibold">تعذّر تشغيل هذه القناة</p>
          <p className="mt-1 max-w-sm text-center text-sm text-white/60">
            قد يكون البث متوقفاً حالياً أو محجوباً في منطقتك. جرّب قناة أخرى.
          </p>
          <div className="mt-4 flex gap-2">
            <button
              onClick={() => setIdx(0)}
              className="rounded-full bg-white/10 px-5 py-2 text-sm hover:bg-white/20"
            >
              إعادة المحاولة
            </button>
            <button onClick={onClose} className="rounded-full bg-emerald-500 px-5 py-2 text-sm text-black hover:bg-emerald-400">
              الرجوع للرئيسية
            </button>
          </div>
        </Overlay>
      )}
      {status === "insecure" && (
        <Overlay>
          <p className="text-lg font-semibold">هذه القناة تعمل في تطبيق أندرويد فقط</p>
          <p className="mt-1 max-w-sm text-center text-sm text-white/60">
            رابط البث غير آمن (http) والمتصفح يمنع تشغيله داخل موقع آمن.
          </p>
          <button onClick={onClose} className="mt-4 rounded-full bg-emerald-500 px-5 py-2 text-sm text-black hover:bg-emerald-400">
            الرجوع للرئيسية
          </button>
        </Overlay>
      )}

      <button
        onClick={onClose}
        title="إغلاق"
        aria-label="إغلاق المشغّل"
        className="absolute right-3 top-3 z-10 flex h-9 w-9 items-center justify-center rounded-full bg-black/60 text-lg text-white backdrop-blur hover:bg-black/80"
      >
        ✕
      </button>

      {channel.sources.length > 1 && (
        <div className="absolute left-3 top-3 flex gap-1">
          {channel.sources.map((s, i) => (
            <button
              key={i}
              onClick={() => setIdx(i)}
              title={s.url}
              className={`rounded-md px-2 py-0.5 text-xs backdrop-blur ${
                i === eff ? "bg-emerald-500 text-black" : "bg-black/60 text-white/80 hover:bg-black/80"
              }`}
            >
              {s.q ?? `مصدر ${i + 1}`}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}

function Overlay({ children }: { children: React.ReactNode }) {
  return (
    <div className="pointer-events-none absolute inset-0 flex flex-col items-center justify-center bg-black/70 text-white [&_button]:pointer-events-auto">
      {children}
    </div>
  );
}
