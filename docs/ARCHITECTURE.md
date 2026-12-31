# FeurTok Technical Architecture & ADRs (Legacy v1 Pointer)

> **Superseded by [ARCHITECTURE.md](../ARCHITECTURE.md) (v4.0 — `proj-9781b37d`).**
>
> Dokumen arsitektur otoritatif untuk FeurTok saat ini berada di [ARCHITECTURE.md](../ARCHITECTURE.md), yang mencakup:
> 1. **Strategi Clean Desktop Chrome User-Agent (ADR-001 v4.0):** `RequestFilter.buildDesktopUserAgent(rawUa)` & `FALLBACK_DESKTOP_USER_AGENT` yang menyinkronkan versi `Chrome/X.Y.Z.W` dari Chromium WebView perangkat (bebas `"; wv"`, `"Version/X.Y"`, `"Android"`, `"Mobile"`) agar `www.tiktok.com` menyajikan Desktop Web penuh (FYP/Following JSON feed, Search interaktif, grid video Profile 3 kolom lengkap, tanpa mobile bottom navbar).
> 2. **Defense-in-Depth Anti-Double-Navbar (ADR-002 v4.0):** Lapisan CSS (`[data-e2e="bottom-nav"]`, `[class*="BottomNav"]`, `[class*="TabBar"]`, `[class*="FooterNav"]`, `footer`) + fungsi JS `hideTikTokBottomNav()` berbasis deteksi geometris dengan guard eksklusi ketat (`#feurtok-yt-shell`, `#feurtok-watch-shell`, `VERIFY_MODAL_SELECTOR`, `containsProfileContent`, `containsSearchContent`).
> 3. **Proteksi Konten Profile & Search serta Pembersihan Sidebar Search (ADR-003 v4.0):** Penguatan `containsProfileContent(el)`, penambahan `containsSearchContent(el)`, serta pembersihan left sidebar desktop di `html.feurtok-search-page` + `enforceSearchMobileWidth()`.
> 4. **Pelestarian 100% Peningkatan v0.1.6 (ADR-004 & ADR-005 v4.0):** Pure Monochrome Dark 60fps (zero `backdrop-filter`, zero `FLAG_BLUR_BEHIND`, WCAG AA >= 4.5:1), host-only allowlist `isSecurityOrVerificationHost` (`mssdk*`, `verify*`, `*.ttwstatic.com`), `CookieManager.flush()`, proteksi modal verifikasi puzzle, FYP scroll-lock fix, CI/CD 2-job workflow, dan *Parallel File Ownership Matrix*.
>
> Jangan menggunakan spesifikasi Apple Liquid Glass lama (`#080A0F`, `backdrop-filter`, `ZeroPaddingLayerDrawable`, `FLAG_BLUR_BEHIND`) maupun Mobile UA v0.1.6 untuk WebView utama. Seluruh implementasi wajib mengacu ke [ARCHITECTURE.md](../ARCHITECTURE.md) v4.0.
