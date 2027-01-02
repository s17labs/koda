# Changelog

## [Unreleased]

### Fixed
- Session and Open Last data now live as files in app storage, with a one-time migration from the old SharedPreferences blobs so existing tabs are kept.
- File open and save run off the main thread. Files over 1 MB ask for confirmation, and files over 8 MB are refused.
- Failed opens always show a localized error, including `file://` VIEW intents. Open Last re-reads the file URI and reuses an already-open tab.
- Saving checks for external changes before overwriting, and a missing persistable URI grant asks the user to reopen the file.
- Undo/redo keeps a bounded per-tab edit log, and status bar plus line-number updates are debounced.
- Auto Save’s description now matches pause-time saving, and the new-file counter increments only after a successful save.

## [0.2.1] - 2026-12-30

### Fixed
- Line numbers recompute after rotation or window resize

- Line numbers align with wrapped lines and scroll to the end of the file. Line Numbers and Status Bar are separate settings. Smaller dialog buttons. Recent Files is a tappable scrollable list with a Clear option.

## [0.2.0] - 2026-12-30

- Remake the website in `website/` with the app design system, real screenshots and English/Slovak toggle, deployed to GitHub Pages from that folder.

- Undo/redo toolbar buttons with grouped history, status bar with line/word/character counts, optional line numbers (Settings, hidden on the start screen), and a Recent Files menu (last 10 opened/saved).
- Find & Replace bar (menu): case-insensitive find next with wrap-around and match count, replace current match, replace all with count toast. Selected text prefills the find field.

- Restore unsaved tabs on a plain cold start after process death or force-stop, not only on activity recreation or when opening a file from another app. The session is now also persisted when the app pauses, so backgrounding then being killed no longer loses unsaved text.

- Preserve the full open-tab session across activity recreation and process death, consume handled `VIEW` intents so the original file is not reopened, and restore any previously unsaved session alongside a file opened from a fresh `VIEW` cold start instead of overwriting it. Exit without saving clears the persisted session so discarded edits are not restored later.
- Fix several ways unsaved text could be lost: opening a file no longer overwrites an unsaved untitled tab, closing a tab or exiting only proceeds after every save actually succeeds (cancelling a save keeps the tab and the app open), the back button asks before discarding unsaved changes, a restored last file keeps its modified state, an emptied file can be saved, and replacing a file writes in place instead of deleting the original first. Failed writes no longer report "File saved".
- Build and dependency cleanup: removed unused Material, ConstraintLayout, RecyclerView and core-ktx dependencies, enabled release minification and resource shrinking for a smaller APK, CI now also runs lint on pull requests and a release build on main, the manual debug workflow works again, placeholder tests are gone, and app data (including the last opened file) is no longer included in Android backups.

## [0.1.3] - 2026-10-28

- Improve dialog backgrounds, borders, margins, title spacing and button placement. Long button labels stack when needed, and two-button dialogs have one primary action.
- Polish settings with a larger back arrow, matching status-bar background, custom selection indicators and an updated About Koda dialog.
- Use descriptive font-size labels and improve Slovak (Slovenčina) translations and language naming.
- Fix editor scrolling vertically, horizontally and diagonally, including wrapping, resizing and caret visibility.
- Add continuous edge scrolling while selecting text with the keyboard open or closed, using standard teardrop handle shapes and frame-based drag updates.
- Preserve the viewport after selection and apply the final drag movement when releasing a long press.

Signed APKs are provided for arm64-v8a (most current devices) and armeabi-v7a (older 32-bit devices). Requires Android 8.0 or newer.
