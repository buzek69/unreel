// unreel.js: injected into every instagram.com page BEFORE Instagram's own code runs.
//
//  1. Navigation gate: Instagram is a single-page app, so it changes the URL with
//     history.pushState/replaceState instead of loading new pages. We wrap those
//     functions and ask the native app (UnreelBridge.checkNavigation) whether the
//     new URL is allowed. If not, we redirect instead.
//  2. Hiding: a stylesheet built from rules.json, text-based hiding ("Sponsored", ...),
//     and freezing the swipe-to-next-video viewer.
//
// Instagram-specific values do NOT belong here: put them in rules.json.
(function () {
  'use strict';
  if (window.top !== window) return;        // main page only, not iframes
  if (window.__unreelLoaded) return;        // never run twice on one page
  window.__unreelLoaded = true;

  // The native app replaces the next line with the contents of rules.json.
  const RULES = /*RULES*/null;
  const bridge = window.UnreelBridge;       // see JsBridge.kt

  // ---------------------------------------------------------------- navigation

  let lastPath = location.pathname;

  // Returns "" if the move is allowed, otherwise the path to go to instead.
  function check(fromPath, toPath) {
    try { return bridge ? bridge.checkNavigation(fromPath, toPath) : ''; }
    catch (e) { return ''; }
  }

  function redirect(path) {
    lastPath = path;
    location.replace(path);  // replace: the blocked URL never enters back-history
  }

  // Called whenever the URL may have changed (back button, our hooks, the timer).
  function onUrlChanged() {
    const path = location.pathname;
    if (path === lastPath) return;
    const target = check(lastPath, path);
    if (target) { redirect(target); return; }
    lastPath = path;
    updatePage();
  }

  function wrapHistory(name) {
    const original = history[name];
    history[name] = function (state, title, url) {
      if (url != null) {
        let to = null;
        try { to = new URL(url, location.href); } catch (e) { /* bad URL: let Instagram handle it */ }
        if (to && to.origin === location.origin) {
          const target = check(location.pathname, to.pathname);
          if (target) { redirect(target); return; }  // swallow the blocked navigation
        }
      }
      const result = original.apply(this, arguments);
      onUrlChanged();
      return result;
    };
  }
  wrapHistory('pushState');
  wrapHistory('replaceState');
  window.addEventListener('popstate', onUrlChanged);
  setInterval(onUrlChanged, 400);  // safety net in case Instagram changes the URL some other way

  // Check the page we just loaded (e.g. after a reload).
  {
    const target = check('', location.pathname);
    if (target) { redirect(target); return; }
  }

  // ------------------------------------------------------------ page + settings

  const PAGE_TYPES = ['dm', 'reel', 'home', 'explore'];  // anything else is 'other'
  const pagePatterns = {};
  for (const t of PAGE_TYPES) pagePatterns[t] = new RegExp(RULES.paths[t]);

  function pageType(path) {
    for (const t of PAGE_TYPES) if (pagePatterns[t].test(path)) return t;
    return 'other';
  }

  // Names of the filter switches that are on, e.g. ["hideHomeFeed", "hideSponsored"].
  function enabledSettings() {
    try { return bridge ? bridge.enabledFilters().split(',').filter(Boolean) : []; }
    catch (e) { return []; }
  }

  // Puts the state on <html> as classes so CSS can use it:
  //   unreel-page-home, unreel-page-dm, ...   which kind of page this is
  //   unreel-on-hideHomeFeed, ...              which switches are on
  //   unreel-lock                              page scrolling is disabled
  function updatePage() {
    const html = document.documentElement;
    if (!html) return;
    const type = pageType(location.pathname);
    for (const t of PAGE_TYPES.concat('other')) html.classList.toggle('unreel-page-' + t, t === type);
    html.classList.toggle('unreel-lock', RULES.lockScrollOn.includes(type));
    const on = enabledSettings();
    for (const c of Array.from(html.classList)) {
      if (c.startsWith('unreel-on-') && !on.includes(c.slice(10))) html.classList.remove(c);
    }
    for (const s of on) html.classList.add('unreel-on-' + s);
  }

  // ----------------------------------------------------------------- CSS hiding

  function scopeFor(setting, page) {
    return 'html' + (setting ? '.unreel-on-' + setting : '') +
      (page ? '.unreel-page-' + page : ':not(.unreel-page-dm)');
  }

  // One CSS rule per selector: if one selector becomes invalid, only that one stops working.
  function buildCss() {
    let css = 'html.unreel-lock, html.unreel-lock body { overflow: hidden !important; overscroll-behavior: none !important; }\n';
    for (const name of Object.keys(RULES.hide)) {
      const group = RULES.hide[name];
      for (const selector of group.selectors) {
        css += scopeFor(group.setting, group.page) + ' ' + selector + ' { display: none !important; }\n';
      }
    }
    // Elements marked by the text rules below, with the setting name (or "always").
    const settings = new Set(RULES.textRules.map((r) => r.setting).filter(Boolean));
    for (const s of settings) {
      css += scopeFor(s, null) + ' [data-unreel-hide="' + s + '"] { display: none !important; }\n';
    }
    css += scopeFor(null, null) + ' [data-unreel-hide="always"] { display: none !important; }\n';
    return css;
  }

  const style = document.createElement('style');
  style.id = 'unreel-style';
  style.textContent = buildCss();

  // Re-attach our stylesheet if the page ever removes it.
  function ensureStyle() {
    if (!style.isConnected && document.documentElement) {
      (document.head || document.documentElement).appendChild(style);
    }
    updatePage();
  }

  // ---------------------------------------------------------------- text hiding

  function textMatches(rule, text) {
    return rule.texts.some((t) => (rule.match === 'exact' ? text === t : text.startsWith(t)));
  }

  // Marks posts/sections that contain a text from rules.textRules. Marking (instead of
  // hiding directly) means turning a switch off works without reloading.
  function applyTextRules() {
    if (pageType(location.pathname) === 'dm') return;  // never touch chats
    const root = document.querySelector('main');
    if (!root) return;
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      const text = node.nodeValue.trim();
      if (!text || text.length > 80) continue;
      for (const rule of RULES.textRules) {
        if (!textMatches(rule, text)) continue;
        const mark = rule.setting || 'always';
        const article = node.parentElement.closest('article');
        if (rule.hide === 'article') {
          if (article) article.setAttribute('data-unreel-hide', mark);
        } else if (!article) {
          // Climb to the biggest element that still starts with this text.
          let el = node.parentElement;
          while (el.parentElement && el.parentElement !== root &&
                 el.parentElement.innerText.trim().startsWith(text)) {
            el = el.parentElement;
          }
          el.setAttribute('data-unreel-hide', mark);
        }
      }
    }
  }

  // ------------------------------------------------------- freezing video swipers

  // The reel viewer that opens from a DM is a vertical "scroll-snap" box full of videos,
  // and the URL does not change while you swipe. We find such boxes by behaviour (not by
  // name) and pin them to the video that was open first.
  function lockVideoSwipers() {
    if (!RULES.lockVideoSwipers) return;
    for (const video of document.querySelectorAll('video')) {
      let el = video.parentElement;
      for (let i = 0; i < 20 && el; i++, el = el.parentElement) {
        if (el.hasAttribute('data-unreel-frozen')) break;
        const snap = getComputedStyle(el).scrollSnapType;
        if (/y|block/.test(snap) && el.scrollHeight > el.clientHeight + 50) {
          freeze(el);
          break;
        }
      }
    }
  }

  function freeze(el) {
    el.setAttribute('data-unreel-frozen', '');
    el.style.setProperty('overflow', 'hidden', 'important');
    el.style.setProperty('touch-action', 'none', 'important');
    const top = el.scrollTop;
    // Instagram may also scroll it from code (e.g. auto-advance): snap it back.
    el.addEventListener('scroll', () => { if (el.scrollTop !== top) el.scrollTop = top; });
  }

  // On locked pages and inside frozen swipers, swallow swipe/scroll gestures,
  // except inside dialogs on locked pages (e.g. the comments sheet).
  function blockScroll(event) {
    const target = event.target;
    if (!target || !target.closest) return;
    const inFrozen = target.closest('[data-unreel-frozen]');
    const pageLocked = document.documentElement.classList.contains('unreel-lock');
    if (!inFrozen && !pageLocked) return;
    if (!inFrozen && target.closest('[role="dialog"]')) return;
    event.preventDefault();
  }
  window.addEventListener('touchmove', blockScroll, { passive: false, capture: true });
  window.addEventListener('wheel', blockScroll, { passive: false, capture: true });

  // ------------------------------------------------------------------- start up

  // Instagram adds content all the time, so re-check shortly after changes.
  let scheduled = false;
  function onDomChanged() {
    if (scheduled) return;
    scheduled = true;
    setTimeout(() => {
      scheduled = false;
      ensureStyle();
      applyTextRules();
      lockVideoSwipers();
    }, 300);
  }

  function start() {
    ensureStyle();
    new MutationObserver(onDomChanged).observe(document.documentElement, { childList: true, subtree: true });
    onDomChanged();
    setInterval(updatePage, 2000);  // picks up settings changed in the app
  }
  ensureStyle();
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
  else start();
})();
