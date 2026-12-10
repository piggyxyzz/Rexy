# Rexy project guidance

## Shared UI rules

- Inspect existing shared components and nearby screens before implementing new UI. Reuse canonical menus, sheets, dialogs, buttons, switches, headers, rows, and interaction patterns wherever applicable. Use stock Material components where Rexy has no suitable shared equivalent.
- Use Rexy’s semantic theme colors, typography, spacing, shapes, motion, press feedback, and accessibility conventions.
- Improve shared interactions in the canonical component. Document new reusable components with their location and intended usage.
- Verify new UI against comparable Rexy screens in both Light and Dark appearances.

## Settings UI

The shared components live in `app/src/main/java/com/rex/rexy/feature/settings/`.

| Component | File | Intended usage |
| --- | --- | --- |
| `SettingsSection` | `SettingsComponents.kt` | Group related settings under a heading above a rounded panel. |
| `SettingsPanel` | `SettingsComponents.kt` | Use the shared panel surface for content that already has a heading or needs none. |
| `SettingsNavigationRow` | `SettingsComponents.kt` | Use for a labeled action or subpage link with a leading icon and trailing chevron. |
| `SettingsToggleRow` | `SettingsComponents.kt` | Use for a boolean preference. Pass the current checked value and update the preference in the callback. The row supplies the touch target, interaction source, and switch accessibility semantics. |
| `SettingsDivider` | `SettingsComponents.kt` | Separate related rows within a panel. The default inset aligns with row text after the leading icon. Use `afterIcon = false` for content without a leading icon. |
| `SettingsBackButton` | `SettingsComponents.kt` | Use for Settings back navigation. Pass the destination's existing back action and enabled state. |
| `RexySwitch` | `RexySwitch.kt` | Canonical switch rendering and animation. Prefer `SettingsToggleRow` for settings. A custom host that uses the switch directly must supply the interaction source, touch target, and accessibility semantics. |
| `AppearanceOptions` | `AppearanceOptions.kt` | Use for the System, Light, and Dark appearance selector. Pass the selected preference and change callback from the existing appearance flow. |

## Detail navigation and search

- Use `RexyCollapsingPage` in `app/src/main/java/com/rex/rexy/ui/navigation/RexyCollapsingPage.kt` for scrollable detail pages that need a large title and pinned back control. Supply the navigation icon, use the provided content padding for the scrolling body, and let the scaffold own the system bar insets and collapse behavior. Settings pages should supply `SettingsBackButton`.
- Use `RexySearchField` in `app/src/main/java/com/rex/rexy/ui/components/RexySearchField.kt` for the search field shared by Search and Downloaded Lyrics. The caller owns the query, matching and IME action.

## Atmospheric Home cards

- Use `AtmosphericCard` and `AtmosphericPalette` in `app/src/main/java/com/rex/rexy/ui/components/AtmosphericCard.kt` for full-card atmospheric artwork. Supply a contrast-checked foreground and palette, plus a draw-time page offset when hosted in a pager. Keep playback, text, and page state in the caller.
- Home mix palettes and pager content live in `app/src/main/java/com/rex/rexy/feature/home/HomeMixCarousel.kt`. Playlist preparation lives beside it in `HomeMixRanking.kt`. Keep each mix daily and time-slot seeded, and use the existing collection playback callback.

## Player menus and sheets

- Use `RexyOverflowMenu` in `app/src/main/java/com/rex/rexy/ui/player/RexyAnimatedPopup.kt` for the circular player overflow, and `RexyAnimatedPopup` with `rememberRexyPopupState` for contextual anchors. Compose actions with `RexyPopupItem` to reuse spacing, separators, typography, and dismissal behavior. Supply the player’s `panelTint`.
- Use `RexyPlayerSheet` in `app/src/main/java/com/rex/rexy/ui/player/RexyPlayerSheet.kt` for bottom-aligned player forms and lists. Supply the player’s `panelTint`, keep scrollable content in the body slot, and put primary actions in the footer. Use its close callback to preserve the dismissal animation. The sheet handles system bars, keyboard insets, scrim, and motion.

### Comment conventions
- Prefer self-explanatory code over comments.
- Explain why, not what.
- Only add comments when they provide meaningful context that the code itself cannot communicate.
- Preserve critical technical explanations and intentional documentation.
- Avoid narrating obvious operations.

## Library detail pages

- Use `LibraryDetailList` in `app/src/main/java/com/rex/rexy/feature/library/LibraryDetailList.kt` for Library subpages with a pinned circular back button and scrolling headers. Put titles and playback actions in the lazy content with `LibraryPageTitle` and `LibraryPlaybackControls` so they scroll with the list. The host supplies floating chrome clearance.

- Use `RexyFloatingButton` in `app/src/main/java/com/rex/rexy/ui/components/RexyFloatingButton.kt` for standalone circular controls over scrolling content and headers.
- Use `LibrarySortMenu` and `rememberLibrarySort` in `app/src/main/java/com/rex/rexy/feature/library/LibrarySortMenu.kt` for animated Library sorting. Supply the options supported by the collection and a stable screen key.
- Use the name, confirmation, and song picker sheets in `app/src/main/java/com/rex/rexy/feature/library/PlaylistSheets.kt` for playlist management. Close the sheet after a successful save so it can animate out.
