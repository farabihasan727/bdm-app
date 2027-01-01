# Appearance page and bottom-first browser: plan

**Goal:** Every user can change BDM's colours, text and shapes, and reach the browser with one thumb.

**Design:** approved in chat on 2027-01-01. The bottom bar, swipes and OLED look were asked for the same day.

**How:** A `Look` (data) is saved in `SettingsStore`. Pure functions turn it into a Material `ColorScheme`. `BullsTheme` applies it, so screens keep using names such as "primary". While a finger moves, the look is only tried out in memory; it is saved when the finger lifts.

## Rules

- No new libraries and no downloads. minSdk 26. Wallpaper colours only from Android 12 (API 31).
- The default look stays exactly the colours BDM has today.
- Incognito keeps its own dark blue colours. Text size, font and corners apply there too.
- Hard-to-read colours get a warning and a one-tap fix. They are never forbidden.
- No commits until the user asks.

## What could bite

- A damaged or older saved look: unknown parts are skipped, the rest is kept.
- Mid-grey background: neither black nor white text has much room. The fix must still work.
- White background, black cards and grey bars: no text colour fits all three. The fix lets the bars follow the background again.
- A grey, black or white "My colour": must give a grey theme, not a random hue.
- Dialogs and sheets are windows of their own: text size goes through the typography, not the screen density.

## Tasks

1. **Colours** (`data/Look.kt`, `ui/ColorMaker.kt`; tests `LookTest`, `ColorMakerTest`)
   - `Look(mode, seed: Int?, wallpaper, light, dark: Map<ColorRole, Int>, textPercent 80..140, font, cornerPercent 0..200)`
   - `ColorRole`: MAIN, BACKGROUND, CARDS, BARS, TEXT, LINES, ERRORS
   - `contrast(a, b)`, `toned(color, tone)`, `schemeFrom(seed, isDark)`
   - `ColorScheme.with(own: Map<ColorRole, Int>, isBlack)`, `ColorScheme.hardToRead()`, `readable(base, own, isBlack)`
2. **Save and apply** (`SettingsStore.kt`, `Theme.kt`, `BullsRoot.kt`): `settings.look`, `setLook`. The key "theme" stays, so nobody loses their mode.
3. **Page** (`ui/AppearanceScreen.kt`, `ui/ColorPicker.kt`, a row in `SettingsScreen.kt`): preview, mode, themes, wallpaper, own colour, each colour for light and dark, text size, font, corners, Undo, Reset.
4. **Follow the look:** buttons, search fields and the bottom bar's mark follow the corners; fixed text sizes follow the text size.
5. **Bottom-first:** address bar at the bottom by default, with a Top/Bottom choice. Swipe the bar sideways for the next or previous tab, swipe up for all tabs, swipe a tab card away to close it.

## Done (2027-01-01)

Tasks 1 to 5, 5b, 5c, 6 and 7. How it was decided:
- `data/Controls.kt`: place of the bar, its buttons (at most 5 beside the address; address and menu always stay), and what each gesture does. Edited in `ui/ControlsScreen.kt`, saved through `Graph.controlsEditor`.
- Gestures begin on the bar only: into the page = all tabs, to the edge = immersive mode, sideways = next tab, hold the tabs button = new tab. All but the sideways one can get another action, and every one can be turned off.
- Immersive mode ends with Back, its small button, another section, or when there is no page.
- `Motion.style`: Off, Calm, Playful. BDM's own animations take their times from `Motion`. Android's menus, sheets and the side drawer still move with Off; to do.
- Start colours need names in `colors.xml`. With a plain value Android shows a white start screen.
- Instead of a download that flies across the screen, the Downloads icon hops.

Also done: 8 to 17 below. How it was decided:
- `browser/SiteControls.kt`, sheet "This site": compatibility mode, ads, copy and paste, edit text. Reset puts a site back.
- Web apps open in their own window; another site inside one shows a strip with its name.
- User scripts: `extension/`. Two ready ones, own ones, and installing from an address. Store add-ons for Chrome and Firefox cannot run in Android's page engine.
- Data saver (Off, mobile data, Always) and light mode: one page, "Data and battery".
- Screenshots: `capture/`. This screen, whole page, PDF or print; then crop, draw, hide, save, share. Not in incognito.
- Developer options: console, network, source, inspecting from a computer, identity. Off until somebody turns them on.
- Undo: tabs, stacks, bookmarks, history, web apps, scripts, downloads taken off the list. Only incognito tabs ask before closing.
- The address takes the cursor only when touched (`ui/TouchFocus.kt`). Android gave it the cursor whenever a page left the screen.
- Words never break or get cut on narrow phones with large letters (`ui/FittingText.kt`, `util/Room.kt`).
- Every setting that is on or off uses the one `SwitchSetting`. Labels: capital letter only at the start.

Not tested: a real phone, colours from the wallpaper, the Bangla font.

## Asked for while this was being built (2027-01-01), in this order

5b. **Toolbar:** each user chooses the buttons, their order, and which are hidden. The address field and a way into the menu always stay.
5c. **Animations:** tabs, menus, windows, buttons, and a download that flies into the Downloads icon. A setting: Off, Calm, Playful. Short and light, and off when Android's own animations are off.
6. **Gestures:** swipe the address bar up for all tabs, more gestures that each user can choose or turn off. Clear of Android's own Back and Home swipes.
7. **Immersive mode:** a shortcut that hides all bars for reading and watching.
8. **Per-site controls near the address bar:** compatibility mode (no blocking on this site), allow copy and paste, edit the text of a page.
9. **Web apps:** "Add to Home screen". A site gets its own icon and opens in its own window without the browser's bars.
10. **Light on memory and battery:** measure first, then tune cache, memory and background work.
11. **User scripts:** small scripts for chosen sites. Real Chrome or Firefox extensions cannot run in Android's WebView; changing the engine is a decision for the user.
12. **Tab groups:** put tabs together, with a name and a colour.
13. **Undo everywhere:** closed tabs and sites, removed downloads, bookmarks and history entries.
14. **Retry within reach:** one clear button for pages and for failed downloads.
15. **Screenshot tools:** the visible part, the whole page, save or share.
16. **Developer options** on a page of their own.
17. **Order:** Settings in clear sections, only everyday actions in the main menu. Nothing new goes into one long list.
