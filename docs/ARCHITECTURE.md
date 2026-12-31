# FeurTok Technical Architecture & ADRs (Legacy v1 Pointer)

> **Superseded by [ARCHITECTURE.md](../ARCHITECTURE.md) (v3.0 — `proj-f1d27a24`).**
>
> Dokumen arsitektur otoritatif untuk FeurTok saat ini berada di [ARCHITECTURE.md](../ARCHITECTURE.md), yang mencakup:
> 1. **Revert Apple Liquid Glass -> Pure Monochrome Dark Ringan** (Android Native UI & WebView Injected UI, zero `backdrop-filter`, zero `LayerDrawable`/`FLAG_BLUR_BEHIND`, WCAG AA/AAA solid tokens).
> 2. **WebView Browser Hygiene & Verification Modal Protection** (host-only allowlist `mssdk*`/`verify*`/`*.ttwstatic.com` di `RequestFilter.kt`, `CookieManager.flush()` & sanitized native Chrome User-Agent di `MainActivity.kt`, serta `isAuthOrVerifyPresent()` early-return & CSS protection di `TikTokScriptBuilder.kt`).
> 3. **Pelestarian Perbaikan Fungsional Sebelumnya** (Two-Layer Profile Left Sidebar Removal & FYP Scroll-Lock Elimination — `ADR-001` & `ADR-002` v1 tetap berlaku 100%).
> 4. **CI/CD 2-Job Release Pipeline & Parallel File Ownership Matrix** antara `mobile`, `frontend`, `qa-tester`, dan `devops`.
>
> Jangan menggunakan spesifikasi Apple Liquid Glass lama (`#080A0F`, `backdrop-filter`, `ZeroPaddingLayerDrawable`, `FLAG_BLUR_BEHIND`). Seluruh implementasi wajib mengacu ke [ARCHITECTURE.md](../ARCHITECTURE.md) v3.0.
