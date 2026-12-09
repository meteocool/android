# Proposal: bottom navigation and a collapsible forecast sheet

Status: proposal, not implemented. Mockup: [`bottom-nav-mockup.html`](bottom-nav-mockup.html)
(open it in a browser; the first phone is interactive).

## Why

The map screen today stacks two control cards (logo, settings, mute / layers, locate, share)
and a "Data Licenses" link over the map, and the forecast UI can't be put away. Past Alerts
was just removed from settings, so it no longer has a home.

## What changes

1. **Bottom navigation with three tabs:** Map, Alerts, Settings. Material 3 recommends
   3–5 destinations; with only Map and Alerts it reads like a tab switcher, and Settings
   is the natural third. The Alerts tab shows a count badge for alerts not yet seen.
2. **Forecast as a standard bottom sheet.** Expanded: headline answer ("Light rain in
   25 min"), place, duration and peak; an intensity-coloured chart with a "now" marker
   and a legend; play/scrub; Share and "Alert me here". Collapsed: a peek with the
   headline and the play button (`BottomSheetBehavior` peek height, not hidden).
   Predictive back collapses it.
3. **Logo removed.** It held the most-seen corner for branding. Its tap action
   (`showRadarMap()` and the confetti easter egg, `WebFragment.kt`) moves to re-selecting
   the Map tab, the standard "reset" in a nav bar. The corner gets a chip showing the age
   of the radar frame ("Radar 14:05 · 2 min ago").
4. **Fewer floating controls.** One toolbar with Layers and a Mute toggle (filled tonal
   state while muted). Settings moves to the nav, Share into the sheet.
5. **Locate-me as a 48dp FAB at the bottom right**, riding on top of the sheet, within
   thumb reach.
6. **Data licenses as a small ⓘ button** on the map, also listed in Settings.
7. **Edge-to-edge:** the map draws behind a transparent status bar with a light scrim;
   controls follow system insets (enforced for apps targeting SDK 35).
8. **Alerts screen:** grouped by day, leading icon per intensity, unseen dot, filter chips
   (14 days / heavy only), and a row for alerts held back while muted. Tapping an alert
   opens the Map at that moment.

Also: Material Symbols instead of emoji, all touch targets ≥ 48dp, colour never the only
signal (headline text and legend carry the meaning).

## Open questions

- Should a collapsed sheet stay collapsed across app starts?
- Is bringing Past Alerts back as a top-level tab the intended direction, given it was
  just removed from settings?
- Dark theme and large screens (navigation rail instead of a bottom bar) are not mocked yet.

## Implementation sketch

`BottomNavigationView` (or `NavigationBarView`) in `activity_meteocool.xml` hosting the map,
alerts and settings fragments; `BottomSheetBehavior` with `peekHeight` for the forecast in
`fragment_map.xml`; the FAB and ⓘ anchored to the sheet.
