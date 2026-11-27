import { useEffect, useRef, useState } from 'react';

/** Re-renders every `intervalMs` so countdowns stay current. */
export function useTick(intervalMs = 500) {
  const [, setTick] = useState(0);
  useEffect(() => {
    const id = setInterval(() => setTick((t) => t + 1), intervalMs);
    return () => clearInterval(id);
  }, [intervalMs]);
}

/**
 * Calls `fn` now, then every `intervalMs` while the tab is visible,
 * and again as soon as the tab becomes visible.
 */
export function usePolling(fn, intervalMs) {
  const saved = useRef(fn);
  saved.current = fn;

  useEffect(() => {
    let id = null;
    const run = () => saved.current();
    const start = () => {
      if (id === null) id = setInterval(run, intervalMs);
    };
    const stop = () => {
      if (id !== null) clearInterval(id);
      id = null;
    };
    const onVisibility = () => {
      if (document.hidden) stop();
      else {
        run();
        start();
      }
    };
    run();
    if (!document.hidden) start();
    document.addEventListener('visibilitychange', onVisibility);
    return () => {
      stop();
      document.removeEventListener('visibilitychange', onVisibility);
    };
  }, [intervalMs]);
}
