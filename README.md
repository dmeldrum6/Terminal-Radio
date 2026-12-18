# GRID.FM — Terminal Radio

A cyberpunk-styled internet radio player built as a single HTML file. No build step, no dependencies, no frameworks — just vanilla HTML, CSS, and JavaScript.

## Screenshot

<img width="1915" height="906" alt="image" src="https://github.com/user-attachments/assets/a03d221a-aced-4563-a61b-87f40dad0ddc" />

## Features

- **Browse & Search** — search by station name or tag, filter by country, codec, and bitrate
- **HLS Streams** — played natively where supported, otherwise via [hls.js](https://github.com/video-dev/hls.js) (loaded on demand, pinned with Subresource Integrity)
- **Browse Modes** — Top Stations, Most Voted, Recently Played, Recently Updated, Favorites
- **Favorites** — star any station; favorites are saved in `localStorage` and refreshed from the API when opened
- **Genre Tag Cloud** — one-click browsing across 29 popular genre tags
- **Audio Visualizer** — real-time frequency bar visualizer via the Web Audio API (streams whose servers don't allow CORS still play, without the visualizer)
- **Media Session** — lock-screen / notification controls and hardware media keys (play, pause, previous, next)
- **Now Playing Panel** — station art/favicon, rotating disc animation, play/stop/prev/next controls, volume slider with mute
- **Voting** — vote for stations directly from the UI; votes are persisted in `localStorage`
- **Copy Stream URL / Share Link** — copy the stream URL, or a link that opens the app on that station
- **Deep Links** — `#station=<uuid>` selects a station and `#tag=<tag>` opens a genre, e.g. `index.html#tag=jazz`
- **Remembers You** — volume, mute, browse mode and the last station are restored on your next visit
- **Keyboard Shortcuts** — Space play/stop, ←/→ previous/next, ↑/↓ volume, M mute, F favorite, / search, ? help
- **Accessible** — keyboard-operable controls, screen-reader labels and announcements, WCAG AA text contrast, and `prefers-reduced-motion` support
- **Automatic API Failover** — probes all Radio Browser API nodes in parallel at startup, uses the fastest, and falls back to the others on error or timeout
- **Stream Fallbacks** — tries each station's resolved and original URLs, upgrading `http://` streams to `https://` when the page is served over HTTPS
- **Responsive Layout** — three-column desktop view collapses to a compact player bar on tablets and a mobile layout with a bottom nav bar and floating mini-player (safe-area aware on notched phones)
- **Retro Aesthetics** — CRT scanlines, animated grid background, glitch effects, and neon glow — all pure CSS

## Android App

The [`android/`](android/) folder holds an Android app (phones and tablets) built around the same UI, with native audio: it keeps playing in the background, has notification and lock-screen controls, and reconnects when the phone switches between Wi-Fi and mobile data. See [android/README.md](android/README.md) to build and install it.

## Usage

Open `index.html` in any modern browser. No server required.

```
open index.html        # macOS
xdg-open index.html    # Linux
start index.html       # Windows
```

The app connects to the [Radio Browser API](https://www.radio-browser.info/) on load, discovers the fastest available node, and immediately shows the top 100 stations.

## Layout

| Area | Description |
|---|---|
| **Header** | Logo, API connection status, database station count, live clock |
| **Sidebar** | Search form, browse mode selector, genre tag cloud |
| **Station List** | Scrollable list of stations with codec, bitrate, country, and vote count |
| **Now Playing** | Visualizer, station art, playback controls, station metadata |
| **Footer** | Active API node, currently playing station, status messages, keyboard help (hidden on phones; the mini-player shows playback state) |

## Tech Stack

- **Vanilla JS** — no frameworks or bundlers
- **Web Audio API** — audio routing and frequency analysis for the visualizer
- **Radio Browser API** — open, community-maintained database of internet radio stations
- **Google Fonts** — Orbitron (display), Share Tech Mono (body)
- **hls.js** — optional, fetched from jsDelivr only when an HLS station needs it
- **CSS custom properties** — full theme defined via `--cyan`, `--green`, `--bg`, etc.

## Browser Support

Any modern browser that supports the Web Audio API (Chrome, Firefox, Edge, Safari 14+). CORS is handled by the Radio Browser API itself; no proxy needed.
