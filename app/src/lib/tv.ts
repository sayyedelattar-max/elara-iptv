// Android TV support: the same UI, driven by a remote.
//
// * Back button. Android's Back arrives as "go back in the web view's history", so we keep one
//   spare history entry and treat every step back as a request: close the top layer (player,
//   search, sheet), else return to Home, else tell the viewer that one more Back leaves the app.
// * Old web views. Many TV boxes ship an outdated "Android System WebView"; we say so once.

import { ui, t, toast, go } from './store.svelte';

export const isTv = typeof navigator !== 'undefined' && /Android/i.test(navigator.userAgent);

export function chromeMajor(): number {
  const m = typeof navigator !== 'undefined' ? navigator.userAgent.match(/Chrome\/(\d+)/) : null;
  return m ? Number(m[1]) : 0;
}

const pressEscape = () => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));

export function initTv(): () => void {
  if (!isTv) return () => {};
  document.documentElement.dataset.tv = '';

  let armed = false;
  const arm = () => {
    if (armed) return;
    try { history.pushState({ tv: 1 }, ''); armed = true; } catch { /* history unavailable: Back simply leaves */ }
  };
  arm();

  const onpop = () => {
    armed = false;
    if (document.querySelector('[data-overlay]')) {
      pressEscape();
      arm();
      return;
    }
    pressEscape(); // lets screens cancel their own edit / select modes
    if (ui.view !== 'home') {
      go('home');
      arm();
      return;
    }
    toast(t('tv.exit')); // not re-armed: pressing Back once more leaves the app
  };
  // any real key press after that notice puts the spare entry back
  const rearm = (e: KeyboardEvent) => { if (e.isTrusted) arm(); };

  window.addEventListener('popstate', onpop);
  window.addEventListener('keydown', rearm, true);

  const v = chromeMajor();
  const warn = v > 0 && v < 100 ? setTimeout(() => toast(t('tv.oldWebview').replace('{v}', String(v))), 2500) : undefined;

  return () => {
    window.removeEventListener('popstate', onpop);
    window.removeEventListener('keydown', rearm, true);
    clearTimeout(warn);
  };
}
