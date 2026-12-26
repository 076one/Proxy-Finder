# Proxy Finder

<img src="res/drawable/ic.png" width="96">

An Android app that collects free public **HTTP, HTTPS, SOCKS4 and SOCKS5** proxies from 50+ public lists and APIs, tests them live from your own phone, and lets you save the working ones.

برنامه‌ی اندروید برای پیدا کردن و تست پروکسی‌های رایگان HTTP، HTTPS، SOCKS4 و SOCKS5 از بیش از ۵۰ منبع عمومی، با فیلتر ویژه‌ی ایران.

## Features
- Separate search per protocol (HTTP / HTTPS / SOCKS4 / SOCKS5) or all at once
- **Server in Iran** filter (source country tags + GeoIP via ip-api.com)
- **Works from my connection**: real live test through each proxy from the phone, with latency
- HTTPS proxies tested both as TLS-to-proxy and plain CONNECT
- Sorted by ping, colour-coded; **Green only** (< 1000 ms), **≤ 400 ms** and **≤ 200 ms** filters
- Copy all, Share, Save to Downloads (`ip:port` or `scheme://ip:port`)
- Sources kept in `assets/sources.json`; custom source URLs can be added in Settings

## Download
Get the APK from [Releases](../../releases). Android 5.0+.

## Build
No Gradle needed; see `build.sh`.

## Note
Public proxies are run by unknown third parties. Don't send passwords or sensitive data through them.


## 0.2.4
- Two steps: **1 · Download** the lists (VPN on), then **2 · Scan** them (VPN off, from the network you want to use).
- "Server in Iran" uses a bundled offline Iran IPv4 list (RIPE NCC), no online lookup needed.
- 103 sources (93 on by default).
- In-app update: the app checks this repo's latest Release once a day (and Settings → Check for updates), downloads the APK and opens the installer.

## 0.2.6
- ISP of each working proxy (from ip-api.com), shown under its row.
- **Sort by ISP** groups the list by provider; **Select ISP** shows only the providers you pick.
- Exports group by ISP with a `# ISP` header line (Share / Save).
- New signing key: uninstall the old version once before installing 0.2.6.
