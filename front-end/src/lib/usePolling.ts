"use client";

import { useCallback, useEffect, useRef, useState } from "react";

/**
 * Loads data and keeps it fresh while background processing runs.
 *
 * - every `activeMs` while `isActive(data)` is true (e.g. a document is QUEUED / PROCESSING)
 * - every `idleMs` otherwise (0 = stop polling when nothing is happening)
 *
 * `deps` restarts the cycle (e.g. when a filter changes).
 */
export function usePolling<T>(
  load: () => Promise<T>,
  isActive: (data: T | undefined) => boolean,
  { activeMs = 2000, idleMs = 0, deps = [] as unknown[] } = {},
) {
  const [data, setData] = useState<T>();
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  // Keep the latest callbacks without restarting the timer on every render.
  const loadRef = useRef(load);
  const activeRef = useRef(isActive);
  useEffect(() => {
    loadRef.current = load;
    activeRef.current = isActive;
  });

  const refresh = useCallback(async (): Promise<T | undefined> => {
    try {
      const result = await loadRef.current();
      setData(result);
      setError(null);
      return result;
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
      return undefined;
    } finally {
      setLoading(false);
    }
  }, []);

  // A counter that lets callers (e.g. after an upload) restart fast polling.
  const [kick, setKick] = useState(0);
  const restart = useCallback(() => setKick((k) => k + 1), []);

  useEffect(() => {
    let cancelled = false;
    let timer: ReturnType<typeof setTimeout> | undefined;

    const tick = async () => {
      const result = await refresh();
      if (cancelled) return;
      const delay = activeRef.current(result) ? activeMs : idleMs;
      if (delay > 0) timer = setTimeout(tick, delay);
    };
    tick();

    return () => {
      cancelled = true;
      if (timer) clearTimeout(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [kick, activeMs, idleMs, refresh, ...deps]);

  return { data, error, loading, refresh, restart, setData };
}
