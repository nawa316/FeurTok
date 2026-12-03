# FeurTok Privacy Notes

- **No credential collection**: Sign-in happens directly with TikTok and its supported OAuth providers inside Android WebView; FeurTok never reads, logs, proxies, or transmits your password or session cookies.
- **No third-party analytics**: FeurTok contains zero tracking SDKs, telemetry, or crash reporters.
- **On-device storage only**: All preferences, pagination settings, Permanent Lock state, and Unlock Timer allowance data live locally in `feurtok_prefs`.
- **Network requests**: Aside from `tiktok.com`, its media CDNs, and sign-in pages, the only optional outbound call is the GitHub Releases API check when **Automatic update check** is enabled.
