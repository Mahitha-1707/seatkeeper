import { useEffect, useRef, useState } from 'react';
import { SITE } from './siteConfig.js';

/** Re-renders every `intervalMs` so countdowns stay current. */
export function useTick(intervalMs = 500) {
  const [, setTick] = useState(0);
  useEffect(() => {
    const id = setInterval(() => setTick((t) => t + 1), intervalMs);
    return () => clearInterval(id);
  }, [intervalMs]);
}

/** Sets the browser tab title for the current page. */
export function usePageTitle(title) {
  useEffect(() => {
    document.title = title ? `${title} | ${SITE.product}` : `${SITE.product} by ${SITE.by}`;
  }, [title]);
}

/**
 * Calls `fn` now, every `intervalMs` while the tab is visible, and again whenever the
 * tab regains visibility or window focus (so returning users see fresh availability).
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
    const onFocus = () => run();
    run();
    if (!document.hidden) start();
    document.addEventListener('visibilitychange', onVisibility);
    window.addEventListener('focus', onFocus);
    return () => {
      stop();
      document.removeEventListener('visibilitychange', onVisibility);
      window.removeEventListener('focus', onFocus);
    };
  }, [intervalMs]);
}
