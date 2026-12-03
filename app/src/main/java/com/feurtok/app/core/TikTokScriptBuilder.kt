package com.feurtok.app.core

/**
 * Builds the runtime CSS + JavaScript payload injected into tiktok.com.
 *
 * Core innovation of FeurTok:
 * Transforms TikTok's mindless vertical infinite-scrolling FYP into a YouTube-style
 * intentional browsing experience:
 *  1. Captures real TikTok feed items from SSR hydration JSON, live XHR/fetch responses,
 *     and DOM fallback scanning.
 *  2. Stops background auto-playing videos and gates further infinite-scroll API fetches
 *     unless the user explicitly clicks "Muat Berikutnya" (Load Next Page).
 *  3. Renders a responsive monochrome YouTube-style thumbnail grid (2-4 cols or 1-col)
 *     with explicit Previous / Next pagination and duration filters.
 *  4. Opens clicked videos in a non-swipe YouTube-style Watch View with clean playback
 *     controls (speed, scrub, fullscreen, no auto-advance) and a finite "Up Next"
 *     ("Rekomendasi Selanjutnya") list below (portrait) or beside (landscape) the player.
 *  5. Yields gracefully to native TikTok login or verification dialogs so users can sign in
 *     or verify normally without interference.
 */
object TikTokScriptBuilder {

    fun buildInjectionScript(
        effectiveBlocked: Set<Surface>,
        feedLayout: FeedLayout,
        pageBatchSize: Int,
        videoLinkBehavior: VideoLinkBehavior,
        forcePureDark: Boolean,
        backgroundPlayback: Boolean,
    ): String {
        val css = buildCss(effectiveBlocked, forcePureDark)
        val escapedCss = css
            .replace("\\", "\\\\")
            .replace("`", "\\`")
            .replace("\$", "\\\$")

        val blockInfiniteScroll = Surface.INFINITE_SCROLL in effectiveBlocked
        val blockAutoAdvance = Surface.AUTO_ADVANCE in effectiveBlocked
        val blockLive = Surface.LIVE in effectiveBlocked
        val blockShop = Surface.SHOP in effectiveBlocked
        val blockAds = Surface.ADS in effectiveBlocked
        val blockFyp = Surface.FYP_FEED in effectiveBlocked
        val blockRelated = Surface.RELATED_VIDEOS in effectiveBlocked
        val blockComments = Surface.COMMENTS in effectiveBlocked
        val hideVanityCounts = Surface.VANITY_COUNTS in effectiveBlocked
        val openLinksInWatchView = videoLinkBehavior == VideoLinkBehavior.WATCH_VIEW
        val singleColumn = feedLayout == FeedLayout.LIST_1COL
        val safeBatchSize = pageBatchSize.coerceIn(FeurConfig.MIN_PAGE_BATCH_SIZE, FeurConfig.MAX_PAGE_BATCH_SIZE)

        return """
            (function() {
              const STYLE_ID = 'feurtok-injected-style';
              let styleEl = document.getElementById(STYLE_ID);
              if (!styleEl) {
                styleEl = document.createElement('style');
                styleEl.id = STYLE_ID;
                (document.head || document.documentElement).appendChild(styleEl);
              }
              styleEl.textContent = `$escapedCss`;

              window.__feurtokCfg = {
                blockInfiniteScroll: $blockInfiniteScroll,
                blockAutoAdvance: $blockAutoAdvance,
                blockLive: $blockLive,
                blockShop: $blockShop,
                blockAds: $blockAds,
                blockFyp: $blockFyp,
                blockRelated: $blockRelated,
                blockComments: $blockComments,
                hideVanityCounts: $hideVanityCounts,
                openLinksInWatchView: $openLinksInWatchView,
                singleColumn: $singleColumn,
                pageBatchSize: $safeBatchSize,
                forcePureDark: $forcePureDark,
                backgroundPlayback: $backgroundPlayback
              };

              if (window.__feurtokInstalled) {
                if (typeof window.__feurtokSweep === 'function') {
                  window.__feurtokSweep();
                }
                return;
              }
              window.__feurtokInstalled = true;

              // --- State ---
              const state = {
                pool: [],
                poolMap: Object.create(null),
                relatedPool: [],
                page: 1,
                durationFilter: 'all', // all | short | medium | long
                watchVideo: null,
                watchSpeed: 1.0,
                watchLoop: false,
                nativeBypass: false,
                loadingNext: false,
                allowFeedFetchUntil: Date.now() + 10000,
                lastPath: location.pathname
              };
              window.__feurtokState = state;

              // --- Background Audio Support ---
              try {
                const origHiddenDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden');
                const origVisDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'visibilityState');
                Object.defineProperty(document, 'hidden', {
                  configurable: true,
                  get: function() {
                    if (window.__feurtokCfg.backgroundPlayback) return false;
                    return origHiddenDesc && origHiddenDesc.get ? origHiddenDesc.get.call(document) : false;
                  }
                });
                Object.defineProperty(document, 'visibilityState', {
                  configurable: true,
                  get: function() {
                    if (window.__feurtokCfg.backgroundPlayback) return 'visible';
                    return origVisDesc && origVisDesc.get ? origVisDesc.get.call(document) : 'visible';
                  }
                });
                document.addEventListener('visibilitychange', function(e) {
                  if (window.__feurtokCfg.backgroundPlayback) {
                    e.stopImmediatePropagation();
                  }
                }, true);
              } catch (_) {}

              function notifyBridgeUrl() {
                try {
                  if (window.FeurTokBridge && typeof window.FeurTokBridge.onUrlChanged === 'function') {
                    window.FeurTokBridge.onUrlChanged(location.href);
                  }
                } catch (_) {}
              }

              function notifyBridgeBlocked(key) {
                try {
                  if (window.FeurTokBridge && typeof window.FeurTokBridge.onSurfaceBlocked === 'function') {
                    window.FeurTokBridge.onSurfaceBlocked(key);
                  }
                } catch (_) {}
              }

              function notifyBridgeWatchState(open) {
                try {
                  if (window.FeurTokBridge && typeof window.FeurTokBridge.onWatchModeChanged === 'function') {
                    window.FeurTokBridge.onWatchModeChanged(!!open);
                  }
                } catch (_) {}
              }

              // --- Helpers ---
              function escHtml(str) {
                return String(str || '')
                  .replace(/&/g, '&amp;')
                  .replace(/</g, '&lt;')
                  .replace(/>/g, '&gt;')
                  .replace(/"/g, '&quot;')
                  .replace(/'/g, '&#39;');
              }

              function formatDuration(sec) {
                const s = Math.max(0, Math.round(Number(sec) || 0));
                if (!s) return '';
                const m = Math.floor(s / 60);
                const r = s % 60;
                return m + ':' + (r < 10 ? '0' : '') + r;
              }

              function formatCount(num) {
                const n = Number(num) || 0;
                if (n <= 0) return '';
                if (n >= 1e9) return (n / 1e9).toFixed(1).replace(/\.0$/, '') + 'B';
                if (n >= 1e6) return (n / 1e6).toFixed(1).replace(/\.0$/, '') + 'M';
                if (n >= 1e3) return (n / 1e3).toFixed(1).replace(/\.0$/, '') + 'K';
                return String(n);
              }

              function isFeedRoute(pathname) {
                const p = (pathname || '/').toLowerCase().replace(/\/+$/, '') || '/';
                return p === '/' || p === '/foryou' || p === '/following' || p === '/en' || p === '/id';
              }

              function isFollowingRoute(pathname) {
                const p = (pathname || '/').toLowerCase();
                return p === '/following' || p.startsWith('/following/');
              }

              function isAuthOrVerifyPresent() {
                const p = (location.pathname || '').toLowerCase();
                if (p.startsWith('/login') || p.startsWith('/signup')) return true;
                if (document.querySelector('#tiktok-verify-ele, .captcha_verify_container, [id*="captcha"], [class*="verify-bar"], [data-e2e="login-modal"], [data-e2e="modal-close-inner-button"]')) {
                  return true;
                }
                return false;
              }

              function normalizeItem(raw, source) {
                if (!raw || typeof raw !== 'object') return null;
                const id = String(raw.id || raw.aweme_id || '').trim();
                if (!id || id.length < 6) return null;
                if (window.__feurtokCfg.blockAds && (raw.isAd || raw.adAuthorization || raw.adLabelVersion)) {
                  return null;
                }
                if (window.__feurtokCfg.blockLive && (raw.liveRoomInfo || raw.roomId || raw.cellRoom)) {
                  return null;
                }
                const author = raw.author || {};
                const uniqueId = String(author.uniqueId || author.unique_id || 'creator').trim();
                const nickname = String(author.nickname || uniqueId).trim();
                const avatar = author.avatarThumb || author.avatarMedium || author.avatarLarger || '';
                const video = raw.video || {};
                const cover = video.cover || video.originCover || video.dynamicCover || video.reflowCover || '';
                const playAddr = video.playAddr || video.downloadAddr ||
                  (video.bitrateInfo && video.bitrateInfo[0] && video.bitrateInfo[0].PlayAddr && video.bitrateInfo[0].PlayAddr.UrlList && video.bitrateInfo[0].PlayAddr.UrlList[0]) || '';
                const duration = Number(video.duration || 0);
                const stats = raw.stats || raw.statsV2 || {};
                const views = Number(stats.playCount || 0);
                const likes = Number(stats.diggCount || 0);
                const comments = Number(stats.commentCount || 0);
                const music = raw.music || {};
                const musicTitle = String(music.title || '').trim();
                const desc = String(raw.desc || '').trim() || ('Video by @' + uniqueId);
                const webUrl = 'https://www.tiktok.com/@' + encodeURIComponent(uniqueId) + '/video/' + encodeURIComponent(id);

                return {
                  id: id,
                  desc: desc,
                  uniqueId: uniqueId,
                  nickname: nickname,
                  avatar: typeof avatar === 'string' ? avatar : '',
                  cover: typeof cover === 'string' ? cover : '',
                  playAddr: typeof playAddr === 'string' ? playAddr : '',
                  duration: duration,
                  views: views,
                  likes: likes,
                  comments: comments,
                  musicTitle: musicTitle,
                  webUrl: webUrl,
                  source: source || 'fyp'
                };
              }

              function addItems(rawList, source) {
                if (!Array.isArray(rawList)) return 0;
                let added = 0;
                for (let i = 0; i < rawList.length; i++) {
                  const item = normalizeItem(rawList[i], source);
                  if (!item) continue;
                  if (source === 'related') {
                    if (!state.relatedPool.some(x => x.id === item.id)) {
                      state.relatedPool.push(item);
                    }
                  }
                  if (!state.poolMap[item.id]) {
                    state.poolMap[item.id] = item;
                    state.pool.push(item);
                    added++;
                  } else {
                    // Enrich existing DOM-scraped item with richer API metadata
                    const existing = state.poolMap[item.id];
                    if (!existing.playAddr && item.playAddr) existing.playAddr = item.playAddr;
                    if (!existing.cover && item.cover) existing.cover = item.cover;
                    if (!existing.avatar && item.avatar) existing.avatar = item.avatar;
                    if (!existing.duration && item.duration) existing.duration = item.duration;
                    if (!existing.views && item.views) existing.views = item.views;
                    if (!existing.likes && item.likes) existing.likes = item.likes;
                  }
                }
                if (added > 0) {
                  state.loadingNext = false;
                  renderShell();
                }
                return added;
              }

              function ingestJsonPayload(json, url) {
                if (!json || typeof json !== 'object') return;
                const u = String(url || '').toLowerCase();
                const source = u.includes('/related/') ? 'related'
                  : u.includes('/following/') ? 'following'
                  : u.includes('/search/') ? 'search'
                  : 'fyp';

                if (Array.isArray(json.itemList)) {
                  addItems(json.itemList, source);
                }
                if (Array.isArray(json.data)) {
                  const unwrapped = json.data.map(d => (d && d.item) ? d.item : d).filter(Boolean);
                  addItems(unwrapped, source);
                }
                if (json.itemInfo && json.itemInfo.itemStruct) {
                  addItems([json.itemInfo.itemStruct], source);
                }
              }

              function harvestSsrData() {
                try {
                  const univ = document.getElementById('__UNIVERSAL_DATA_FOR_REHYDRATION__');
                  if (univ && univ.textContent) {
                    const data = JSON.parse(univ.textContent);
                    const def = data && data.__DEFAULT_SCOPE__;
                    if (def) {
                      const keys = Object.keys(def);
                      for (let i = 0; i < keys.length; i++) {
                        const sec = def[keys[i]];
                        if (!sec || typeof sec !== 'object') continue;
                        if (Array.isArray(sec.itemList)) addItems(sec.itemList, 'fyp');
                        if (sec.itemInfo && sec.itemInfo.itemStruct) addItems([sec.itemInfo.itemStruct], 'fyp');
                      }
                    }
                  }
                } catch (_) {}

                try {
                  const sigi = document.getElementById('SIGI_STATE');
                  if (sigi && sigi.textContent) {
                    const data = JSON.parse(sigi.textContent);
                    if (data && data.ItemModule && typeof data.ItemModule === 'object') {
                      addItems(Object.values(data.ItemModule), 'fyp');
                    }
                  }
                } catch (_) {}
              }

              function harvestDomFallback() {
                const cards = document.querySelectorAll(
                  '[data-e2e="recommend-list-item-container"], [data-e2e="explore-item"], [data-e2e="user-post-item"], article'
                );
                const extracted = [];
                for (let i = 0; i < cards.length; i++) {
                  const el = cards[i];
                  if (el.closest('#feurtok-yt-shell, #feurtok-watch-shell')) continue;
                  const link = el.querySelector('a[href*="/video/"]');
                  const href = link ? (link.getAttribute('href') || '') : '';
                  const m = href.match(/\/@([^/]+)\/video\/(\d{6,})/);
                  const id = m ? m[2] : '';
                  if (!id || state.poolMap[id]) continue;
                  const uniqueId = m ? decodeURIComponent(m[1]) : 'creator';
                  const img = el.querySelector('img[src^="http"]');
                  const video = el.querySelector('video');
                  const descEl = el.querySelector('[data-e2e="video-desc"], [data-e2e="browse-video-desc"], h1, p');
                  const cover = (img && img.src) || (video && video.poster) || '';
                  const playAddr = (video && (video.currentSrc || video.src)) || '';
                  extracted.push({
                    id: id,
                    desc: descEl ? descEl.textContent : '',
                    author: { uniqueId: uniqueId, nickname: uniqueId },
                    video: { cover: cover, playAddr: playAddr, duration: (video && isFinite(video.duration)) ? video.duration : 0 },
                    stats: {}
                  });
                }
                if (extracted.length > 0) {
                  addItems(extracted, isFollowingRoute(location.pathname) ? 'following' : 'fyp');
                }
              }

              // --- Network Hook: Capture Feed Batches & Gate Infinite Scroll ---
              function isPaginatedFeedEndpoint(url) {
                const u = String(url || '').toLowerCase();
                return u.includes('/api/recommend/item_list') || u.includes('/api/following/item_list');
              }

              function isCapturableEndpoint(url) {
                const u = String(url || '').toLowerCase();
                return u.includes('/api/recommend/item_list') ||
                  u.includes('/api/following/item_list') ||
                  u.includes('/api/related/item_list') ||
                  u.includes('/api/explore/item_list') ||
                  u.includes('/api/search/') ||
                  u.includes('/api/item/detail');
              }

              function shouldGateFeedRequest(url) {
                if (!window.__feurtokCfg.blockInfiniteScroll) return false;
                if (state.nativeBypass) return false;
                if (!isPaginatedFeedEndpoint(url)) return false;
                const minNeeded = state.page * window.__feurtokCfg.pageBatchSize;
                if (state.pool.length < minNeeded) return false;
                if (Date.now() <= state.allowFeedFetchUntil) return false;
                return true;
              }

              const origFetch = window.fetch;
              if (typeof origFetch === 'function') {
                window.fetch = function(input, init) {
                  const url = typeof input === 'string' ? input : (input && input.url ? input.url : '');
                  if (shouldGateFeedRequest(url)) {
                    return Promise.resolve(new Response(JSON.stringify({ statusCode: 0, itemList: [], hasMore: true }), {
                      status: 200,
                      headers: { 'Content-Type': 'application/json' }
                    }));
                  }
                  return origFetch.apply(this, arguments).then(function(resp) {
                    if (isCapturableEndpoint(url)) {
                      try {
                        resp.clone().json().then(function(j) { ingestJsonPayload(j, url); }).catch(function() {});
                      } catch (_) {}
                    }
                    return resp;
                  });
                };
              }

              const origXhrOpen = XMLHttpRequest.prototype.open;
              const origXhrSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function(method, url) {
                this.__feurtokUrl = String(url || '');
                return origXhrOpen.apply(this, arguments);
              };
              XMLHttpRequest.prototype.send = function() {
                const url = this.__feurtokUrl || '';
                if (shouldGateFeedRequest(url)) {
                  try {
                    Object.defineProperty(this, 'readyState', { value: 4 });
                    Object.defineProperty(this, 'status', { value: 200 });
                    Object.defineProperty(this, 'responseText', { value: '{"statusCode":0,"itemList":[],"hasMore":true}' });
                    if (typeof this.onreadystatechange === 'function') this.onreadystatechange();
                    if (typeof this.onload === 'function') this.onload();
                  } catch (_) {}
                  return;
                }
                if (isCapturableEndpoint(url)) {
                  this.addEventListener('load', function() {
                    try {
                      const json = JSON.parse(this.responseText);
                      ingestJsonPayload(json, url);
                    } catch (_) {}
                  });
                }
                return origXhrSend.apply(this, arguments);
              };

              // --- Anti-Autoplay & Open-App Upsell Removal ---
              function pauseNativeBackgroundVideos() {
                if (!window.__feurtokCfg.blockAutoAdvance && !window.__feurtokCfg.blockInfiniteScroll) return;
                const shellActive = isYtGridActive() || !!state.watchVideo;
                if (!shellActive) return;
                const videos = document.querySelectorAll('video');
                for (let i = 0; i < videos.length; i++) {
                  const v = videos[i];
                  if (v.closest('#feurtok-watch-shell')) continue;
                  try {
                    if (!v.paused) v.pause();
                    v.muted = true;
                  } catch (_) {}
                }
              }

              function hideOpenAppPrompts() {
                const phrases = [
                  'open app', 'open tiktok', 'get app', 'get the app', 'download tiktok',
                  'use app', 'continue in app', 'watch in app', 'open in app',
                  'buka di aplikasi', 'buka aplikasi', 'buka di apl', 'buka tiktok',
                  'unduh tiktok', 'dapatkan aplikasi', 'gunakan aplikasi'
                ];
                const nodes = document.querySelectorAll('a, button, [role="button"], [class*="AppBanner"], [class*="OpenApp"], [data-e2e*="app"]');
                for (let i = 0; i < nodes.length; i++) {
                  const el = nodes[i];
                  if (el.closest('#feurtok-yt-shell, #feurtok-watch-shell')) continue;
                  if (el.getAttribute('data-feurtok-hidden') === '1') continue;
                  const href = (el.getAttribute('href') || '').toLowerCase();
                  const isAppHref = href.startsWith('intent://') ||
                    href.startsWith('market://') ||
                    href.startsWith('snssdk') ||
                    href.startsWith('tiktok://') ||
                    href.includes('play.google.com') ||
                    href.includes('onelink.me');

                  let isAppText = false;
                  if (!isAppHref) {
                    const txt = (el.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
                    isAppText = txt.length > 0 && txt.length <= 36 && phrases.some(p => txt === p || txt.includes(p));
                  }

                  if (isAppHref || isAppText) {
                    el.setAttribute('data-feurtok-hidden', '1');
                    el.style.setProperty('display', 'none', 'important');
                  }
                }
              }

              // --- YouTube-Style FYP Grid & Watch View ---
              function isYtGridActive() {
                if (!window.__feurtokCfg.blockInfiniteScroll) return false;
                if (window.__feurtokCfg.blockFyp && isFeedRoute(location.pathname) && !isFollowingRoute(location.pathname)) return false;
                if (state.nativeBypass) return false;
                if (isAuthOrVerifyPresent()) return false;
                return isFeedRoute(location.pathname);
              }

              function filteredPool() {
                const f = state.durationFilter;
                return state.pool.filter(function(item) {
                  if (f === 'all') return true;
                  const d = Number(item.duration) || 0;
                  if (f === 'short') return d > 0 && d <= 30;
                  if (f === 'medium') return d > 30 && d <= 120;
                  if (f === 'long') return d > 120;
                  return true;
                });
              }

              function requestNextBatchFromTikTok() {
                state.loadingNext = true;
                state.allowFeedFetchUntil = Date.now() + 8000;
                renderShell();

                // Nudge underlying native feed container once to trigger TikTok's next signed batch request.
                try {
                  const scrollTarget = document.querySelector('[data-e2e="recommend-list-item-container"]')?.parentElement
                    || document.scrollingElement
                    || document.body;
                  if (scrollTarget) {
                    scrollTarget.scrollTop = scrollTarget.scrollHeight;
                  }
                  window.scrollTo(0, document.body.scrollHeight);
                  window.dispatchEvent(new Event('scroll'));
                  // Also simulate one Down arrow key press for TikTok desktop web feed pagination
                  document.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', code: 'ArrowDown', keyCode: 40, bubbles: true }));
                } catch (_) {}

                setTimeout(function() {
                  harvestDomFallback();
                  if (state.loadingNext) {
                    state.loadingNext = false;
                    renderShell();
                  }
                }, 3500);
              }

              function openWatchView(item) {
                if (!item) return;
                state.watchVideo = item;
                state.watchSpeed = 1.0;
                notifyBridgeWatchState(true);
                pauseNativeBackgroundVideos();
                renderWatchShell();
              }

              function closeWatchView() {
                if (!state.watchVideo) return false;
                state.watchVideo = null;
                notifyBridgeWatchState(false);
                const el = document.getElementById('feurtok-watch-shell');
                if (el) {
                  const v = el.querySelector('video');
                  if (v) { try { v.pause(); } catch (_) {} }
                  el.remove();
                }
                renderShell();
                return true;
              }

              window.__feurtokHandleBack = function() {
                if (state.watchVideo) {
                  closeWatchView();
                  return true;
                }
                if (state.page > 1 && isYtGridActive()) {
                  state.page -= 1;
                  renderShell();
                  return true;
                }
                return false;
              };

              function getUpNextItems(currentId) {
                const merged = [];
                const seen = Object.create(null);
                seen[currentId] = true;
                const sources = [state.relatedPool, state.pool];
                for (let s = 0; s < sources.length; s++) {
                  const arr = sources[s];
                  for (let i = 0; i < arr.length && merged.length < 8; i++) {
                    const it = arr[i];
                    if (it && !seen[it.id]) {
                      seen[it.id] = true;
                      merged.push(it);
                    }
                  }
                }
                return merged;
              }

              function renderWatchShell() {
                const item = state.watchVideo;
                let shell = document.getElementById('feurtok-watch-shell');
                if (!item) {
                  if (shell) shell.remove();
                  return;
                }
                if (!shell) {
                  shell = document.createElement('div');
                  shell.id = 'feurtok-watch-shell';
                  document.body.appendChild(shell);
                }

                const cfg = window.__feurtokCfg;
                const upNext = cfg.blockRelated ? [] : getUpNextItems(item.id);
                const statsLine = cfg.hideVanityCounts
                  ? ('@' + escHtml(item.uniqueId))
                  : ('@' + escHtml(item.uniqueId) +
                      (item.views ? ' · ' + formatCount(item.views) + ' views' : '') +
                      (item.likes ? ' · ' + formatCount(item.likes) + ' likes' : ''));

                const upNextHtml = cfg.blockRelated ? '' : (
                  '<aside class="ft-watch-aside">' +
                    '<div class="ft-aside-head">' +
                      '<span class="ft-aside-title">Rekomendasi Selanjutnya</span>' +
                      '<span class="ft-aside-sub">' + upNext.length + ' videos · tap to play</span>' +
                    '</div>' +
                    (upNext.length === 0
                      ? '<div class="ft-empty-note">Browse more FYP batches to populate Up Next recommendations.</div>'
                      : upNext.map(function(u) {
                          const dur = formatDuration(u.duration);
                          const meta = cfg.hideVanityCounts
                            ? '@' + escHtml(u.uniqueId)
                            : '@' + escHtml(u.uniqueId) + (u.views ? ' · ' + formatCount(u.views) + ' views' : '');
                          return '<button type="button" class="ft-upnext-row" data-vid="' + escHtml(u.id) + '">' +
                            '<div class="ft-upnext-thumb">' +
                              (u.cover ? '<img src="' + escHtml(u.cover) + '" alt="" loading="lazy" />' : '<div class="ft-thumb-ph">◇</div>') +
                              (dur ? '<span class="ft-dur">' + dur + '</span>' : '') +
                            '</div>' +
                            '<div class="ft-upnext-meta">' +
                              '<div class="ft-upnext-title">' + escHtml(u.desc) + '</div>' +
                              '<div class="ft-upnext-sub">' + meta + '</div>' +
                            '</div>' +
                          '</button>';
                        }).join('')) +
                  '</aside>'
                );

                shell.innerHTML =
                  '<div class="ft-watch-topbar">' +
                    '<button type="button" class="ft-pill-btn" id="ft-watch-back">← Back to grid</button>' +
                    '<div class="ft-watch-badges">' +
                      '<button type="button" class="ft-pill-btn" id="ft-speed-btn">' + state.watchSpeed + 'x</button>' +
                      '<button type="button" class="ft-pill-btn" id="ft-loop-btn">' + (state.watchLoop ? 'Loop: On' : 'Loop: Off') + '</button>' +
                    '</div>' +
                  '</div>' +
                  '<div class="ft-watch-layout">' +
                    '<div class="ft-watch-main">' +
                      '<div class="ft-player-box">' +
                        (item.playAddr
                          ? '<video id="ft-watch-video" src="' + escHtml(item.playAddr) + '" poster="' + escHtml(item.cover) + '" controls playsinline autoplay ' + (state.watchLoop ? 'loop' : '') + '></video>'
                          : '<div class="ft-player-fallback"><p>Direct stream unavailable for this card.</p><button type="button" class="ft-pill-btn ft-pill-primary" id="ft-open-native">Open clean TikTok player</button></div>') +
                        '<div class="ft-ended-banner" id="ft-ended-banner" style="display:none;">' +
                          '<span>Video finished · Auto-advance blocked</span>' +
                          '<button type="button" class="ft-pill-btn ft-pill-primary" id="ft-replay-btn">Replay</button>' +
                        '</div>' +
                      '</div>' +
                      '<div class="ft-video-info">' +
                        '<h1 class="ft-video-title">' + escHtml(item.desc) + '</h1>' +
                        '<div class="ft-creator-row">' +
                          '<div class="ft-creator-left">' +
                            (item.avatar ? '<img class="ft-avatar" src="' + escHtml(item.avatar) + '" alt="" />' : '<div class="ft-avatar ft-avatar-ph">◇</div>') +
                            '<div>' +
                              '<div class="ft-creator-name">' + escHtml(item.nickname) + '</div>' +
                              '<div class="ft-creator-sub">' + statsLine + '</div>' +
                            '</div>' +
                          '</div>' +
                          '<a class="ft-pill-btn" href="https://www.tiktok.com/@' + encodeURIComponent(item.uniqueId) + '">Channel</a>' +
                        '</div>' +
                        (item.musicTitle ? '<div class="ft-music-line">♪ ' + escHtml(item.musicTitle) + '</div>' : '') +
                        '<div class="ft-action-row">' +
                          '<button type="button" class="ft-pill-btn" id="ft-open-tiktok-page">Interact on TikTok</button>' +
                          '<button type="button" class="ft-pill-btn" id="ft-copy-link">Copy link</button>' +
                        '</div>' +
                      '</div>' +
                    '</div>' +
                    upNextHtml +
                  '</div>';

                const backBtn = shell.querySelector('#ft-watch-back');
                if (backBtn) backBtn.onclick = function() { closeWatchView(); };

                const videoEl = shell.querySelector('#ft-watch-video');
                const endedBanner = shell.querySelector('#ft-ended-banner');
                if (videoEl) {
                  videoEl.playbackRate = state.watchSpeed;
                  videoEl.onended = function() {
                    if (!state.watchLoop && endedBanner) {
                      endedBanner.style.display = 'flex';
                    }
                  };
                  videoEl.onplay = function() {
                    if (endedBanner) endedBanner.style.display = 'none';
                  };
                  videoEl.onerror = function() {
                    const box = shell.querySelector('.ft-player-box');
                    if (box) {
                      box.innerHTML = '<div class="ft-player-fallback"><p>Stream expired or protected by TikTok.</p><button type="button" class="ft-pill-btn ft-pill-primary" id="ft-open-native-err">Open clean TikTok player</button></div>';
                      const nb = box.querySelector('#ft-open-native-err');
                      if (nb) nb.onclick = function() {
                        state.nativeBypass = true;
                        closeWatchView();
                        location.href = item.webUrl;
                      };
                    }
                  };
                }

                const replayBtn = shell.querySelector('#ft-replay-btn');
                if (replayBtn && videoEl) {
                  replayBtn.onclick = function() {
                    videoEl.currentTime = 0;
                    videoEl.play();
                  };
                }

                const speedBtn = shell.querySelector('#ft-speed-btn');
                if (speedBtn) {
                  const speeds = [0.75, 1.0, 1.25, 1.5, 2.0];
                  speedBtn.onclick = function() {
                    const idx = speeds.indexOf(state.watchSpeed);
                    state.watchSpeed = speeds[(idx + 1) % speeds.length];
                    speedBtn.textContent = state.watchSpeed + 'x';
                    if (videoEl) videoEl.playbackRate = state.watchSpeed;
                  };
                }

                const loopBtn = shell.querySelector('#ft-loop-btn');
                if (loopBtn) {
                  loopBtn.onclick = function() {
                    state.watchLoop = !state.watchLoop;
                    loopBtn.textContent = state.watchLoop ? 'Loop: On' : 'Loop: Off';
                    if (videoEl) videoEl.loop = state.watchLoop;
                  };
                }

                const openNativeBtns = shell.querySelectorAll('#ft-open-native, #ft-open-tiktok-page');
                for (let i = 0; i < openNativeBtns.length; i++) {
                  openNativeBtns[i].onclick = function() {
                    state.nativeBypass = true;
                    closeWatchView();
                    location.href = item.webUrl;
                  };
                }

                const copyBtn = shell.querySelector('#ft-copy-link');
                if (copyBtn) {
                  copyBtn.onclick = function() {
                    try {
                      navigator.clipboard.writeText(item.webUrl);
                      copyBtn.textContent = 'Copied';
                    } catch (_) {
                      copyBtn.textContent = item.webUrl;
                    }
                  };
                }

                const upNextBtns = shell.querySelectorAll('.ft-upnext-row');
                for (let i = 0; i < upNextBtns.length; i++) {
                  upNextBtns[i].onclick = function() {
                    const vid = this.getAttribute('data-vid');
                    const target = state.poolMap[vid] || state.relatedPool.find(x => x.id === vid);
                    if (target) {
                      openWatchView(target);
                      shell.scrollTop = 0;
                    }
                  };
                }
              }

              function renderShell() {
                let shell = document.getElementById('feurtok-yt-shell');
                if (!isYtGridActive()) {
                  if (shell) shell.style.display = 'none';
                  return;
                }
                if (!shell) {
                  shell = document.createElement('div');
                  shell.id = 'feurtok-yt-shell';
                  document.body.appendChild(shell);
                }
                shell.style.display = 'block';

                const cfg = window.__feurtokCfg;
                const items = filteredPool();
                const pageSize = cfg.pageBatchSize;
                const totalPages = Math.max(1, Math.ceil(items.length / pageSize));
                if (state.page > totalPages) state.page = totalPages;
                const start = (state.page - 1) * pageSize;
                const pageItems = items.slice(start, start + pageSize);
                const heading = isFollowingRoute(location.pathname) ? 'Following' : 'For You';

                const chips = [
                  { id: 'all', label: 'All' },
                  { id: 'short', label: '< 30s' },
                  { id: 'medium', label: '30s–2m' },
                  { id: 'long', label: '> 2m' }
                ];

                let cardsHtml = '';
                if (pageItems.length === 0) {
                  if (state.pool.length === 0) {
                    cardsHtml = '<div class="ft-skeleton-grid">' +
                      '<div class="ft-skel-card"></div><div class="ft-skel-card"></div>' +
                      '<div class="ft-skel-card"></div><div class="ft-skel-card"></div>' +
                    '</div>' +
                    '<div class="ft-empty-box">' +
                      '<div class="ft-empty-title">Loading your FYP batch…</div>' +
                      '<div class="ft-empty-sub">FeurTok collects TikTok videos into a calm, paginated YouTube-style grid. If TikTok asks you to sign in or verify, switch to the native view below.</div>' +
                      '<div class="ft-empty-actions">' +
                        '<button type="button" class="ft-pill-btn ft-pill-primary" id="ft-retry-batch">Retry batch</button>' +
                        '<button type="button" class="ft-pill-btn" id="ft-native-toggle">Open native TikTok / Sign in</button>' +
                      '</div>' +
                    '</div>';
                  } else {
                    cardsHtml = '<div class="ft-empty-box">' +
                      '<div class="ft-empty-title">No videos match this duration filter</div>' +
                      '<div class="ft-empty-actions"><button type="button" class="ft-pill-btn ft-pill-primary" id="ft-reset-filter">Show all videos</button></div>' +
                    '</div>';
                  }
                } else {
                  const gridClass = cfg.singleColumn ? 'ft-grid ft-grid-1col' : 'ft-grid';
                  cardsHtml = '<div class="' + gridClass + '">' +
                    pageItems.map(function(item) {
                      const dur = formatDuration(item.duration);
                      const sub = cfg.hideVanityCounts
                        ? '@' + escHtml(item.uniqueId)
                        : '@' + escHtml(item.uniqueId) + (item.views ? ' · ' + formatCount(item.views) + ' views' : '');
                      return '<button type="button" class="ft-card" data-vid="' + escHtml(item.id) + '">' +
                        '<div class="ft-thumb-wrap">' +
                          (item.cover ? '<img class="ft-thumb" src="' + escHtml(item.cover) + '" alt="" loading="lazy" />' : '<div class="ft-thumb-ph">◇</div>') +
                          (dur ? '<span class="ft-dur">' + dur + '</span>' : '') +
                        '</div>' +
                        '<div class="ft-card-body">' +
                          (item.avatar ? '<img class="ft-card-avatar" src="' + escHtml(item.avatar) + '" alt="" loading="lazy" />' : '<div class="ft-card-avatar ft-avatar-ph">◇</div>') +
                          '<div class="ft-card-text">' +
                            '<div class="ft-card-title">' + escHtml(item.desc) + '</div>' +
                            '<div class="ft-card-sub">' + sub + '</div>' +
                          '</div>' +
                        '</div>' +
                      '</button>';
                    }).join('') +
                  '</div>';
                }

                const hasBufferedNext = (state.page * pageSize) < items.length;
                const nextLabel = state.loadingNext
                  ? 'Memuat batch…'
                  : (hasBufferedNext ? ('Halaman ' + (state.page + 1) + ' →') : ('Muat Berikutnya (+' + pageSize + ')'));

                shell.innerHTML =
                  '<div class="ft-shell-inner">' +
                    '<div class="ft-feed-header">' +
                      '<div>' +
                        '<div class="ft-feed-title">' + heading + '</div>' +
                        '<div class="ft-feed-subtitle">Page ' + state.page + ' · ' + pageItems.length + ' of ' + items.length + ' videos · No infinite scroll</div>' +
                      '</div>' +
                      '<button type="button" class="ft-pill-btn" id="ft-refresh-btn">Refresh</button>' +
                    '</div>' +
                    '<div class="ft-chip-bar">' +
                      chips.map(function(c) {
                        const active = state.durationFilter === c.id ? ' ft-chip-active' : '';
                        return '<button type="button" class="ft-chip' + active + '" data-filter="' + c.id + '">' + c.label + '</button>';
                      }).join('') +
                    '</div>' +
                    cardsHtml +
                    '<div class="ft-pagination">' +
                      '<button type="button" class="ft-pill-btn" id="ft-prev-btn"' + (state.page <= 1 ? ' disabled' : '') + '>← Sebelumnya</button>' +
                      '<span class="ft-page-indicator">Hal ' + state.page + '</span>' +
                      '<button type="button" class="ft-pill-btn ft-pill-primary" id="ft-next-btn"' + (state.loadingNext ? ' disabled' : '') + '>' + nextLabel + '</button>' +
                    '</div>' +
                    '<div class="ft-footer-note">' +
                      '<button type="button" class="ft-text-link" id="ft-native-footer-btn">Need to sign in? Temporarily view native TikTok</button>' +
                    '</div>' +
                  '</div>';

                // Wire interactions
                const cardNodes = shell.querySelectorAll('.ft-card');
                for (let i = 0; i < cardNodes.length; i++) {
                  cardNodes[i].onclick = function() {
                    const vid = this.getAttribute('data-vid');
                    const item = state.poolMap[vid];
                    if (item) openWatchView(item);
                  };
                }

                const chipNodes = shell.querySelectorAll('.ft-chip');
                for (let i = 0; i < chipNodes.length; i++) {
                  chipNodes[i].onclick = function() {
                    state.durationFilter = this.getAttribute('data-filter') || 'all';
                    state.page = 1;
                    renderShell();
                  };
                }

                const prevBtn = shell.querySelector('#ft-prev-btn');
                if (prevBtn) {
                  prevBtn.onclick = function() {
                    if (state.page > 1) {
                      state.page -= 1;
                      shell.scrollTop = 0;
                      renderShell();
                    }
                  };
                }

                const nextBtn = shell.querySelector('#ft-next-btn');
                if (nextBtn) {
                  nextBtn.onclick = function() {
                    if ((state.page * pageSize) < items.length) {
                      state.page += 1;
                      shell.scrollTop = 0;
                      renderShell();
                    } else {
                      state.page += 1;
                      requestNextBatchFromTikTok();
                    }
                  };
                }

                const refreshBtn = shell.querySelector('#ft-refresh-btn');
                if (refreshBtn) {
                  refreshBtn.onclick = function() {
                    state.pool = [];
                    state.poolMap = Object.create(null);
                    state.page = 1;
                    state.allowFeedFetchUntil = Date.now() + 10000;
                    location.reload();
                  };
                }

                const retryBtn = shell.querySelector('#ft-retry-batch');
                if (retryBtn) retryBtn.onclick = function() { harvestSsrData(); harvestDomFallback(); requestNextBatchFromTikTok(); };

                const resetFilter = shell.querySelector('#ft-reset-filter');
                if (resetFilter) resetFilter.onclick = function() { state.durationFilter = 'all'; state.page = 1; renderShell(); };

                const nativeBtns = shell.querySelectorAll('#ft-native-toggle, #ft-native-footer-btn');
                for (let i = 0; i < nativeBtns.length; i++) {
                  nativeBtns[i].onclick = function() {
                    state.nativeBypass = true;
                    renderShell();
                  };
                }
              }

              // Intercept clicks on video links anywhere (e.g. Profile grid or Search results)
              // to open in Watch View when enabled.
              document.addEventListener('click', function(e) {
                if (!window.__feurtokCfg.openLinksInWatchView) return;
                if (e.target && e.target.closest && e.target.closest('#feurtok-yt-shell, #feurtok-watch-shell')) return;
                const anchor = e.target && e.target.closest ? e.target.closest('a[href*="/video/"]') : null;
                if (!anchor) return;
                const href = anchor.getAttribute('href') || '';
                const m = href.match(/\/@([^/]+)\/video\/(\d{6,})/);
                if (!m) return;
                const id = m[2];
                const existing = state.poolMap[id];
                if (existing && existing.playAddr) {
                  e.preventDefault();
                  e.stopPropagation();
                  openWatchView(existing);
                }
              }, true);

              // Block vertical touch-swipe infinite transitions on native TikTok video pages
              // when Infinite Scroll protection is active.
              document.addEventListener('keydown', function(e) {
                if (!window.__feurtokCfg.blockInfiniteScroll) return;
                if (e.target && (e.target.tagName === 'INPUT' || e.target.tagName === 'TEXTAREA')) return;
                if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
                  if (!state.loadingNext && (isYtGridActive() || !!state.watchVideo)) {
                    e.stopPropagation();
                  }
                }
              }, true);

              function checkBlockedRoutes() {
                const p = (location.pathname || '/').toLowerCase();
                if (window.__feurtokCfg.blockLive && (p === '/live' || p.startsWith('/live/') || p.endsWith('/live'))) {
                  notifyBridgeBlocked('live');
                } else if (window.__feurtokCfg.blockShop && (p === '/shop' || p.startsWith('/shop/') || p === '/mall' || p === '/explore' || p.startsWith('/explore/'))) {
                  notifyBridgeBlocked('shop');
                } else if (window.__feurtokCfg.blockFyp && isFeedRoute(p) && !isFollowingRoute(p)) {
                  notifyBridgeBlocked('fyp_feed');
                }
              }

              window.__feurtokSweep = function() {
                if (location.pathname !== state.lastPath) {
                  state.lastPath = location.pathname;
                  state.nativeBypass = false;
                }
                notifyBridgeUrl();
                checkBlockedRoutes();
                hideOpenAppPrompts();
                harvestSsrData();
                harvestDomFallback();
                // Auto-open direct /@user/video/<id> links in Watch View when enabled.
                if (window.__feurtokCfg.openLinksInWatchView && !state.nativeBypass && !state.watchVideo) {
                  const vm = (location.pathname || '').match(/\/video\/(\d{6,})/);
                  if (vm && state.poolMap[vm[1]]) {
                    openWatchView(state.poolMap[vm[1]]);
                  }
                }
                renderShell();
                if (state.watchVideo) renderWatchShell();
                pauseNativeBackgroundVideos();
              };

              const origPushState = history.pushState;
              history.pushState = function() {
                const res = origPushState.apply(this, arguments);
                setTimeout(window.__feurtokSweep, 0);
                return res;
              };
              const origReplaceState = history.replaceState;
              history.replaceState = function() {
                const res = origReplaceState.apply(this, arguments);
                setTimeout(window.__feurtokSweep, 0);
                return res;
              };
              window.addEventListener('popstate', window.__feurtokSweep);

              const observer = new MutationObserver(function() {
                hideOpenAppPrompts();
                pauseNativeBackgroundVideos();
              });
              observer.observe(document.documentElement, { childList: true, subtree: true });

              setInterval(function() {
                hideOpenAppPrompts();
                harvestDomFallback();
                pauseNativeBackgroundVideos();
                if (isYtGridActive() && !document.getElementById('feurtok-yt-shell')) {
                  renderShell();
                }
              }, 1000);

              window.__feurtokSweep();
            })();
        """.trimIndent()
    }

    internal fun buildCss(effectiveBlocked: Set<Surface>, forcePureDark: Boolean): String {
        val sb = StringBuilder()

        // Always hide TikTok's native mobile bottom navigation bar (replaced by FeurTok's bar)
        // and Open-in-App / Download TikTok upsell banners.
        sb.appendLine(
            """
            [data-feurtok-hidden="1"],
            a[href^="intent://"],
            a[href^="snssdk"],
            a[href^="tiktok://"],
            a[href*="play.google.com"],
            a[href*="onelink.me"],
            [data-e2e="bottom-nav"],
            [data-e2e="nav-upload"],
            [class*="DivBottomBanner"],
            [class*="AppDownloadBanner"],
            [class*="OpenAppButton"],
            [class*="PromoBanner"] {
              display: none !important;
            }
            """.trimIndent()
        )

        if (forcePureDark) {
            sb.appendLine(
                """
                html, body, #app, #main-content-homepage_hot {
                  background-color: #0E0E0E !important;
                  color: #F4F4F4 !important;
                  color-scheme: dark !important;
                }
                """.trimIndent()
            )
        }

        if (Surface.INFINITE_SCROLL in effectiveBlocked) {
            sb.appendLine(
                """
                [data-e2e="arrow-right"],
                [data-e2e="arrow-left"],
                [class*="DivSwipeTip"] {
                  display: none !important;
                }
                """.trimIndent()
            )
        }

        if (Surface.LIVE in effectiveBlocked) {
            sb.appendLine(
                """
                a[href^="/live"],
                [data-e2e="nav-live"],
                [data-e2e="live-badge"],
                [class*="LiveBadge"] {
                  display: none !important;
                }
                """.trimIndent()
            )
        }

        if (Surface.SHOP in effectiveBlocked) {
            sb.appendLine(
                """
                a[href^="/shop"],
                a[href^="/mall"],
                a[href^="/explore"],
                [data-e2e="nav-explore"],
                [data-e2e="nav-shop"] {
                  display: none !important;
                }
                """.trimIndent()
            )
        }

        if (Surface.ADS in effectiveBlocked) {
            sb.appendLine(
                """
                [data-e2e="ad-badge"],
                [class*="SponsoredLabel"],
                [class*="AdContainer"] {
                  display: none !important;
                }
                """.trimIndent()
            )
        }

        if (Surface.COMMENTS in effectiveBlocked) {
            sb.appendLine(
                """
                [data-e2e="comment-list"],
                [data-e2e="comment-icon"],
                [data-e2e="browse-comment-icon"],
                [class*="DivCommentContainer"] {
                  display: none !important;
                }
                """.trimIndent()
            )
        }

        if (Surface.VANITY_COUNTS in effectiveBlocked) {
            sb.appendLine(
                """
                [data-e2e="like-count"],
                [data-e2e="comment-count"],
                [data-e2e="share-count"],
                [data-e2e="video-views"] {
                  display: none !important;
                }
                """.trimIndent()
            )
        }

        // Monochrome YouTube-style FYP Grid & Watch View styling (matches MonochromeTokens.kt)
        sb.appendLine(
            """
            #feurtok-yt-shell, #feurtok-watch-shell {
              position: fixed !important;
              inset: 0 !important;
              z-index: 2147483000 !important;
              background: #0E0E0E !important;
              color: #F4F4F4 !important;
              overflow-y: auto !important;
              -webkit-overflow-scrolling: touch !important;
              font-family: -apple-system, BlinkMacSystemFont, "Roboto", sans-serif !important;
              box-sizing: border-box !important;
            }
            #feurtok-watch-shell {
              z-index: 2147483100 !important;
            }
            #feurtok-yt-shell *, #feurtok-watch-shell * {
              box-sizing: border-box !important;
            }
            .ft-shell-inner {
              max-width: 1120px;
              margin: 0 auto;
              padding: 16px 14px 36px;
            }
            .ft-feed-header {
              display: flex;
              align-items: center;
              justify-content: space-between;
              gap: 12px;
              margin-bottom: 12px;
            }
            .ft-feed-title {
              font-size: 24px;
              font-weight: 600;
              letter-spacing: -0.02em;
              color: #F4F4F4;
            }
            .ft-feed-subtitle {
              font-size: 12px;
              color: #ABABAB;
              margin-top: 2px;
            }
            .ft-chip-bar {
              display: flex;
              gap: 8px;
              overflow-x: auto;
              padding-bottom: 12px;
              margin-bottom: 6px;
            }
            .ft-chip {
              border: 1px solid #3A3A3A;
              background: #1B1B1B;
              color: #F4F4F4;
              border-radius: 999px;
              padding: 7px 14px;
              font-size: 13px;
              font-weight: 500;
              white-space: nowrap;
              cursor: pointer;
            }
            .ft-chip-active {
              background: #FFFFFF;
              color: #101010;
              border-color: #FFFFFF;
            }
            .ft-grid {
              display: grid;
              grid-template-columns: repeat(2, minmax(0, 1fr));
              gap: 12px;
            }
            .ft-grid-1col {
              grid-template-columns: minmax(0, 1fr) !important;
              max-width: 560px;
              margin: 0 auto;
            }
            @media (min-width: 680px) {
              .ft-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; }
            }
            @media (min-width: 980px) {
              .ft-grid { grid-template-columns: repeat(4, minmax(0, 1fr)); }
            }
            .ft-card {
              display: flex;
              flex-direction: column;
              text-align: left;
              background: #1B1B1B;
              border: 1px solid #2A2A2A;
              border-radius: 18px;
              overflow: hidden;
              padding: 0;
              color: #F4F4F4;
              cursor: pointer;
            }
            .ft-thumb-wrap {
              position: relative;
              width: 100%;
              aspect-ratio: 9 / 12;
              background: #151515;
              overflow: hidden;
            }
            .ft-grid-1col .ft-thumb-wrap {
              aspect-ratio: 16 / 10;
            }
            .ft-thumb {
              width: 100%;
              height: 100%;
              object-fit: cover;
              display: block;
            }
            .ft-thumb-ph {
              width: 100%;
              height: 100%;
              display: flex;
              align-items: center;
              justify-content: center;
              font-size: 28px;
              color: #757575;
            }
            .ft-dur {
              position: absolute;
              right: 8px;
              bottom: 8px;
              background: rgba(14, 14, 14, 0.88);
              color: #F4F4F4;
              border: 1px solid rgba(255,255,255,0.12);
              border-radius: 6px;
              padding: 2px 6px;
              font-size: 11px;
              font-weight: 600;
            }
            .ft-card-body {
              display: flex;
              gap: 10px;
              padding: 10px 10px 12px;
              align-items: flex-start;
            }
            .ft-card-avatar, .ft-avatar {
              width: 30px;
              height: 30px;
              border-radius: 999px;
              object-fit: cover;
              flex-shrink: 0;
              background: #262626;
            }
            .ft-avatar-ph {
              display: flex;
              align-items: center;
              justify-content: center;
              font-size: 13px;
              color: #ABABAB;
            }
            .ft-card-text {
              min-width: 0;
              flex: 1;
            }
            .ft-card-title {
              font-size: 13px;
              font-weight: 500;
              line-height: 1.3;
              color: #F4F4F4;
              display: -webkit-box;
              -webkit-line-clamp: 2;
              -webkit-box-orient: vertical;
              overflow: hidden;
            }
            .ft-card-sub {
              font-size: 11.5px;
              color: #ABABAB;
              margin-top: 4px;
              white-space: nowrap;
              overflow: hidden;
              text-overflow: ellipsis;
            }
            .ft-pagination {
              display: flex;
              align-items: center;
              justify-content: space-between;
              gap: 10px;
              margin-top: 22px;
              padding: 12px;
              background: #1B1B1B;
              border: 1px solid #3A3A3A;
              border-radius: 24px;
            }
            .ft-page-indicator {
              font-size: 13px;
              font-weight: 500;
              color: #ABABAB;
            }
            .ft-pill-btn {
              border: 1px solid #3A3A3A;
              background: #262626;
              color: #F4F4F4;
              border-radius: 999px;
              padding: 10px 16px;
              font-size: 13px;
              font-weight: 600;
              text-decoration: none;
              cursor: pointer;
              display: inline-flex;
              align-items: center;
              justify-content: center;
            }
            .ft-pill-btn:disabled {
              opacity: 0.38;
              cursor: default;
            }
            .ft-pill-primary {
              background: #FFFFFF;
              color: #101010;
              border-color: #FFFFFF;
            }
            .ft-footer-note {
              text-align: center;
              margin-top: 16px;
            }
            .ft-text-link {
              background: transparent;
              border: none;
              color: #ABABAB;
              font-size: 12px;
              text-decoration: underline;
              cursor: pointer;
            }
            .ft-skeleton-grid {
              display: grid;
              grid-template-columns: repeat(2, minmax(0, 1fr));
              gap: 12px;
              margin-bottom: 16px;
            }
            .ft-skel-card {
              height: 220px;
              border-radius: 18px;
              background: linear-gradient(110deg, #1B1B1B 30%, #262626 50%, #1B1B1B 70%);
            }
            .ft-empty-box {
              background: #1B1B1B;
              border: 1px solid #3A3A3A;
              border-radius: 24px;
              padding: 20px;
              text-align: center;
            }
            .ft-empty-title {
              font-size: 17px;
              font-weight: 600;
              color: #F4F4F4;
            }
            .ft-empty-sub {
              font-size: 13px;
              color: #ABABAB;
              line-height: 1.45;
              margin: 8px 0 16px;
            }
            .ft-empty-actions {
              display: flex;
              flex-wrap: wrap;
              gap: 8px;
              justify-content: center;
            }

            /* Watch View (YouTube-style player + Up Next below/beside) */
            .ft-watch-topbar {
              display: flex;
              align-items: center;
              justify-content: space-between;
              gap: 8px;
              padding: 12px 14px;
              border-bottom: 1px solid #2A2A2A;
              position: sticky;
              top: 0;
              background: #0E0E0E;
              z-index: 5;
            }
            .ft-watch-badges {
              display: flex;
              gap: 6px;
            }
            .ft-watch-layout {
              max-width: 1160px;
              margin: 0 auto;
              padding: 14px 14px 40px;
              display: flex;
              flex-direction: column;
              gap: 18px;
            }
            @media (min-width: 780px) {
              .ft-watch-layout {
                flex-direction: row;
                align-items: flex-start;
              }
              .ft-watch-main { flex: 1 1 64%; min-width: 0; }
              .ft-watch-aside { flex: 0 0 36%; max-width: 390px; }
            }
            .ft-player-box {
              position: relative;
              width: 100%;
              background: #000000;
              border-radius: 20px;
              overflow: hidden;
              border: 1px solid #2A2A2A;
            }
            .ft-player-box video {
              width: 100%;
              max-height: 68vh;
              display: block;
              background: #000000;
              object-fit: contain;
            }
            .ft-player-fallback {
              padding: 40px 20px;
              text-align: center;
              color: #ABABAB;
            }
            .ft-ended-banner {
              display: flex;
              align-items: center;
              justify-content: space-between;
              gap: 10px;
              padding: 10px 14px;
              background: #1B1B1B;
              border-top: 1px solid #3A3A3A;
              font-size: 13px;
              color: #F4F4F4;
            }
            .ft-video-info {
              background: #1B1B1B;
              border: 1px solid #2A2A2A;
              border-radius: 20px;
              padding: 16px;
              margin-top: 12px;
            }
            .ft-video-title {
              font-size: 16px;
              font-weight: 600;
              line-height: 1.4;
              margin: 0 0 12px;
              color: #F4F4F4;
            }
            .ft-creator-row {
              display: flex;
              align-items: center;
              justify-content: space-between;
              gap: 10px;
            }
            .ft-creator-left {
              display: flex;
              align-items: center;
              gap: 10px;
              min-width: 0;
            }
            .ft-creator-name {
              font-size: 14px;
              font-weight: 600;
              color: #F4F4F4;
            }
            .ft-creator-sub {
              font-size: 12px;
              color: #ABABAB;
            }
            .ft-music-line {
              margin-top: 10px;
              font-size: 12.5px;
              color: #ABABAB;
            }
            .ft-action-row {
              display: flex;
              flex-wrap: wrap;
              gap: 8px;
              margin-top: 14px;
            }
            .ft-watch-aside {
              background: #1B1B1B;
              border: 1px solid #2A2A2A;
              border-radius: 20px;
              padding: 14px;
            }
            .ft-aside-head {
              display: flex;
              align-items: baseline;
              justify-content: space-between;
              margin-bottom: 12px;
            }
            .ft-aside-title {
              font-size: 15px;
              font-weight: 600;
              color: #F4F4F4;
            }
            .ft-aside-sub {
              font-size: 12px;
              color: #ABABAB;
            }
            .ft-upnext-row {
              width: 100%;
              display: flex;
              gap: 10px;
              padding: 8px;
              margin-bottom: 6px;
              background: #141414;
              border: 1px solid #262626;
              border-radius: 14px;
              color: #F4F4F4;
              text-align: left;
              cursor: pointer;
            }
            .ft-upnext-thumb {
              position: relative;
              width: 96px;
              height: 68px;
              border-radius: 10px;
              overflow: hidden;
              flex-shrink: 0;
              background: #262626;
            }
            .ft-upnext-thumb img {
              width: 100%;
              height: 100%;
              object-fit: cover;
            }
            .ft-upnext-meta {
              min-width: 0;
              flex: 1;
              display: flex;
              flex-direction: column;
              justify-content: center;
            }
            .ft-upnext-title {
              font-size: 13px;
              font-weight: 500;
              line-height: 1.3;
              display: -webkit-box;
              -webkit-line-clamp: 2;
              -webkit-box-orient: vertical;
              overflow: hidden;
            }
            .ft-upnext-sub {
              font-size: 11.5px;
              color: #ABABAB;
              margin-top: 4px;
            }
            .ft-empty-note {
              font-size: 13px;
              color: #ABABAB;
              padding: 8px 0;
            }
            """.trimIndent()
        )

        return sb.toString()
    }
}
