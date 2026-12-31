# Rexy project guidance

## Preserving the Rexy Experience

- Treat smoothness, responsiveness, animation quality, and visual consistency as core product requirements.
- Preserve the approved `baseline-1.0-audited` tag. Never move, replace, or delete it.
- Make production changes on separate branches.
- Keep each change small, focused, and independently reviewable.
- Do not introduce unsolicited redesigns, refactors, or optimizations.
- Preserve existing animation timings, gestures, transitions, and playback behavior unless the developer explicitly authorizes a change.
- Verify performance-sensitive changes against the approved baseline tagged `baseline-1.0-audited`.
- Passing automated tests alone does not establish UX approval.
- Obtain the developer’s manual approval before merging into `main`.
- Reject regressions regardless of the effort spent on implementation.
- Protect personal installations and user data. Never expose or commit signing credentials.

## Shared UI rules

- Inspect existing shared components and nearby screens before implementing new UI. Reuse canonical menus, sheets, dialogs, buttons, switches, headers, rows, and interaction patterns wherever applicable. Use stock Material components where Rexy has no suitable shared equivalent.
- Use Rexy’s semantic theme colors, typography, spacing, shapes, motion, press feedback, and accessibility conventions.
- Improve shared interactions in the canonical component. Document new reusable components with their location and intended usage.
- Verify new UI against comparable Rexy screens in both Light and Dark appearances.

## Interaction Design Standards

- Start with the canonical Rexy component or a native Compose control. Preserve click and selection semantics, keyboard and accessibility actions, enabled states, and touch targets. Keep press feedback on the same interaction source as the action.
- Give press feedback promptly and let it cancel when scrolling wins. Use compression on bounded controls where the shape benefits from it. Use a subtle tonal response where compression would disturb dense content.
- During direct manipulation, draw from the current gesture position. Claim the intended axis after slop where gestures compete. On release, settle from the rendered position with recent velocity when momentum informs the result. Allow a new gesture to interrupt the settle. Resolve cancellation without committing and provide an accessible equivalent for gesture-only actions.
- Use springs for interruptible physical movement and timed curves for fades, color changes, and content transitions where timing aids clarity. Respect the system animation scale and keep actions usable with animations disabled.
- Keep haptics sparse and tied to meaningful events. Use the platform feedback appropriate to the event, emit once per event, and respect system settings. Keep visual and semantic feedback available on devices with limited haptics.
- Preserve scroll and focus by stable destination and item identity where users expect to return. Keep optimistic changes visible until the authoritative result or a handled failure. Preserve valid artwork during same-item refreshes when cache and privacy rules permit.
- Keep hot state reads close to their consumers and defer visual updates to layout or drawing where practical. Move expensive data work off the UI thread. Verify rapid input, cancellation, Back, and restoration in Light and Dark, with accessibility enabled and on a lower-end device.
- Use `DragVelocityTracker` in `app/src/main/java/com/rex/rexy/ui/DragVelocityTracker.kt` when sampling one axis of a drag on a moving surface. Feed it pointer deltas and keep destination decisions in the gesture owner.

## Android verification and personal data

- Keep personal debug and release builds on `com.rex.rexy`. Preserve the signing identity and use in-place updates. If an update requires an uninstall or data clear, stop and obtain explicit user permission for that action.
- Run connected instrumentation only through `:app:connectedInstrumentedAndroidTest` or an equivalent invocation that targets `com.rex.rexy.instrumented` with runner package `com.rex.rexy.instrumented.test`. Before running, verify both APK IDs and the merged instrumentation target. Keep backup disabled in the instrumentation build.
- Restrict automated test installation, cleanup, and data resets to the two exact instrumentation IDs. Never use prefix matches or run tests against the personal package. A connected test run can uninstall its target app during cleanup.
- Never uninstall `com.rex.rexy`, clear its data, or remove its databases, preferences, or backup exports without explicit user permission. Treat a physical device as containing personal Rexy data.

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
| `SettingsPreviewOptions` | `AppearanceOptions.kt` | Use for mutually exclusive Settings options with previews. It provides the selectable cards, selection animation, and radio semantics. |

- Use `SettingsInfoScreen` in `app/src/main/java/com/rex/rexy/feature/settings/SettingsInfoScreen.kt` for Support and About detail pages and keep release notes in sync with the build. Configure `rexySupportUrl` with the project’s real HTTPS support destination to show the Support Rexy row.

## Detail navigation and search

- Use `RexyCollapsingPage` in `app/src/main/java/com/rex/rexy/ui/navigation/RexyCollapsingPage.kt` for scrollable detail pages that need a large title and pinned back control. Supply the navigation icon, use the provided content padding for the scrolling body, and let the scaffold own the system bar insets and collapse behavior. Settings pages should supply `SettingsBackButton`. Pass the body scroll offset so the shared top protection can follow the scrolling content.
- Use `RexyFloatingPage` in `app/src/main/java/com/rex/rexy/ui/navigation/RexyTopProtection.kt` for stationary controls over an edge-to-edge scrolling page. Supply header controls and a scroll offset provider, and give the content initial clearance for the header.
- Use `RexySearchField` in `app/src/main/java/com/rex/rexy/ui/components/RexySearchField.kt` for search fields. The caller owns the query and matching. The default IME action dismisses focus and preserves the query. For full-page search, pass `rememberRexySearchInteractions` to the field, apply its `pageModifier` to the page, and enable `showCancel` to match Search.
- `RexySearchFocusHost` in the same file handles outside taps for an entire Compose window. Rexy's main window and `RexyPlayerSheet` already provide it. Use it at the root of any separate window containing search so surrounding controls share the same dismissal behavior.

## Confirmation dialogs

- Use `RexyConfirmationDialog` in `app/src/main/java/com/rex/rexy/ui/components/RexyDialog.kt` for centered confirmations. Specify whether the action is destructive and perform it only in `onConfirm`. Pass the player’s panel tint when available.
- Use `RexyDialog` and `RexyDialogAction` in the same file for centered dialogs with custom controls such as lyrics timing. Keep menus, pickers and bottom sheets in their existing roles.

## Atmospheric Home cards

- Use `AtmosphericCard` and `AtmosphericPalette` in `app/src/main/java/com/rex/rexy/ui/components/AtmosphericCard.kt` for full-card atmospheric artwork. Supply a contrast-checked foreground and palette, plus a draw-time page offset when hosted in a pager. Keep playback, text, and page state in the caller.
- Home mix palettes and pager content live in `app/src/main/java/com/rex/rexy/feature/home/HomeMixCarousel.kt`. Playlist preparation lives beside it in `HomeMixRanking.kt`. Keep each mix daily and time-slot seeded, and use the existing collection playback callback.

## Player menus and sheets

- Use `RexyCircularPlayerButton` in `app/src/main/java/com/rex/rexy/ui/player/RexyAnimatedPopup.kt` for compact player header actions that match the overflow button's size and press feedback.

- Use `RexyOverflowMenu` in `app/src/main/java/com/rex/rexy/ui/player/RexyAnimatedPopup.kt` for the circular player overflow, and `RexyAnimatedPopup` with `rememberRexyPopupState` for contextual anchors. Compose actions with `RexyPopupItem` to reuse spacing, separators, typography, and dismissal behavior. Supply the player’s `panelTint`.
- Use `RexyPlayerSheet` in `app/src/main/java/com/rex/rexy/ui/player/RexyPlayerSheet.kt` for bottom-aligned player forms and lists. Supply the player’s `panelTint`, keep scrollable content in the body slot, and put primary actions in the footer. Use its close callback to preserve the dismissal animation. The sheet handles system bars, keyboard insets, scrim, and motion.
- Use `RexySheetContent` in the same file for transitions between body or footer states inside one sheet. The shared sheet provides a centered grabber with a dismiss action, scroll-aware drag, Back, and outside-tap dismissal. Route dismissal through `onRequestDismiss` when it should navigate within the sheet or confirm unsaved changes. Use `onBackRequest` when system Back has different behavior.
- Use `RexySheetGrabber` and the sheet motion and spacing constants in the same file for custom sheet transitions such as Queue and Sleep timer. Keep explicit confirmation and cancel actions on sensitive sheets.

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
- Use `PlaylistDestinationRow` in `app/src/main/java/com/rex/rexy/feature/library/PlaylistsPage.kt` for playlist navigation and destination selection, with the playlist cover and optional membership status.

## Rexy reactions

- Use `RexyReaction` in `app/src/main/java/com/rex/rexy/ui/components/RexyReaction.kt` for decorative character reactions beside screen copy. Extend `RexyExpression` to reuse the illustration and blink animation with a different expression.

## Artist portraits

- Use `ArtistPortrait` in `app/src/main/java/com/rex/rexy/ui/components/ArtistPortrait.kt` for artist-only images. Pass the artist's local songs for album matching and fallback art, and preserve the host's size and shape. The component handles cached portraits and photo credits.

## Music metadata

- Keep original MediaStore tags on `LocalSong` for identity and persistence. Use its display fields for enriched Library metadata. Enrichment lives under `app/src/main/java/com/rex/rexy/data/metadata/` and uses a separate Room table.
- Configure the MusicBrainz API User-Agent with the Gradle property `rexyMusicBrainzContact` using a public HTTPS contact page or email address. Leave it unset to keep live MusicBrainz lookup paused. Use mocked responses for testing without a configured project contact.
