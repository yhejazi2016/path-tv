"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import Player from "./Player";
import {
  catName,
  countryName,
  loadChannels,
  loadCountries,
  loadSearch,
  type Channel,
  type Country,
  type SearchRow,
} from "@/lib/data";
import { useStored } from "@/lib/store";

type View = "country" | "favorites" | "recent";
const PAGE = 120;

export default function App() {
  const [countries, setCountries] = useState<Country[]>([]);
  const [savedCountry, setCountry, countryReady] = useStored<string | null>("ptv.country", null);
  const [loaded, setLoaded] = useState<{ code: string; list: Channel[] } | null>(null);
  const [current, setCurrent] = useStored<Channel | null>("ptv.current", null);
  const [favorites, setFavorites] = useStored<Channel[]>("ptv.favorites", []);
  const [recent, setRecent] = useStored<Channel[]>("ptv.recent", []);
  const [view, setView] = useState<View>("country");
  const [category, setCategory] = useState<string | null>(null);
  const [countryFilter, setCountryFilter] = useState("");
  const [limit, setLimit] = useState(PAGE);
  const [drawer, setDrawer] = useState(false);
  const [loadError, setLoadError] = useState(false);

  // Countries index + default country from browser locale.
  useEffect(() => {
    loadCountries()
      .then(setCountries)
      .catch(() => setLoadError(true));
  }, []);

  // Saved country, else the browser's region, else Saudi Arabia. Countries load client-side
  // only, so navigator is never read during server render.
  let country = savedCountry;
  if (!country && countryReady && countries.length) {
    const region = navigator.language.split("-")[1]?.toUpperCase();
    country = (countries.find((c) => c.code === region) ?? countries.find((c) => c.code === "SA") ?? countries[0]).code;
  }

  useEffect(() => {
    if (!country) return;
    let live = true;
    loadChannels(country)
      .then((list) => live && setLoaded({ code: country, list }))
      .catch(() => live && setLoaded({ code: country, list: [] }));
    return () => {
      live = false;
    };
  }, [country]);

  const channels = loaded && loaded.code === country ? loaded.list : null;

  const play = (ch: Channel) => {
    setCurrent(ch);
    setRecent((r) => [ch, ...r.filter((x) => x.id !== ch.id)].slice(0, 30));
    window.scrollTo({ top: 0, behavior: "smooth" });
  };

  const goHome = () => {
    setCurrent(null);
    showView("country");
    setDrawer(false);
    window.scrollTo({ top: 0, behavior: "smooth" });
  };

  const isFav = (id: string) => favorites.some((f) => f.id === id);
  const toggleFav = (ch: Channel) =>
    setFavorites((f) => (f.some((x) => x.id === ch.id) ? f.filter((x) => x.id !== ch.id) : [ch, ...f]));

  const list = useMemo(
    () => (view === "favorites" ? favorites : view === "recent" ? recent : (channels ?? [])),
    [view, favorites, recent, channels],
  );
  const categories = useMemo(() => {
    const counts = new Map<string, number>();
    for (const c of list) for (const k of c.categories) counts.set(k, (counts.get(k) ?? 0) + 1);
    return [...counts.entries()].sort((a, b) => b[1] - a[1]);
  }, [list]);
  const shown = category ? list.filter((c) => c.categories.includes(category)) : list;

  const filteredCountries = useMemo(() => {
    const q = countryFilter.trim().toLowerCase();
    if (!q) return countries;
    return countries.filter(
      (c) => c.name.toLowerCase().includes(q) || countryName(c.code, c.name).includes(q) || c.code.toLowerCase() === q,
    );
  }, [countries, countryFilter]);

  const currentCountry = countries.find((c) => c.code === country);

  const chooseCountry = (code: string) => {
    setCountry(code);
    showView("country");
    setDrawer(false);
  };

  const showView = (v: View) => {
    setView(v);
    setCategory(null);
    setLimit(PAGE);
  };

  return (
    <div className="flex min-h-screen flex-col">
      {/* Header */}
      <header className="sticky top-0 z-30 border-b border-white/10 bg-[#0b0f17]/90 backdrop-blur">
        <div className="mx-auto flex max-w-[1600px] items-center gap-3 px-4 py-3">
          <button
            onClick={() => setDrawer(true)}
            className="rounded-lg p-2 hover:bg-white/10 lg:hidden"
            aria-label="الدول"
          >
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
              <path d="M4 6h16M4 12h16M4 18h16" />
            </svg>
          </button>
          <button
            onClick={goHome}
            title="الرئيسية"
            className="flex items-center gap-2 text-xl font-extrabold transition hover:opacity-80"
          >
            <span className="rounded-lg bg-emerald-500 px-2 py-0.5 text-black">Path</span>
            <span>TV</span>
          </button>
          <nav className="mx-2 hidden gap-1 rounded-full bg-white/5 p-1 text-sm md:flex">
            <Tab active={view === "country"} onClick={() => showView("country")}>
              القنوات
            </Tab>
            <Tab active={view === "favorites"} onClick={() => showView("favorites")}>
              المفضلة {favorites.length > 0 && <span className="opacity-60">({favorites.length})</span>}
            </Tab>
            <Tab active={view === "recent"} onClick={() => showView("recent")}>
              شوهدت مؤخراً
            </Tab>
          </nav>
          <div className="flex-1" />
          <SearchBox
            onPick={async (row) => {
              const chs = await loadChannels(row[2]);
              const ch = chs.find((c) => c.id === row[0]);
              if (ch) {
                setCountry(row[2]);
                showView("country");
                play(ch);
              }
            }}
          />
        </div>
        <nav className="flex gap-1 px-4 pb-2 text-sm md:hidden">
          <Tab active={view === "country"} onClick={() => showView("country")}>
            القنوات
          </Tab>
          <Tab active={view === "favorites"} onClick={() => showView("favorites")}>
            المفضلة
          </Tab>
          <Tab active={view === "recent"} onClick={() => showView("recent")}>
            مؤخراً
          </Tab>
        </nav>
      </header>

      <div className="mx-auto flex w-full max-w-[1600px] flex-1">
        {/* Countries sidebar (right side in RTL) */}
        {drawer && <div className="fixed inset-0 z-40 bg-black/60 lg:hidden" onClick={() => setDrawer(false)} />}
        <aside
          className={`fixed inset-y-0 right-0 z-50 flex w-72 flex-col border-l border-white/10 bg-[#0e131d] transition-transform lg:sticky lg:top-[61px] lg:z-0 lg:h-[calc(100vh-61px)] lg:translate-x-0 ${
            drawer ? "translate-x-0" : "translate-x-full"
          }`}
        >
          <div className="border-b border-white/10 p-3">
            <p className="mb-2 px-1 text-sm font-semibold text-white/60">اختر دولة</p>
            <input
              value={countryFilter}
              onChange={(e) => setCountryFilter(e.target.value)}
              placeholder="ابحث عن دولة…"
              className="w-full rounded-lg bg-white/5 px-3 py-2 text-sm outline-none ring-1 ring-white/10 focus:ring-emerald-500"
            />
          </div>
          <ul className="flex-1 overflow-y-auto p-2">
            {filteredCountries.map((c) => (
              <li key={c.code}>
                <button
                  onClick={() => chooseCountry(c.code)}
                  className={`flex w-full items-center gap-3 rounded-lg px-3 py-2 text-right text-sm transition ${
                    c.code === country && view === "country" ? "bg-emerald-500/15 text-emerald-300" : "hover:bg-white/5"
                  }`}
                >
                  <Flag code={c.code} />
                  <span className="flex-1 truncate">{countryName(c.code, c.name)}</span>
                  <span className="text-xs text-white/40">{c.count}</span>
                </button>
              </li>
            ))}
            {loadError && <li className="p-3 text-sm text-red-400">تعذّر تحميل البيانات. شغّل npm run sync.</li>}
          </ul>
        </aside>

        {/* Main */}
        <main className="min-w-0 flex-1 p-4 lg:p-6">
          {current ? (
            <section className="mb-6">
              <Player key={current.id} channel={current} onClose={goHome} />
              <div className="mt-3 flex items-center gap-3">
                <Logo src={current.logo} name={current.name} size="h-12 w-12" />
                <div className="min-w-0 flex-1">
                  <h1 className="truncate text-lg font-bold">{current.name}</h1>
                  <p className="text-sm text-white/50">
                    {countryName(current.country, current.country)}
                    {current.categories.length > 0 && " · " + current.categories.map(catName).join("، ")}
                  </p>
                </div>
                <button
                  onClick={() => toggleFav(current)}
                  className={`rounded-full px-4 py-2 text-sm ring-1 transition ${
                    isFav(current.id)
                      ? "bg-amber-400 text-black ring-amber-400"
                      : "ring-white/20 hover:bg-white/10"
                  }`}
                >
                  {isFav(current.id) ? "★ في المفضلة" : "☆ أضف للمفضلة"}
                </button>
              </div>
            </section>
          ) : (
            <section className="mb-6 rounded-2xl bg-gradient-to-l from-emerald-500/20 to-sky-500/10 p-8 ring-1 ring-white/10">
              <h1 className="text-2xl font-extrabold md:text-3xl">شاهد قنوات العالم مجاناً</h1>
              <p className="mt-2 text-white/70">
                أكثر من 10,000 قناة بث مباشر مجانية من {countries.length || "180"} دولة. اختر دولة ثم قناة للبدء.
              </p>
            </section>
          )}

          {/* List header */}
          <div className="mb-3 flex items-center gap-2">
            <h2 className="text-lg font-bold">
              {view === "favorites"
                ? "المفضلة"
                : view === "recent"
                  ? "شوهدت مؤخراً"
                  : currentCountry
                    ? (
                        <span className="flex items-center gap-2">
                          <Flag code={currentCountry.code} />
                          {countryName(currentCountry.code, currentCountry.name)}
                        </span>
                      )
                    : "القنوات"}
            </h2>
            <span className="text-sm text-white/40">{shown.length} قناة</span>
          </div>

          {categories.length > 1 && (
            <div className="mb-4 flex gap-2 overflow-x-auto pb-1">
              <Chip active={!category} onClick={() => setCategory(null)}>
                الكل
              </Chip>
              {categories.map(([id, n]) => (
                <Chip key={id} active={category === id} onClick={() => setCategory(id)}>
                  {catName(id)} <span className="opacity-50">{n}</span>
                </Chip>
              ))}
            </div>
          )}

          {view === "country" && channels === null ? (
            <Grid>
              {Array.from({ length: 18 }, (_, i) => (
                <div key={i} className="h-36 animate-pulse rounded-xl bg-white/5" />
              ))}
            </Grid>
          ) : shown.length === 0 ? (
            <p className="py-16 text-center text-white/40">
              {view === "favorites" ? "لم تضف أي قناة للمفضلة بعد." : "لا توجد قنوات."}
            </p>
          ) : (
            <>
              <Grid>
                {shown.slice(0, limit).map((ch) => (
                  <ChannelCard
                    key={ch.id}
                    ch={ch}
                    active={current?.id === ch.id}
                    fav={isFav(ch.id)}
                    onPlay={() => play(ch)}
                    onFav={() => toggleFav(ch)}
                  />
                ))}
              </Grid>
              {shown.length > limit && (
                <div className="mt-6 text-center">
                  <button
                    onClick={() => setLimit((l) => l + PAGE)}
                    className="rounded-full bg-white/10 px-6 py-2 text-sm hover:bg-white/20"
                  >
                    عرض المزيد ({shown.length - limit})
                  </button>
                </div>
              )}
            </>
          )}

          <footer className="mt-12 border-t border-white/10 pt-6 text-xs leading-6 text-white/40">
            Path TV لا يستضيف أي محتوى. جميع الروابط بثّ مجاني متاح للعموم من مصادر مفتوحة (iptv-org). لطلب إزالة
            قناة تواصل معنا.
          </footer>
        </main>
      </div>
    </div>
  );
}

function Flag({ code }: { code: string }) {
  return (
    // eslint-disable-next-line @next/next/no-img-element
    <img
      src={`https://flagcdn.com/w40/${code.toLowerCase()}.png`}
      alt=""
      loading="lazy"
      className="h-4 w-6 shrink-0 rounded-sm object-cover ring-1 ring-white/10"
    />
  );
}

function Tab({ active, onClick, children }: { active: boolean; onClick: () => void; children: React.ReactNode }) {
  return (
    <button
      onClick={onClick}
      className={`rounded-full px-4 py-1.5 transition ${active ? "bg-white text-black" : "text-white/70 hover:text-white"}`}
    >
      {children}
    </button>
  );
}

function Chip({ active, onClick, children }: { active: boolean; onClick: () => void; children: React.ReactNode }) {
  return (
    <button
      onClick={onClick}
      className={`shrink-0 rounded-full px-3 py-1 text-sm ring-1 transition ${
        active ? "bg-emerald-500 text-black ring-emerald-500" : "ring-white/15 hover:bg-white/5"
      }`}
    >
      {children}
    </button>
  );
}

function Grid({ children }: { children: React.ReactNode }) {
  return <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 md:grid-cols-4 xl:grid-cols-6">{children}</div>;
}

function Logo({ src, name, size }: { src: string | null; name: string; size: string }) {
  const [broken, setBroken] = useState(false);
  if (!src || broken)
    return (
      <div className={`${size} flex shrink-0 items-center justify-center rounded-lg bg-white/10 font-bold text-white/60`}>
        {name.slice(0, 2)}
      </div>
    );
  return (
    // eslint-disable-next-line @next/next/no-img-element
    <img
      src={src}
      alt={name}
      loading="lazy"
      referrerPolicy="no-referrer"
      onError={() => setBroken(true)}
      className={`${size} shrink-0 rounded-lg object-contain`}
    />
  );
}

function ChannelCard({
  ch,
  active,
  fav,
  onPlay,
  onFav,
}: {
  ch: Channel;
  active: boolean;
  fav: boolean;
  onPlay: () => void;
  onFav: () => void;
}) {
  return (
    <div
      className={`group relative flex h-36 cursor-pointer flex-col items-center justify-center gap-2 rounded-xl p-3 ring-1 transition ${
        active ? "bg-emerald-500/15 ring-emerald-500" : "bg-white/[0.04] ring-white/10 hover:bg-white/[0.08]"
      }`}
      onClick={onPlay}
    >
      <Logo src={ch.logo} name={ch.name} size="h-14 w-20" />
      <p className="line-clamp-2 text-center text-sm leading-5">{ch.name}</p>
      <button
        onClick={(e) => {
          e.stopPropagation();
          onFav();
        }}
        aria-label="مفضلة"
        className={`absolute left-2 top-2 text-lg transition ${fav ? "text-amber-400" : "text-white/30 opacity-0 group-hover:opacity-100"}`}
      >
        {fav ? "★" : "☆"}
      </button>
      {active && <span className="absolute right-2 top-2 h-2 w-2 animate-pulse rounded-full bg-red-500" />}
    </div>
  );
}

function SearchBox({ onPick }: { onPick: (row: SearchRow) => void }) {
  const [q, setQ] = useState("");
  const [rows, setRows] = useState<SearchRow[] | null>(null);
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const close = (e: MouseEvent) => {
      if (box.current && !box.current.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", close);
    return () => document.removeEventListener("mousedown", close);
  }, []);

  const results = useMemo(() => {
    const s = q.trim().toLowerCase();
    if (!rows || s.length < 2) return [];
    const starts: SearchRow[] = [];
    const contains: SearchRow[] = [];
    for (const r of rows) {
      const n = r[1].toLowerCase();
      if (n.startsWith(s)) starts.push(r);
      else if (n.includes(s)) contains.push(r);
      if (starts.length >= 30) break;
    }
    return [...starts, ...contains].slice(0, 30);
  }, [q, rows]);

  return (
    <div ref={box} className="relative w-full max-w-xs">
      <input
        value={q}
        onFocus={() => {
          setOpen(true);
          if (!rows) loadSearch().then(setRows).catch(() => setRows([]));
        }}
        onChange={(e) => {
          setQ(e.target.value);
          setOpen(true);
        }}
        placeholder="ابحث عن قناة…"
        className="w-full rounded-full bg-white/5 px-4 py-2 text-sm outline-none ring-1 ring-white/10 focus:ring-emerald-500"
      />
      {open && q.trim().length >= 2 && (
        <div className="absolute left-0 right-0 top-full mt-2 max-h-96 overflow-y-auto rounded-xl bg-[#121826] p-1 shadow-2xl ring-1 ring-white/10">
          {!rows ? (
            <p className="p-3 text-sm text-white/50">جاري التحميل…</p>
          ) : results.length === 0 ? (
            <p className="p-3 text-sm text-white/50">لا توجد نتائج</p>
          ) : (
            results.map((r) => (
              <button
                key={r[0]}
                onClick={() => {
                  setOpen(false);
                  setQ("");
                  onPick(r);
                }}
                className="flex w-full items-center gap-3 rounded-lg px-2 py-2 text-right text-sm hover:bg-white/5"
              >
                <Logo src={r[3]} name={r[1]} size="h-8 w-10" />
                <span className="flex-1 truncate">{r[1]}</span>
                <span className="text-xs text-white/40">{countryName(r[2], r[2])}</span>
              </button>
            ))
          )}
        </div>
      )}
    </div>
  );
}
