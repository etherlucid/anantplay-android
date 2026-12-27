# Changelog

Only the current version is kept here: each `vX.Y.Z` tag publishes the TV and Android APKs, and this section becomes the release notes.

## 2.38.0

### ✨ New
- **Profiles** ("Who's watching?"): each person has their own Continue watching, favorites, My list, sources and settings. The picker shows at start when there is more than one profile (it can be turned off); Settings has a Profile row.
- **Sync servers**: keep profiles on a Nextcloud or WebDAV server of your own, so they follow the person to every device. Any number of servers, and any number of profiles on each. Logins (Simkl, Trakt, subtitle keys) stay on the device unless a server is set to include them.
- **Nextcloud sign-in**: type the server's address, scan the code on the TV and approve in Nextcloud. The app gets an app password, never your own.

### 🔧 Changed
- This fork updates itself from its own releases.

## 2.37.0

### ✨ New
- **Works on older TVs**: Android 5.1 and Fire OS 5 can now install AnantPlay, with the same two APKs (#57).
- **Next site by itself**: when a site has no stream, only a preview, or a video that never starts, the next one is tried. A button in the player does it too (#61).
- **MUBI** among the platforms on Movies (#62).
- **The player shows more**: when the film ends, in 12-hour time, and which site and server it plays from.

### 🔧 Changed
- **Films start sooner**: the site loads while you read the title page, and the start of the film is fetched ahead.
- **Subtitles stay on in a series**: the track you pick, or Off, is kept for the next episodes.
- **Subtitle sync is steadier**: it moves the lines only when a new place clearly fits the last minutes better.

### 🐛 Fixed
- **An advert no longer takes the film's place**: on some sites the player got the advert, failed and closed.
- **18+ stays in its tab**: what you play from there no longer shows in Continue watching on Home, and the tab appears at once when you turn it on.
- **Anime with one long run** opens on its episode page again instead of the site's search.
