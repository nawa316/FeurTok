package com.feurtok.app.core

/**
 * Builds the runtime CSS + JavaScript payloads injected into tiktok.com.
 *
 * Architecture (two-stage, zero race condition):
 *  1. [buildDocumentStartHookScript] is registered via WebViewCompat.addDocumentStartJavaScript
 *     so it runs BEFORE any TikTok JavaScript executes. It wraps `window.fetch` and
 *     `XMLHttpRequest` immediately, buffering every feed JSON response into
 *     `window.__feurtokEarlyBuffer` and enforcing the anti-infinite-scroll gate per feed.
 *  2. [buildInjectionScript] injects monochrome CSS (covering FYP grid, Watch View,
 *     Search, and Profile pages) and mounts the YouTube-style paginated FYP/Following grid
 *     plus non-swipe Watch View with finite "Rekomendasi Selanjutnya" recommendations.
 */
object TikTokScriptBuilder {

    /**
     * Lightweight hook script meant to execute at document-start (before TikTok's bundles load).
     * Idempotent so it is safe even if called more than once.
     */
    fun buildDocumentStartHookScript(): String = """
        (function() {
          if (window.__feurtokEarlyHookInstalled) return;
          window.__feurtokEarlyHookInstalled = true;

          window.__feurtokEarlyBuffer = window.__feurtokEarlyBuffer || [];
          window.__feurtokAuthRequired = false;

          // Hint TikTok web toward dark mode natively before its React root mounts,
          // enforce mobile device-width viewport (no horizontal scrolling), and prevent white flash.
          try {
            localStorage.setItem('tiktok_webapp_theme', 'dark');
            localStorage.setItem('webapp_theme', 'dark');
            const ensureViewport = function() {
              const head = document.head || document.documentElement;
              if (!head) return;
              let vp = document.querySelector('meta[name="viewport"]');
              if (!vp) {
                vp = document.createElement('meta');
                vp.setAttribute('name', 'viewport');
                head.appendChild(vp);
              }
              vp.setAttribute('content', 'width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no');
              if (!document.getElementById('feurtok-early-dark')) {
                const s = document.createElement('style');
                s.id = 'feurtok-early-dark';
                s.textContent = 'html,body{background-color:#0E0E0E!important;color:#F4F4F4!important;color-scheme:dark!important;width:100%!important;max-width:100vw!important;min-width:0!important;overflow-x:hidden!important;}';
                head.appendChild(s);
              }
            };
            ensureViewport();
            document.addEventListener('DOMContentLoaded', ensureViewport);
          } catch (_) {}

          function isCapturableUrl(url) {
            const u = String(url || '').toLowerCase();
            return u.includes('/api/recommend/item_list') ||
              u.includes('/api/following/item_list') ||
              u.includes('/api/related/item_list') ||
              u.includes('/api/explore/item_list') ||
              u.includes('/api/post/item_list') ||
              u.includes('/api/search/') ||
              u.includes('/api/item/detail') ||
              u.includes('/node/share/discover');
          }

          function isPaginatedFeedUrl(url) {
            const u = String(url || '').toLowerCase();
            return u.includes('/api/recommend/item_list') || u.includes('/api/following/item_list');
          }

          function shouldGateEarly(url) {
            if (typeof window.__feurtokShouldGateUrl === 'function') {
              return window.__feurtokShouldGateUrl(url);
            }
            return false;
          }

          function pushEarlyPayload(json, url) {
            if (!json || typeof json !== 'object') return;
            if (typeof window.__feurtokIngestPayload === 'function') {
              window.__feurtokIngestPayload(json, url);
            } else {
              window.__feurtokEarlyBuffer.push({ json: json, url: String(url || '') });
              if (window.__feurtokEarlyBuffer.length > 40) {
                window.__feurtokEarlyBuffer.shift();
              }
            }
          }

          const origFetch = window.fetch;
          if (typeof origFetch === 'function') {
            window.fetch = function(input, init) {
              const url = typeof input === 'string' ? input : (input && input.url ? input.url : '');
              if (isPaginatedFeedUrl(url) && shouldGateEarly(url)) {
                return Promise.resolve(new Response(JSON.stringify({ statusCode: 0, itemList: [], hasMore: true }), {
                  status: 200,
                  headers: { 'Content-Type': 'application/json' }
                }));
              }
              return origFetch.apply(this, arguments).then(function(resp) {
                if (isCapturableUrl(url)) {
                  try {
                    resp.clone().json().then(function(j) { pushEarlyPayload(j, url); }).catch(function() {});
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
            if (isPaginatedFeedUrl(url) && shouldGateEarly(url)) {
              try {
                Object.defineProperty(this, 'readyState', { value: 4, configurable: true });
                Object.defineProperty(this, 'status', { value: 200, configurable: true });
                Object.defineProperty(this, 'responseText', { value: '{"statusCode":0,"itemList":[],"hasMore":true}', configurable: true });
                if (typeof this.onreadystatechange === 'function') this.onreadystatechange();
                if (typeof this.onload === 'function') this.onload();
              } catch (_) {}
              return;
            }
            if (isCapturableUrl(url)) {
              this.addEventListener('load', function() {
                try {
                  const json = JSON.parse(this.responseText);
                  pushEarlyPayload(json, url);
                } catch (_) {}
              });
            }
            return origXhrSend.apply(this, arguments);
          };
        })();
    """.trimIndent()

    fun buildInjectionScript(
        effectiveBlocked: Set<Surface>,
        feedLayout: FeedLayout,
        pageBatchSize: Int,
        videoLinkBehavior: VideoLinkBehavior,
        forcePureDark: Boolean,
        backgroundPlayback: Boolean,
    ): String {
        val earlyHook = buildDocumentStartHookScript()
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
            $earlyHook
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

              // --- Isolated Per-Feed State (FYP vs Following never collide!) ---
              const PAGE_SIZE_PRESETS = [4, 8, 12, 16, 20];

              function createFeedState() {
                return {
                  items: [],
                  itemMap: Object.create(null),
                  page: 1,
                  pendingNextPage: 0,
                  allowFetchUntil: Date.now() + 18000,
                  loadingNext: false,
                  authRequired: false,
                  emptySince: Date.now(),
                  autoNudgeCount: 0,
                  lastTargetPage: 1
                };
              }

              function getNeededItemCount(feed) {
                const targetPage = Math.max(feed.page, feed.pendingNextPage || feed.page);
                return targetPage * window.__feurtokCfg.pageBatchSize;
              }

              const state = {
                feeds: {
                  fyp: createFeedState(),
                  following: createFeedState()
                },
                allMap: Object.create(null),
                relatedPool: [],
                durationFilter: 'all', // all | short | medium | long
                watchVideo: null,
                watchSpeed: 1.0,
                watchLoop: false,
                nativeBypass: false,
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
                  const href = location.href;
                  if (window.__feurtokLastNotifiedUrl === href) return;
                  window.__feurtokLastNotifiedUrl = href;
                  if (window.FeurTokBridge && typeof window.FeurTokBridge.onUrlChanged === 'function') {
                    window.FeurTokBridge.onUrlChanged(href);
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

              function notifyBridgeUserProfile(uniqueId) {
                if (!uniqueId) return;
                const clean = String(uniqueId).trim().replace(/^@/, '');
                if (!clean || clean === '_' || clean === 'profile') return;
                if (window.__feurtokLastReportedUser === clean) return;
                window.__feurtokLastReportedUser = clean;
                try {
                  if (window.FeurTokBridge && typeof window.FeurTokBridge.onUserProfileDetected === 'function') {
                    window.FeurTokBridge.onUserProfileDetected(clean);
                  }
                } catch (_) {}
              }

              function detectLoggedInUser() {
                try {
                  const univ = document.getElementById('__UNIVERSAL_DATA_FOR_REHYDRATION__');
                  if (univ && univ.textContent) {
                    const data = JSON.parse(univ.textContent);
                    const appCtx = data && data.__DEFAULT_SCOPE__ && data.__DEFAULT_SCOPE__['webapp.app-context'];
                    const uid = appCtx && appCtx.user && (appCtx.user.uniqueId || appCtx.user.unique_id);
                    if (uid) {
                      notifyBridgeUserProfile(uid);
                      return uid;
                    }
                  }
                } catch (_) {}
                try {
                  const navProfile = document.querySelector('a[data-e2e="nav-profile"]');
                  const href = navProfile ? (navProfile.getAttribute('href') || '') : '';
                  const m = href.match(/^\/@([^/?#]+)/);
                  if (m && m[1]) {
                    const uid = decodeURIComponent(m[1]);
                    notifyBridgeUserProfile(uid);
                    return uid;
                  }
                } catch (_) {}
                return window.__feurtokLastReportedUser || '';
              }

              function ensureMobileViewport() {
                try {
                  let vp = document.querySelector('meta[name="viewport"]');
                  if (!vp && document.head) {
                    vp = document.createElement('meta');
                    vp.setAttribute('name', 'viewport');
                    document.head.appendChild(vp);
                  }
                  if (vp) {
                    vp.setAttribute('content', 'width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no');
                  }
                } catch (_) {}
              }

              // --- Route & Feed Helpers ---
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

              function isFollowingRoute(pathname) {
                const p = (pathname || '/').toLowerCase();
                return p === '/following' || p.startsWith('/following/');
              }

              function isFypRoute(pathname) {
                const p = (pathname || '/').toLowerCase().replace(/\/+$/, '') || '/';
                return p === '/' || p === '/foryou' || p === '/en' || p === '/id';
              }

              function isFeedRoute(pathname) {
                return isFypRoute(pathname) || isFollowingRoute(pathname);
              }

              function currentFeedKey() {
                return isFollowingRoute(location.pathname) ? 'following' : 'fyp';
              }

              function currentFeedState() {
                return state.feeds[currentFeedKey()];
              }

              function isSearchRoute(pathname) {
                const p = (pathname || '/').toLowerCase();
                return p === '/search' || p.startsWith('/search/');
              }

              function isProfileRoute(pathname) {
                const p = (pathname || '/').toLowerCase();
                return p === '/profile' || p.startsWith('/profile/') || (p.startsWith('/@') && !p.includes('/video/'));
              }

              function isLoginRoute(pathname) {
                const p = (pathname || '/').toLowerCase();
                return p.startsWith('/login') || p.startsWith('/signup') || p.startsWith('/passport');
              }

              function updateRouteClasses() {
                const root = document.documentElement;
                if (!root) return;
                root.classList.toggle('feurtok-dark', !!window.__feurtokCfg.forcePureDark);
                root.classList.toggle('feurtok-search-page', isSearchRoute(location.pathname));
                root.classList.toggle('feurtok-profile-page', isProfileRoute(location.pathname));
                root.classList.toggle('feurtok-login-page', isLoginRoute(location.pathname));
                root.classList.toggle('feurtok-shell-open', isYtGridActive() || !!state.watchVideo);
              }

              // Yield ONLY to real login pages or verification challenges (not generic dismissible promo modals).
              function isAuthOrVerifyPresent() {
                const p = (location.pathname || '').toLowerCase();
                if (p.startsWith('/login') || p.startsWith('/signup') || p.startsWith('/passport')) return true;
                if (document.querySelector('#tiktok-verify-ele, .captcha_verify_container, iframe[src*="captcha"], iframe[src*="verify"]')) {
                  return true;
                }
                return false;
              }

              // --- Robust Multi-Source Video Extraction ---
              function pickFirstUrl(val) {
                if (!val) return '';
                if (typeof val === 'string') return val;
                if (Array.isArray(val)) {
                  for (let i = 0; i < val.length; i++) {
                    if (typeof val[i] === 'string' && val[i].startsWith('http')) return val[i];
                  }
                }
                if (typeof val === 'object') {
                  if (Array.isArray(val.url_list) && val.url_list.length) return pickFirstUrl(val.url_list);
                  if (Array.isArray(val.UrlList) && val.UrlList.length) return pickFirstUrl(val.UrlList);
                }
                return '';
              }

              function normalizeItem(raw, source) {
                if (!raw || typeof raw !== 'object') return null;
                const id = String(raw.id || raw.aweme_id || raw.itemId || '').trim();
                if (!/^\d{6,}$/.test(id)) return null;
                if (window.__feurtokCfg.blockAds && (raw.isAd || raw.adAuthorization || raw.adLabelVersion || raw.is_ads)) {
                  return null;
                }
                if (window.__feurtokCfg.blockLive && (raw.liveRoomInfo || raw.roomId || raw.cellRoom || raw.isLive)) {
                  return null;
                }
                const author = raw.author || raw.authorInfo || {};
                const uniqueId = String(author.uniqueId || author.unique_id || raw.authorUniqueId || 'creator').trim();
                const nickname = String(author.nickname || author.nickName || uniqueId).trim();
                const avatar = pickFirstUrl(author.avatarThumb) || pickFirstUrl(author.avatar_thumb) ||
                  pickFirstUrl(author.avatarMedium) || pickFirstUrl(author.avatarLarger) || '';
                const video = raw.video || {};
                const cover = pickFirstUrl(video.cover) || pickFirstUrl(video.originCover) ||
                  pickFirstUrl(video.origin_cover) || pickFirstUrl(video.dynamicCover) ||
                  pickFirstUrl(video.reflowCover) || pickFirstUrl(raw.cover) || '';
                let playAddr = pickFirstUrl(video.playAddr) || pickFirstUrl(video.play_addr) ||
                  pickFirstUrl(video.downloadAddr) || pickFirstUrl(video.download_addr) || '';
                if (!playAddr && Array.isArray(video.bitrateInfo)) {
                  for (let i = 0; i < video.bitrateInfo.length; i++) {
                    const bi = video.bitrateInfo[i];
                    const cand = pickFirstUrl(bi && bi.PlayAddr);
                    if (cand) { playAddr = cand; break; }
                  }
                }
                const rawDur = Number(video.duration || raw.duration || 0);
                const duration = rawDur > 10000 ? Math.round(rawDur / 1000) : rawDur;
                const stats = raw.stats || raw.statsV2 || raw.statistics || {};
                const views = Number(stats.playCount || stats.play_count || 0);
                const likes = Number(stats.diggCount || stats.digg_count || 0);
                const comments = Number(stats.commentCount || stats.comment_count || 0);
                const music = raw.music || {};
                const musicTitle = String(music.title || '').trim();
                const desc = String(raw.desc || raw.title || '').trim() || ('Video by @' + uniqueId);
                const webUrl = 'https://www.tiktok.com/@' + encodeURIComponent(uniqueId) + '/video/' + encodeURIComponent(id);

                return {
                  id: id,
                  desc: desc,
                  uniqueId: uniqueId,
                  nickname: nickname,
                  avatar: avatar,
                  cover: cover,
                  playAddr: playAddr,
                  duration: duration,
                  views: views,
                  likes: likes,
                  comments: comments,
                  musicTitle: musicTitle,
                  webUrl: webUrl,
                  source: source || currentFeedKey()
                };
              }

              // Deep-walk any TikTok JSON response (up to depth 6) to find video item structs reliably.
              function extractVideoObjects(root, maxDepth) {
                const results = [];
                const visited = new Set();
                function walk(node, depth) {
                  if (!node || typeof node !== 'object' || depth > maxDepth) return;
                  if (visited.has(node)) return;
                  visited.add(node);

                  if (Array.isArray(node)) {
                    for (let i = 0; i < node.length; i++) {
                      walk(node[i], depth + 1);
                    }
                    return;
                  }

                  const hasId = (typeof node.id === 'string' || typeof node.id === 'number' || typeof node.aweme_id === 'string');
                  const hasVideo = node.video && typeof node.video === 'object';
                  const hasAuthor = node.author && typeof node.author === 'object';
                  if (hasId && (hasVideo || hasAuthor)) {
                    results.push(node);
                    return;
                  }

                  const keys = Object.keys(node);
                  for (let i = 0; i < keys.length; i++) {
                    const k = keys[i];
                    if (k === 'author' || k === 'music' || k === 'stats' || k === 'challenges' || k === 'textExtra') continue;
                    walk(node[k], depth + 1);
                  }
                }
                walk(root, 0);
                return results;
              }

              function mergeIntoMap(targetMap, targetList, item) {
                if (!targetMap[item.id]) {
                  targetMap[item.id] = item;
                  targetList.push(item);
                  return true;
                }
                const existing = targetMap[item.id];
                if (!existing.playAddr && item.playAddr) existing.playAddr = item.playAddr;
                if (!existing.cover && item.cover) existing.cover = item.cover;
                if (!existing.avatar && item.avatar) existing.avatar = item.avatar;
                if (!existing.duration && item.duration) existing.duration = item.duration;
                if (!existing.views && item.views) existing.views = item.views;
                if (!existing.likes && item.likes) existing.likes = item.likes;
                if (existing.desc.startsWith('Video by @') && item.desc && !item.desc.startsWith('Video by @')) {
                  existing.desc = item.desc;
                }
                return false;
              }

              function addItems(rawList, source) {
                if (!Array.isArray(rawList) || rawList.length === 0) return 0;
                let addedToActive = 0;
                for (let i = 0; i < rawList.length; i++) {
                  const item = normalizeItem(rawList[i], source);
                  if (!item) continue;

                  // Keep global lookup enriched for Watch View & link interception
                  if (!state.allMap[item.id]) {
                    state.allMap[item.id] = item;
                  } else {
                    const ex = state.allMap[item.id];
                    if (!ex.playAddr && item.playAddr) ex.playAddr = item.playAddr;
                    if (!ex.cover && item.cover) ex.cover = item.cover;
                    if (!ex.avatar && item.avatar) ex.avatar = item.avatar;
                  }

                  if (source === 'related') {
                    if (!state.relatedPool.some(x => x.id === item.id)) {
                      state.relatedPool.push(item);
                    }
                    continue;
                  }

                  if (source === 'fyp' || source === 'following') {
                    const feed = state.feeds[source];
                    const didAdd = mergeIntoMap(feed.itemMap, feed.items, item);
                    if (didAdd && source === currentFeedKey()) {
                      addedToActive++;
                    }
                  }
                }

                if (addedToActive > 0) {
                  const activeFeed = currentFeedState();
                  activeFeed.authRequired = false;
                  const filteredCount = filteredPool(activeFeed).length;
                  const pageSize = window.__feurtokCfg.pageBatchSize;

                  if (activeFeed.pendingNextPage > 0) {
                    const neededForNext = activeFeed.pendingNextPage * pageSize;
                    if (filteredCount >= neededForNext) {
                      activeFeed.page = activeFeed.pendingNextPage;
                      activeFeed.pendingNextPage = 0;
                      activeFeed.loadingNext = false;
                      activeFeed.allowFetchUntil = 0;
                      const shell = document.getElementById('feurtok-yt-shell');
                      if (shell) shell.scrollTop = 0;
                    }
                  } else if (filteredCount >= activeFeed.page * pageSize) {
                    // Exact batch for current page is full — lock fetch gate immediately!
                    activeFeed.loadingNext = false;
                    activeFeed.allowFetchUntil = 0;
                  }
                  renderShell();
                }
                return addedToActive;
              }

              function classifySourceFromUrl(url) {
                const u = String(url || '').toLowerCase();
                if (u.includes('/related/')) return 'related';
                if (u.includes('/following/') || u.includes('from_page=following')) return 'following';
                if (u.includes('/recommend/') || u.includes('/explore/') || u.includes('/discover')) {
                  return isFollowingRoute(location.pathname) ? 'following' : 'fyp';
                }
                if (u.includes('/search/')) return 'search';
                if (u.includes('/post/')) return 'profile';
                return currentFeedKey();
              }

              function ingestJsonPayload(json, url) {
                if (!json || typeof json !== 'object') return;
                const source = classifySourceFromUrl(url);

                // Detect logged-out Following API responses so we can offer a clean Sign-in button
                if (source === 'following') {
                  const sc = Number(json.statusCode || json.status_code || 0);
                  const list = json.itemList || json.aweme_list || [];
                  if ((sc === 10201 || sc === 100004 || sc === 8 || sc === 2483) && list.length === 0) {
                    state.feeds.following.authRequired = true;
                    state.feeds.following.loadingNext = false;
                    renderShell();
                  }
                }

                const extracted = extractVideoObjects(json, 6);
                if (extracted.length > 0) {
                  addItems(extracted, source);
                }
              }

              window.__feurtokIngestPayload = ingestJsonPayload;

              // Drain anything captured by document-start hook before this script ran!
              if (Array.isArray(window.__feurtokEarlyBuffer) && window.__feurtokEarlyBuffer.length > 0) {
                const buffered = window.__feurtokEarlyBuffer.splice(0, window.__feurtokEarlyBuffer.length);
                for (let i = 0; i < buffered.length; i++) {
                  ingestJsonPayload(buffered[i].json, buffered[i].url);
                }
              }

              // Per-feed anti-infinite-scroll fetch gate
              window.__feurtokShouldGateUrl = function(url) {
                if (!window.__feurtokCfg.blockInfiniteScroll) return false;
                if (state.nativeBypass) return false;
                const source = classifySourceFromUrl(url);
                if (source !== 'fyp' && source !== 'following') return false;
                const feed = state.feeds[source];
                const minNeeded = getNeededItemCount(feed);
                // NEVER gate until the current/requested page actually has a full batch!
                if (filteredPool(feed).length < minNeeded) return false;
                if (Date.now() <= feed.allowFetchUntil) return false;
                return true;
              };

              function harvestSsrData() {
                const src = currentFeedKey();
                try {
                  const univ = document.getElementById('__UNIVERSAL_DATA_FOR_REHYDRATION__');
                  if (univ && univ.textContent) {
                    const data = JSON.parse(univ.textContent);
                    const extracted = extractVideoObjects(data, 6);
                    if (extracted.length > 0) addItems(extracted, src);
                  }
                } catch (_) {}

                try {
                  const sigi = document.getElementById('SIGI_STATE');
                  if (sigi && sigi.textContent) {
                    const data = JSON.parse(sigi.textContent);
                    const extracted = extractVideoObjects(data, 5);
                    if (extracted.length > 0) addItems(extracted, src);
                  }
                } catch (_) {}
              }

              // React Fiber + DOM fallback harvester (extracts items even from mobile cards without <a> links)
              function extractFromReactFiber(el) {
                if (!el) return null;
                try {
                  const keys = Object.keys(el);
                  let fiber = null;
                  for (let i = 0; i < keys.length; i++) {
                    if (keys[i].startsWith('__reactFiber') || keys[i].startsWith('__reactInternalInstance')) {
                      fiber = el[keys[i]];
                      break;
                    }
                  }
                  let cur = fiber;
                  for (let depth = 0; cur && depth < 12; depth++) {
                    const p = cur.memoizedProps || cur.pendingProps;
                    if (p && typeof p === 'object') {
                      const cand = p.item || p.aweme || p.videoData || p.data || p.itemInfo;
                      if (cand && typeof cand === 'object' && (cand.id || cand.aweme_id) && (cand.video || cand.author)) {
                        return cand;
                      }
                    }
                    cur = cur.return;
                  }
                } catch (_) {}
                return null;
              }

              function harvestDomFallback() {
                if (!isFeedRoute(location.pathname) && !location.pathname.includes('/video/')) return;
                const src = currentFeedKey();
                const nodes = document.querySelectorAll(
                  '[data-e2e="recommend-list-item-container"], [data-e2e="explore-item"], [data-e2e="user-post-item"], article, [id^="xgwrapper-"], video'
                );
                const extracted = [];
                for (let i = 0; i < nodes.length; i++) {
                  const el = nodes[i];
                  if (el.closest('#feurtok-yt-shell, #feurtok-watch-shell')) continue;

                  // 1. Try React Fiber first (gives full rich TikTok metadata!)
                  const fiberItem = extractFromReactFiber(el);
                  if (fiberItem) {
                    extracted.push(fiberItem);
                    continue;
                  }

                  // 2. Fallback to DOM attributes (links or xgwrapper-<idx>-<videoId>)
                  let id = '';
                  let uniqueId = 'creator';
                  const link = el.querySelector ? el.querySelector('a[href*="/video/"]') : null;
                  const href = link ? (link.getAttribute('href') || '') : '';
                  const m = href.match(/\/@([^/]+)\/video\/(\d{6,})/);
                  if (m) {
                    uniqueId = decodeURIComponent(m[1]);
                    id = m[2];
                  } else if (el.id) {
                    const xm = el.id.match(/(\d{15,22})/);
                    if (xm) id = xm[1];
                  }
                  if (!id || state.allMap[id]) continue;

                  const container = el.closest('article, [data-e2e="recommend-list-item-container"]') || el;
                  const authorLink = container.querySelector('a[href^="/@"]');
                  if (authorLink && uniqueId === 'creator') {
                    const am = (authorLink.getAttribute('href') || '').match(/^\/@([^/?]+)/);
                    if (am) uniqueId = decodeURIComponent(am[1]);
                  }
                  const img = container.querySelector('img[src^="http"]');
                  const video = el.tagName === 'VIDEO' ? el : container.querySelector('video');
                  const descEl = container.querySelector('[data-e2e="video-desc"], [data-e2e="browse-video-desc"], h1, p');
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
                  addItems(extracted, src);
                }
              }

              function detectFollowingLoginRequiredFromDom() {
                if (!isFollowingRoute(location.pathname)) return false;
                const feed = state.feeds.following;
                if (feed.items.length > 0) return false;
                const bodyText = (document.body ? document.body.innerText : '').toLowerCase();
                if (
                  bodyText.includes('log in to follow') ||
                  bodyText.includes('masuk untuk mengikuti') ||
                  bodyText.includes('login to view') ||
                  (bodyText.includes('following') && bodyText.includes('log in') && document.querySelectorAll('video').length === 0)
                ) {
                  return true;
                }
                return feed.authRequired;
              }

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
                if (window.__feurtokCfg.blockFyp && isFypRoute(location.pathname)) return false;
                if (state.nativeBypass) return false;
                if (isAuthOrVerifyPresent()) return false;
                return isFeedRoute(location.pathname);
              }

              function filteredPool(feed) {
                const f = state.durationFilter;
                return feed.items.filter(function(item) {
                  if (f === 'all') return true;
                  const d = Number(item.duration) || 0;
                  if (f === 'short') return d > 0 && d <= 30;
                  if (f === 'medium') return d > 30 && d <= 120;
                  if (f === 'long') return d > 120;
                  return true;
                });
              }

              function nudgeNativeFeedLoader() {
                try {
                  const candidates = [
                    document.querySelector('[data-e2e="recommend-list-item-container"]')?.parentElement,
                    document.querySelector('#main-content-homepage_hot'),
                    document.querySelector('#app'),
                    document.scrollingElement,
                    document.body
                  ];
                  for (let i = 0; i < candidates.length; i++) {
                    const c = candidates[i];
                    if (c && c.scrollHeight > c.clientHeight) {
                      c.scrollTop = c.scrollHeight;
                      c.dispatchEvent(new Event('scroll', { bubbles: true }));
                    }
                  }
                  window.scrollTo(0, document.body.scrollHeight);
                  window.dispatchEvent(new Event('scroll'));
                  window.dispatchEvent(new WheelEvent('wheel', { deltaY: 900, bubbles: true }));
                  document.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', code: 'ArrowDown', keyCode: 40, bubbles: true }));
                } catch (_) {}
              }

              function requestNextBatchFromTikTok(targetPage) {
                const feed = currentFeedState();
                const pageSize = window.__feurtokCfg.pageBatchSize;
                const desiredPage = targetPage || (feed.page + 1);
                const needed = desiredPage * pageSize;

                feed.pendingNextPage = desiredPage;
                feed.loadingNext = true;
                feed.allowFetchUntil = Date.now() + 12000;
                renderShell();

                let attempts = 0;
                function stepNudge() {
                  harvestSsrData();
                  harvestDomFallback();
                  const curCount = filteredPool(feed).length;
                  if (curCount >= needed) {
                    feed.page = desiredPage;
                    feed.pendingNextPage = 0;
                    feed.loadingNext = false;
                    feed.allowFetchUntil = 0;
                    const shell = document.getElementById('feurtok-yt-shell');
                    if (shell) shell.scrollTop = 0;
                    renderShell();
                    return;
                  }
                  attempts++;
                  if (attempts <= 5 && feed.loadingNext) {
                    nudgeNativeFeedLoader();
                    setTimeout(stepNudge, 950);
                  } else if (feed.loadingNext) {
                    // Timeout reached: advance if we have at least 1 video for desiredPage, else stay cleanly.
                    if (curCount > (desiredPage - 1) * pageSize) {
                      feed.page = desiredPage;
                      const shell = document.getElementById('feurtok-yt-shell');
                      if (shell) shell.scrollTop = 0;
                    }
                    feed.pendingNextPage = 0;
                    feed.loadingNext = false;
                    feed.allowFetchUntil = 0;
                    renderShell();
                  }
                }
                stepNudge();
              }

              function enforceProfileMobileWidth() {
                if (!isProfileRoute(location.pathname)) return;
                try {
                  const vw = Math.max(window.innerWidth || 0, document.documentElement.clientWidth || 0);
                  if (!vw) return;
                  const els = document.querySelectorAll('#app, main, header, section, div');
                  for (let i = 0; i < els.length; i++) {
                    const el = els[i];
                    if (el.closest('#feurtok-yt-shell, #feurtok-watch-shell')) continue;
                    const st = el.style;
                    if (st) {
                      if (st.minWidth && st.minWidth !== '0px') st.minWidth = '0px';
                      if (st.marginLeft && parseFloat(st.marginLeft) > 40) st.marginLeft = '0px';
                      if (st.paddingLeft && parseFloat(st.paddingLeft) > 60) st.paddingLeft = '10px';
                      if (st.width && st.width.endsWith('px') && parseFloat(st.width) > vw) {
                        st.width = '100%';
                      }
                    }
                  }
                } catch (_) {}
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
                const feed = currentFeedState();
                if (feed.page > 1 && isYtGridActive()) {
                  feed.page -= 1;
                  renderShell();
                  return true;
                }
                return false;
              };

              function getUpNextItems(currentId) {
                const merged = [];
                const seen = Object.create(null);
                seen[currentId] = true;
                const activeFeed = currentFeedState();
                const otherFeed = currentFeedKey() === 'fyp' ? state.feeds.following : state.feeds.fyp;
                const sources = [state.relatedPool, activeFeed.items, otherFeed.items];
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
                    const target = state.allMap[vid] || state.relatedPool.find(x => x.id === vid);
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
                  updateRouteClasses();
                  return;
                }
                if (!shell) {
                  shell = document.createElement('div');
                  shell.id = 'feurtok-yt-shell';
                  document.body.appendChild(shell);
                }
                shell.style.display = 'block';
                updateRouteClasses();

                const cfg = window.__feurtokCfg;
                const feedKey = currentFeedKey();
                const feed = state.feeds[feedKey];
                const items = filteredPool(feed);
                const pageSize = cfg.pageBatchSize;
                const totalPages = Math.max(1, Math.ceil(items.length / pageSize));
                if (feed.page > totalPages) feed.page = totalPages;
                const start = (feed.page - 1) * pageSize;
                const pageItems = items.slice(start, start + pageSize);
                const heading = feedKey === 'following' ? 'Following' : 'For You';
                const needsLogin = feedKey === 'following' && detectFollowingLoginRequiredFromDom();

                const chips = [
                  { id: 'all', label: 'All' },
                  { id: 'short', label: '< 30s' },
                  { id: 'medium', label: '30s–2m' },
                  { id: 'long', label: '> 2m' }
                ];

                let cardsHtml = '';
                if (pageItems.length === 0) {
                  if (needsLogin) {
                    cardsHtml = '<div class="ft-empty-box">' +
                      '<div class="ft-empty-title">Login untuk melihat Following</div>' +
                      '<div class="ft-empty-sub">Gunakan login Email / Username / No. HP (bisa pakai kode verifikasi ke Gmail). Tombol Google OAuth diblokir oleh Google di dalam WebView.</div>' +
                      '<div class="ft-empty-actions">' +
                        '<button type="button" class="ft-pill-btn ft-pill-primary" id="ft-signin-btn">Login Email / HP</button>' +
                        '<button type="button" class="ft-pill-btn" id="ft-retry-batch">Coba lagi</button>' +
                      '</div>' +
                    '</div>';
                  } else if (feed.items.length === 0) {
                    cardsHtml = '<div class="ft-skeleton-grid">' +
                      '<div class="ft-skel-card"></div><div class="ft-skel-card"></div>' +
                      '<div class="ft-skel-card"></div><div class="ft-skel-card"></div>' +
                    '</div>' +
                    '<div class="ft-empty-box">' +
                      '<div class="ft-empty-title">Loading ' + heading + ' batch…</div>' +
                      '<div class="ft-empty-sub">FeurTok collects TikTok videos into a calm, paginated YouTube-style grid. If TikTok asks you to verify or sign in, use the button below.</div>' +
                      '<div class="ft-empty-actions">' +
                        '<button type="button" class="ft-pill-btn ft-pill-primary" id="ft-retry-batch">Muat ulang batch</button>' +
                        '<button type="button" class="ft-pill-btn" id="ft-native-toggle">Tampilkan TikTok asli / Login</button>' +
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

                const hasFullNextPage = items.length >= ((feed.page + 1) * pageSize);
                const nextLabel = feed.loadingNext
                  ? ('Memuat +' + pageSize + '…')
                  : (hasFullNextPage ? ('Halaman ' + (feed.page + 1) + ' →') : ('Muat Berikutnya (+' + pageSize + ')'));

                shell.innerHTML =
                  '<div class="ft-shell-inner">' +
                    '<div class="ft-feed-header">' +
                      '<div>' +
                        '<div class="ft-feed-title">' + heading + '</div>' +
                        '<div class="ft-feed-subtitle">Hal ' + feed.page + ' · ' + pageItems.length + '/' + pageSize + ' video · Tanpa infinite scroll</div>' +
                      '</div>' +
                      '<div class="ft-header-actions">' +
                        '<button type="button" class="ft-pill-btn" id="ft-batch-btn">' + pageSize + '/hal ▾</button>' +
                        '<button type="button" class="ft-pill-btn" id="ft-refresh-btn">Refresh</button>' +
                      '</div>' +
                    '</div>' +
                    '<div class="ft-chip-bar">' +
                      chips.map(function(c) {
                        const active = state.durationFilter === c.id ? ' ft-chip-active' : '';
                        return '<button type="button" class="ft-chip' + active + '" data-filter="' + c.id + '">' + c.label + '</button>';
                      }).join('') +
                    '</div>' +
                    cardsHtml +
                    '<div class="ft-pagination">' +
                      '<button type="button" class="ft-pill-btn" id="ft-prev-btn"' + (feed.page <= 1 ? ' disabled' : '') + '>← Sebelumnya</button>' +
                      '<span class="ft-page-indicator">Hal ' + feed.page + '</span>' +
                      '<button type="button" class="ft-pill-btn ft-pill-primary" id="ft-next-btn"' + (feed.loadingNext ? ' disabled' : '') + '>' + nextLabel + '</button>' +
                    '</div>' +
                    '<div class="ft-footer-note">' +
                      '<button type="button" class="ft-text-link" id="ft-native-footer-btn">Perlu login atau verifikasi? Lihat TikTok asli sementara</button>' +
                    '</div>' +
                  '</div>';

                const cardNodes = shell.querySelectorAll('.ft-card');
                for (let i = 0; i < cardNodes.length; i++) {
                  cardNodes[i].onclick = function() {
                    const vid = this.getAttribute('data-vid');
                    const item = feed.itemMap[vid] || state.allMap[vid];
                    if (item) openWatchView(item);
                  };
                }

                const chipNodes = shell.querySelectorAll('.ft-chip');
                for (let i = 0; i < chipNodes.length; i++) {
                  chipNodes[i].onclick = function() {
                    state.durationFilter = this.getAttribute('data-filter') || 'all';
                    feed.page = 1;
                    feed.pendingNextPage = 0;
                    renderShell();
                  };
                }

                const batchBtn = shell.querySelector('#ft-batch-btn');
                if (batchBtn) {
                  batchBtn.onclick = function() {
                    const cur = window.__feurtokCfg.pageBatchSize;
                    const idx = PAGE_SIZE_PRESETS.indexOf(cur);
                    const nextSize = PAGE_SIZE_PRESETS[(idx + 1) % PAGE_SIZE_PRESETS.length];
                    window.__feurtokCfg.pageBatchSize = nextSize;
                    feed.page = 1;
                    feed.pendingNextPage = 0;
                    feed.autoNudgeCount = 0;
                    try {
                      if (window.FeurTokBridge && typeof window.FeurTokBridge.onPageBatchSizeChanged === 'function') {
                        window.FeurTokBridge.onPageBatchSizeChanged(nextSize);
                      }
                    } catch (_) {}
                    if (filteredPool(feed).length < nextSize) {
                      feed.allowFetchUntil = Date.now() + 10000;
                      nudgeNativeFeedLoader();
                    }
                    renderShell();
                  };
                }

                const prevBtn = shell.querySelector('#ft-prev-btn');
                if (prevBtn) {
                  prevBtn.onclick = function() {
                    if (feed.page > 1) {
                      feed.page -= 1;
                      feed.pendingNextPage = 0;
                      feed.loadingNext = false;
                      shell.scrollTop = 0;
                      renderShell();
                    }
                  };
                }

                const nextBtn = shell.querySelector('#ft-next-btn');
                if (nextBtn) {
                  nextBtn.onclick = function() {
                    const nextPage = feed.page + 1;
                    const needed = nextPage * pageSize;
                    if (items.length >= needed) {
                      feed.page = nextPage;
                      feed.pendingNextPage = 0;
                      shell.scrollTop = 0;
                      renderShell();
                    } else {
                      requestNextBatchFromTikTok(nextPage);
                    }
                  };
                }

                const refreshBtn = shell.querySelector('#ft-refresh-btn');
                if (refreshBtn) {
                  refreshBtn.onclick = function() {
                    state.feeds[feedKey] = createFeedState();
                    location.reload();
                  };
                }

                const retryBtn = shell.querySelector('#ft-retry-batch');
                if (retryBtn) retryBtn.onclick = function() { harvestSsrData(); harvestDomFallback(); requestNextBatchFromTikTok(feed.page); };

                const signinBtn = shell.querySelector('#ft-signin-btn');
                if (signinBtn) signinBtn.onclick = function() { location.href = 'https://www.tiktok.com/login/phone-or-email/email'; };

                const resetFilter = shell.querySelector('#ft-reset-filter');
                if (resetFilter) resetFilter.onclick = function() { state.durationFilter = 'all'; feed.page = 1; renderShell(); };

                const nativeBtns = shell.querySelectorAll('#ft-native-toggle, #ft-native-footer-btn');
                for (let i = 0; i < nativeBtns.length; i++) {
                  nativeBtns[i].onclick = function() {
                    state.nativeBypass = true;
                    renderShell();
                  };
                }
              }

              // Intercept clicks on video links anywhere (e.g. Profile grid or Search results)
              document.addEventListener('click', function(e) {
                if (!window.__feurtokCfg.openLinksInWatchView) return;
                if (e.target && e.target.closest && e.target.closest('#feurtok-yt-shell, #feurtok-watch-shell')) return;
                const anchor = e.target && e.target.closest ? e.target.closest('a[href*="/video/"]') : null;
                if (!anchor) return;
                const href = anchor.getAttribute('href') || '';
                const m = href.match(/\/@([^/]+)\/video\/(\d{6,})/);
                if (!m) return;
                const id = m[2];
                const existing = state.allMap[id];
                if (existing && existing.playAddr) {
                  e.preventDefault();
                  e.stopPropagation();
                  openWatchView(existing);
                }
              }, true);

              document.addEventListener('keydown', function(e) {
                if (!window.__feurtokCfg.blockInfiniteScroll) return;
                if (e.target && (e.target.tagName === 'INPUT' || e.target.tagName === 'TEXTAREA')) return;
                if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
                  const feed = currentFeedState();
                  if (!feed.loadingNext && (isYtGridActive() || !!state.watchVideo)) {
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
                } else if (window.__feurtokCfg.blockFyp && isFypRoute(p)) {
                  notifyBridgeBlocked('fyp_feed');
                }
              }

              window.__feurtokSweep = function() {
                if (location.pathname !== state.lastPath) {
                  state.lastPath = location.pathname;
                  state.nativeBypass = false;
                  const activeFeed = currentFeedState();
                  activeFeed.allowFetchUntil = Date.now() + 18000;
                  activeFeed.emptySince = Date.now();
                  activeFeed.autoNudgeCount = 0;
                }
                ensureMobileViewport();
                detectLoggedInUser();
                updateRouteClasses();
                enforceProfileMobileWidth();
                notifyBridgeUrl();
                checkBlockedRoutes();
                hideOpenAppPrompts();
                harvestSsrData();
                harvestDomFallback();

                if (window.__feurtokCfg.openLinksInWatchView && !state.nativeBypass && !state.watchVideo) {
                  const vm = (location.pathname || '').match(/\/video\/(\d{6,})/);
                  if (vm && state.allMap[vm[1]]) {
                    openWatchView(state.allMap[vm[1]]);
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
                ensureMobileViewport();
                hideOpenAppPrompts();
                pauseNativeBackgroundVideos();
                if (isYtGridActive() && currentFeedState().items.length === 0) {
                  harvestDomFallback();
                }
              });
              observer.observe(document.documentElement, { childList: true, subtree: true });

              // Periodic health check: auto-fills current page up to exact pageBatchSize
              // (e.g. 8 videos on Page 1), and keeps Profile width locked to phone screen.
              setInterval(function() {
                updateRouteClasses();
                enforceProfileMobileWidth();
                hideOpenAppPrompts();
                harvestSsrData();
                harvestDomFallback();
                pauseNativeBackgroundVideos();

                if (isYtGridActive()) {
                  const feed = currentFeedState();
                  const needed = getNeededItemCount(feed);
                  const curCount = filteredPool(feed).length;
                  if (curCount < needed && !feed.loadingNext && !detectFollowingLoginRequiredFromDom()) {
                    const waitedMs = Date.now() - feed.emptySince;
                    if (waitedMs > 1500 && feed.autoNudgeCount < 6) {
                      feed.autoNudgeCount++;
                      feed.allowFetchUntil = Date.now() + 10000;
                      nudgeNativeFeedLoader();
                    }
                  }
                  if (!document.getElementById('feurtok-yt-shell')) {
                    renderShell();
                  }
                }
              }, 1100);

              window.__feurtokSweep();
            })();
        """.trimIndent()
    }

    internal fun buildCss(effectiveBlocked: Set<Surface>, forcePureDark: Boolean): String {
        val sb = StringBuilder()

        // Always hide TikTok's native bottom nav bar, desktop left sidebar on mobile widths,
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
            [class*="PromoBanner"],
            [class*="DivGetApp"] {
              display: none !important;
            }
            html, body {
              width: 100% !important;
              max-width: 100% !important;
              min-width: 0 !important;
              margin: 0 !important;
              padding: 0 !important;
              overflow-x: hidden !important;
            }
            /* When FYP/Following grid or Watch View is open, lock underlying TikTok desktop DOM
               strictly inside the viewport so wide desktop elements can NEVER stretch the page. */
            html.feurtok-shell-open,
            html.feurtok-shell-open body {
              width: 100% !important;
              max-width: 100% !important;
              height: 100% !important;
              overflow: hidden !important;
            }
            html.feurtok-shell-open body > :not(#feurtok-yt-shell):not(#feurtok-watch-shell) {
              position: fixed !important;
              left: 0 !important;
              top: 0 !important;
              width: 100% !important;
              max-width: 100% !important;
              height: 100vh !important;
              overflow-x: hidden !important;
              overflow-y: auto !important;
              opacity: 0 !important;
              pointer-events: none !important;
            }
            /* Hide desktop TikTok sidebar & top bar unconditionally on phone/compact viewports */
            [data-e2e="nav-sidebar"],
            [class*="DivSideNavContainer"],
            [class*="SideNavContainer"],
            [class*="DivHeaderWrapper"],
            [data-e2e="top-header"] {
              display: none !important;
            }
            #app,
            main,
            [class*="DivLayoutContainer"],
            [class*="DivMainContainer"],
            [class*="DivBodyContainer"],
            [class*="DivContentContainer"],
            [class*="DivShareLayoutMain"],
            [class*="DivSearchWrapper"],
            [class*="DivUserContainer"] {
              margin-left: 0 !important;
              margin-right: 0 !important;
              padding-left: 10px !important;
              padding-right: 10px !important;
              width: 100% !important;
              max-width: 100% !important;
              min-width: 0 !important;
              box-sizing: border-box !important;
              overflow-x: hidden !important;
            }
            /* Strict phone-width responsive layout for Profile (/@username) */
            html.feurtok-profile-page,
            html.feurtok-profile-page body,
            html.feurtok-profile-page #app,
            html.feurtok-profile-page #main-content-others_homepage,
            html.feurtok-profile-page main,
            html.feurtok-profile-page section,
            html.feurtok-profile-page header,
            html.feurtok-profile-page [class*="DivShareLayout"],
            html.feurtok-profile-page [class*="DivShareInfo"],
            html.feurtok-profile-page [class*="DivShareTitleContainer"],
            html.feurtok-profile-page [class*="DivCountInfos"],
            html.feurtok-profile-page [class*="DivShareActions"],
            html.feurtok-profile-page [class*="DivVideoFeedTab"],
            html.feurtok-profile-page [class*="DivUserContainer"] {
              width: 100% !important;
              max-width: 100% !important;
              min-width: 0 !important;
              margin-left: 0 !important;
              margin-right: 0 !important;
              box-sizing: border-box !important;
              overflow-x: hidden !important;
            }
            html.feurtok-profile-page * {
              max-width: 100% !important;
              min-width: 0 !important;
              box-sizing: border-box !important;
            }
            html.feurtok-profile-page [class*="DivShareInfo"],
            html.feurtok-profile-page [class*="DivShareTitleContainer"],
            html.feurtok-profile-page [class*="DivCountInfos"],
            html.feurtok-profile-page [class*="DivShareActions"],
            html.feurtok-profile-page [class*="DivFeedTab"] {
              display: flex !important;
              flex-wrap: wrap !important;
              gap: 8px !important;
            }
            html.feurtok-profile-page [data-e2e="user-post-item-list"],
            html.feurtok-profile-page [data-e2e="user-liked-item-list"],
            html.feurtok-profile-page [data-e2e="favorites-item-list"],
            html.feurtok-profile-page [data-e2e="user-repost-item-list"] {
              display: grid !important;
              grid-template-columns: repeat(3, minmax(0, 1fr)) !important;
              gap: 6px !important;
              width: 100% !important;
              max-width: 100% !important;
            }
            html.feurtok-profile-page [data-e2e="user-post-item"],
            html.feurtok-profile-page [class*="DivItemContainerV2"] {
              width: 100% !important;
              min-width: 0 !important;
            }
            html.feurtok-search-page [data-e2e="search_top-item-list"],
            html.feurtok-search-page [data-e2e="search-video-item-list"] {
              display: grid !important;
              grid-template-columns: repeat(2, minmax(0, 1fr)) !important;
              gap: 10px !important;
              width: 100% !important;
              max-width: 100% !important;
            }
            """.trimIndent()
        )

        if (forcePureDark) {
            sb.appendLine(
                """
                :root, html, body {
                  --tux-colorBGPrimary: #0E0E0E !important;
                  --tux-colorBGSecondary: #1B1B1B !important;
                  --tux-colorBGTertiary: #262626 !important;
                  --tux-colorBGInput: #1B1B1B !important;
                  --tux-colorBGInput2: #262626 !important;
                  --tux-colorBGView: #0E0E0E !important;
                  --tux-colorBGCreation: #1B1B1B !important;
                  --tux-colorBGPlaceholderOpaque: #262626 !important;
                  --tux-colorTextPrimary: #F4F4F4 !important;
                  --tux-colorTextSecondary: #ABABAB !important;
                  --tux-colorTextTertiary: #8E8E8E !important;
                  --tux-colorTextQuaternary: #757575 !important;
                  --tux-colorLinePrimary: #3A3A3A !important;
                  --tux-colorLineSecondary: #2A2A2A !important;
                  --tux-colorPrimary: #FFFFFF !important;
                  --tux-colorPrimary2: #E0E0E0 !important;
                  --tux-colorSecondary: #FFFFFF !important;
                  --tux-colorConstTextInverse: #101010 !important;
                  --ui-page-background: #0E0E0E !important;
                  background-color: #0E0E0E !important;
                  color: #F4F4F4 !important;
                  color-scheme: dark !important;
                }
                html, body, #app, main, header, nav, section,
                #main-content-homepage_hot,
                #main-content-others_homepage,
                #main-content-general_search,
                #main-content-search_video,
                #main-content-search_user,
                [class*="DivLayoutContainer"],
                [class*="DivHeaderContainer"],
                [class*="DivMainContainer"],
                [class*="DivBodyContainer"],
                [class*="DivContentContainer"],
                [class*="DivSearchWrapper"],
                [class*="DivUserContainer"],
                [class*="DivShareLayoutMain"],
                [class*="DivShareLayoutHeader"] {
                  background-color: #0E0E0E !important;
                  color: #F4F4F4 !important;
                }

                /* Full Monochrome Styling for Search & Profile pages */
                html.feurtok-search-page,
                html.feurtok-search-page body,
                html.feurtok-profile-page,
                html.feurtok-profile-page body {
                  background-color: #0E0E0E !important;
                  color: #F4F4F4 !important;
                }
                html.feurtok-search-page header,
                html.feurtok-profile-page header,
                html.feurtok-search-page [class*="Header"],
                html.feurtok-profile-page [class*="Header"],
                html.feurtok-search-page [class*="TabsContainer"],
                html.feurtok-profile-page [class*="FeedTabWrapper"],
                html.feurtok-profile-page [class*="DivVideoFeedTab"] {
                  background-color: #0E0E0E !important;
                  border-color: #2A2A2A !important;
                }
                html.feurtok-search-page form,
                html.feurtok-search-page input,
                html.feurtok-search-page [data-e2e="search-box"],
                html.feurtok-search-page [data-e2e="search-user-input"] {
                  background-color: #1B1B1B !important;
                  color: #F4F4F4 !important;
                  border-color: #3A3A3A !important;
                  caret-color: #FFFFFF !important;
                }
                html.feurtok-search-page input::placeholder {
                  color: #ABABAB !important;
                }
                html.feurtok-search-page [data-e2e="search-card-desc"],
                html.feurtok-search-page [data-e2e="search-common-link"],
                html.feurtok-search-page [class*="DivItemContainer"],
                html.feurtok-search-page [class*="DivUserCard"],
                html.feurtok-profile-page [data-e2e="user-post-item"],
                html.feurtok-profile-page [class*="DivItemContainerV2"] {
                  background-color: #1B1B1B !important;
                  border-color: #2A2A2A !important;
                  color: #F4F4F4 !important;
                  border-radius: 14px !important;
                }
                html.feurtok-search-page a,
                html.feurtok-search-page span,
                html.feurtok-search-page p,
                html.feurtok-search-page h1,
                html.feurtok-search-page h2,
                html.feurtok-search-page h3,
                html.feurtok-profile-page a,
                html.feurtok-profile-page span,
                html.feurtok-profile-page p,
                html.feurtok-profile-page h1,
                html.feurtok-profile-page h2,
                html.feurtok-profile-page h3,
                html.feurtok-profile-page strong {
                  color: #F4F4F4 !important;
                }
                html.feurtok-profile-page [data-e2e="user-subtitle"],
                html.feurtok-profile-page [data-e2e="user-bio"],
                html.feurtok-search-page [data-e2e="search-card-user-unique-id"],
                html.feurtok-search-page [data-e2e="video-views"] {
                  color: #ABABAB !important;
                }
                /* Strip TikTok pink/red buttons & badges into monochrome white/dark pills */
                html.feurtok-search-page button,
                html.feurtok-profile-page button,
                [data-e2e="follow-button"],
                [data-e2e="search-button"],
                [data-e2e="top-login-button"] {
                  background-color: #262626 !important;
                  color: #F4F4F4 !important;
                  border: 1px solid #3A3A3A !important;
                  border-radius: 999px !important;
                }
                [data-e2e="follow-button"],
                [data-e2e="top-login-button"] {
                  background-color: #FFFFFF !important;
                  color: #101010 !important;
                  border-color: #FFFFFF !important;
                }
                html.feurtok-search-page [data-e2e="follow-button"] *,
                html.feurtok-profile-page [data-e2e="follow-button"] *,
                [data-e2e="top-login-button"] * {
                  color: #101010 !important;
                }
                /* Clean monochrome styling for TikTok Login page */
                html.feurtok-login-page,
                html.feurtok-login-page body {
                  background-color: #0E0E0E !important;
                  color: #F4F4F4 !important;
                }
                html.feurtok-login-page input {
                  background-color: #1B1B1B !important;
                  color: #F4F4F4 !important;
                  border: 1px solid #3A3A3A !important;
                  caret-color: #FFFFFF !important;
                }
                html.feurtok-login-page input::placeholder {
                  color: #ABABAB !important;
                }
                html.feurtok-login-page form,
                html.feurtok-login-page [class*="DivLoginContainer"],
                html.feurtok-login-page [class*="LoginContainer"] {
                  max-width: 100% !important;
                  width: 100% !important;
                  box-sizing: border-box !important;
                }

                /* Keep SVG UI glyphs crisp monochrome without washing out video thumbnails */
                html.feurtok-search-page svg,
                html.feurtok-profile-page svg {
                  filter: grayscale(100%) !important;
                }
                html.feurtok-search-page [class*="BottomLine"],
                html.feurtok-profile-page [class*="BottomLine"] {
                  background-color: #FFFFFF !important;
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
              width: 100% !important;
              max-width: 100vw !important;
              z-index: 2147483000 !important;
              background: #0E0E0E !important;
              color: #F4F4F4 !important;
              overflow-x: hidden !important;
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
              flex-wrap: wrap;
              gap: 10px;
              margin-bottom: 12px;
            }
            .ft-header-actions {
              display: flex;
              align-items: center;
              gap: 6px;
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
              width: 100%;
            }
            .ft-grid-1col {
              grid-template-columns: minmax(0, 1fr) !important;
              max-width: 560px;
              margin: 0 auto;
            }
            @media (min-width: 760px) and (orientation: landscape) {
              .ft-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; }
            }
            @media (min-width: 1080px) and (orientation: landscape) {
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
              flex-wrap: wrap;
              gap: 8px;
              margin-top: 22px;
              padding: 10px 12px;
              background: #1B1B1B;
              border: 1px solid #3A3A3A;
              border-radius: 24px;
            }
            .ft-page-indicator {
              font-size: 12.5px;
              font-weight: 500;
              color: #ABABAB;
            }
            .ft-pill-btn {
              border: 1px solid #3A3A3A;
              background: #262626;
              color: #F4F4F4;
              border-radius: 999px;
              padding: 9px 13px;
              font-size: 12.5px;
              font-weight: 600;
              text-decoration: none;
              cursor: pointer;
              display: inline-flex;
              align-items: center;
              justify-content: center;
              max-width: 100%;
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
