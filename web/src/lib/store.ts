"use client";

import { useCallback, useMemo, useSyncExternalStore } from "react";

// localStorage-backed state shared across components. On the server and during hydration
// the value is `initial` and `ready` is false, so server and client HTML match.

const listeners = new Set<() => void>();

function subscribe(cb: () => void) {
  listeners.add(cb);
  window.addEventListener("storage", cb);
  return () => {
    listeners.delete(cb);
    window.removeEventListener("storage", cb);
  };
}

function parse<T>(raw: string | null | undefined, fallback: T): T {
  if (raw == null) return fallback;
  try {
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

export function useStored<T>(key: string, initial: T) {
  const raw = useSyncExternalStore(
    subscribe,
    () => localStorage.getItem(key),
    () => undefined,
  );
  const initialJson = JSON.stringify(initial);
  const value = useMemo(() => parse<T>(raw, JSON.parse(initialJson)), [raw, initialJson]);

  const update = useCallback(
    (next: T | ((prev: T) => T)) => {
      const prev = parse<T>(localStorage.getItem(key), JSON.parse(initialJson));
      const v = typeof next === "function" ? (next as (p: T) => T)(prev) : next;
      try {
        localStorage.setItem(key, JSON.stringify(v));
      } catch {}
      listeners.forEach((l) => l());
    },
    [key, initialJson],
  );

  return [value, update, raw !== undefined] as const;
}
