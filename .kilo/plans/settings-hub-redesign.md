# Plan: Redesign Settings tab as a hub with pages (Mini)

## Goal
Make the Panelglass Mini settings tab look professional and easy to use by replacing the current flat Card column with a hub-with-pages structure, reusing existing `SettingsKit` components.

## Decisions (resolved)
1. **Structure**: Hub with multiple pages (user selected).
2. **Pages (3 minimum)**: Languages, Models & downloads, Reader.
   - Excluded: Studio (module deleted), Engine (ML Kit only in Mini), Storage/Backup (not tracked in Mini), Appearance (deferred).
3. **Entry point**: `SettingsScreen` route in `MainActivity.kt` now opens the hub; pages are navigated within the hub.

## Affected files
| File | Change |
|---|---|
| `feature/settings/.../SettingsScreen.kt` | Becomes the hub shell: search bar at top + grouped page list using `HubRow` + `SettingsPageFrame` per page. |
| `feature/settings/.../SettingsKit.kt` | No change — already has `SettingsPageFrame`, `HubRow`, `SegmentedChoice`, `ToggleCardRow`, `ValueRow`, `ActionRow`, `ChoiceSheet`, `SearchField`, `TokenCard`, `SectionLabel`. |
| `feature/settings/.../SettingsSearch.kt` | No change — `SettingsPage` enum + `searchSettings` already exist. May need `HUB` as the start page. |
| `feature/settings/.../SettingsViewModel.kt` | Add expose for page target / recent pairs if Languages page needs them; keep existing functions. |
| `app/.../MainActivity.kt` | Route `Routes.SETTINGS` now hosts `SettingsHub()` instead of `SettingsScreen()`. |
| `core/ui/.../strings.xml` | Add any missing hub/page labels for the 3 pages (VI translations already exist in values-vi). |

## Page contents

### Hub (landing)
- Search bar (`SearchField`) — placeholder `set_search_hint`, empty state `set_search_none`
- Group `set_group_reading` ("Reading & Studio"): Reader, Languages
- Group `set_group_app` ("App"): Models & downloads
- Each row = `HubRow` with icon tile, title, subtitle, optional badge (e.g. "Downloading"), chevron

### Languages page
- `SettingsPageFrame(title = "Ngôn ngữ", onBack = back to hub)`
- Source language row: `ValueRow(label, value, onClick)` → opens `ChoiceSheet` of `Lang.entries` (excl. EN)
- Target language row: same
- `SegmentedChoice` not used here (languages use `ChoiceSheet` since list is long)
- Swap button (`PrimaryPill` or `TextButton`)
- Translation notes row: `ValueRow` → text input (or keep as row opening a dialog)
- Sound effects row: `ToggleCardRow`

### Models & downloads page
- `SettingsPageFrame(title = "Mô hình & tải về", onBack = back to hub)`
- ML Kit language pack list: each row = `ActionRow(title = lang name, subtitle = status, action = "Tải về"/"Xóa")`
- Status badge: "Đang tải…", "Có sẵn", "Chưa tải"
- `packState.downloaded` / `packState.pending` / `packState.current` from ViewModel
- Note: English built in, Vietnamese auto-downloads (~30 MB)

### Reader page
- `SettingsPageFrame(title = "Trình đọc", onBack = back to hub)`
- Scroll mode: `SegmentedChoice` (Vertical continuous, Horizontal LTR, Horizontal RTL)
- Erase mode: `SegmentedChoice` (Erase, Blur)
- Ad block: `ToggleCardRow`
- Clear translation cache: `ActionRow(action = "Xóa")` → confirms then calls `clearPageCache()`

## Design tokens (already available)
- `Tokens.Ink`, `Tokens.InkSoft`, `Tokens.InkFaint`, `Tokens.Card`, `Tokens.Border`, `Tokens.Yellow`, `Tokens.YellowTint`, `Tokens.Error`
- `Radii.card`, `Radii.row`, `Radii.pill`
- `Theme.background(theme)` for screen background
- 4 themes: DEFAULT, PANEL_POP, SOFT_BLOOM, PAPER_INK — all handled by existing components

## Data flow
- Hub → page: `SettingsPageFrame` provides back arrow; page calls ViewModel functions directly
- Page → hub: back arrow pops the page (single `Column` with `AnimatedContent` or simple `visible` state)
- Search: `searchSettings(query, index)` filters `SearchHit` list; index built from page labels + row labels

## Failure modes
- Language pack download fails: `pack_failed` string shown; row action reverts to "Tải về"
- Cache clear fails: no error handling needed (fire-and-forget via `patchCache.clear()`)
- Search with no results: show `set_search_none` empty state

## Rollout / migration
- No data migration (settings stored in DataStore via `SettingsRepository`)
- Back navigation: page back arrow → hub; hub back → read tab (system back)
- No breaking changes to public API (ViewModel functions unchanged)

## Validation plan
1. `assembleDebug` builds successfully
2. Hub opens from Settings tab; all 3 pages open via `HubRow` taps
3. Back arrow returns to hub; back from hub returns to Read tab
4. Language picker `ChoiceSheet` opens and selecting a language persists
5. Scroll/erase `SegmentedChoice` toggles persist
6. Language pack download/delete updates status badge
7. All 4 themes render without overlap/overflow
8. TalkBack: `HubRow`, `SegmentedChoice`, `ToggleCardRow`, `ChoiceSheet` all have proper roles/labels

## Open questions (deferred, out of scope for this plan)
- Appearance & language page (theme, app language, fonts) — can be added later as a 4th page
- About & updates page (version, check for updates, licenses, privacy) — can be added later
- Backup & restore — not tracked in Mini scope
