export type Source = { url: string; q?: string; ua?: string; ref?: string; labels?: string[] };

export type Channel = {
  id: string;
  name: string;
  country: string;
  categories: string[];
  logo: string | null;
  website: string | null;
  sources: Source[];
};

export type Country = { code: string; name: string; flag: string; count: number };

// [id, name, country, logo, categories]
export type SearchRow = [string, string, string, string | null, string[]];

// Set at build time for hosts that serve the site under a sub-path (GitHub Pages).
export const BASE = process.env.NEXT_PUBLIC_BASE_PATH || "";

const cache = new Map<string, Promise<unknown>>();

function getJSON<T>(path: string): Promise<T> {
  if (!cache.has(path)) {
    cache.set(
      path,
      fetch(path).then((r) => {
        if (!r.ok) throw new Error(`${path}: ${r.status}`);
        return r.json();
      }).catch((e) => {
        cache.delete(path);
        throw e;
      }),
    );
  }
  return cache.get(path) as Promise<T>;
}

export const loadCountries = () => getJSON<Country[]>(`${BASE}/data/countries.json`);
export const loadChannels = (code: string) => getJSON<Channel[]>(`${BASE}/data/countries/${code}.json`);
export const loadSearch = () => getJSON<SearchRow[]>(`${BASE}/data/search.json`);

// ---- Arabic labels -------------------------------------------------------

let regionNames: Intl.DisplayNames | null = null;
export function countryName(code: string, fallback: string) {
  try {
    regionNames ??= new Intl.DisplayNames(["ar"], { type: "region" });
    return regionNames.of(code) ?? fallback;
  } catch {
    return fallback;
  }
}

export const CATEGORY_AR: Record<string, string> = {
  animation: "رسوم متحركة",
  auto: "سيارات",
  business: "أعمال",
  classic: "كلاسيكي",
  comedy: "كوميديا",
  cooking: "طبخ",
  culture: "ثقافة",
  documentary: "وثائقي",
  education: "تعليم",
  entertainment: "ترفيه",
  family: "عائلة",
  general: "عامة",
  interactive: "تفاعلي",
  kids: "أطفال",
  legislative: "برلمان",
  lifestyle: "أسلوب حياة",
  movies: "أفلام",
  music: "موسيقى",
  news: "أخبار",
  outdoor: "طبيعة",
  public: "عامة رسمية",
  relax: "استرخاء",
  religious: "دينية",
  science: "علوم",
  series: "مسلسلات",
  shop: "تسوق",
  sports: "رياضة",
  travel: "سفر",
  weather: "طقس",
};

export const catName = (id: string) => CATEGORY_AR[id] ?? id;
