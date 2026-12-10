# Design, motion and localization

Brand: 听见 / Castflow. Approved icon is the red glass podcast broadcaster, diagonal lower-right to upper-left, elevated 3D viewpoint. Source/export images and design notes are in design/icon-concepts; the bundled full-bleed image is used by the adaptive launcher icon. Generated with an image tool, then integrated as Android resources; no third-party app icon files were copied.

Content is readable and spacious; navigation/control layers use Haze backdrop blur, translucent tint, rounded surfaces and restrained shadows. Share button feedback rather than introducing stock rectangular ripple artifacts. Full-player transitions use measured mini/full cover geometry and one interruptible spring-driven progress value; drag release inherits gesture velocity, while the page underneath recedes and dims without bounce. Mini text leaves before the container grows, and full-player controls appear only after the main shape is established. MotionTokens contains project-tuned parameters, not official vendor specifications.

Glass color, blur, overlay, scrim, shadow, interaction glow and 0.5–1dp edge-light parameters live in Materials.kt. API 29–30 use a multi-stop scrim without live blur; API 31–32 use RenderEffect-backed Haze blur; API 33+ add progressive blur and an AGSL Fresnel highlight. The three fixed appearances use separate token values, while page layouts and navigation geometry remain unchanged. The top scroll-edge effect fades in from the actual lazy-list offset and never treats project timings as vendor constants.

Appearance follows the system by default. Settings also allows a manual light, dark-gray, or OLED-black choice. Light keeps the existing Castflow palette; both dark variants use fixed project colors rather than Material You dynamic color. Manual changes use a restrained 520 ms diagonal color sweep from the upper-left, swap the composed page underneath the fully covered surface, then fade an accent-tinted incoming-color veil over 480 ms. Persisted UI state keys remain stable and theme preferences stay local to the installed app.

Tabs own separate lazy-list state, and page content is gated by its navigation key so a new tab cannot inherit the previous tab's rows or scroll offset. Tab changes avoid vertical translation; deeper show/category layers retain a short settle.

Home and Discover shelves size cards relative to the available content width. Common phone widths reveal the first portion of a third card without cutting either of the first two; the card width remains bounded so long localized titles still fit. Search shows and episodes use a BottomDock-matched standard glass capsule (`32.dp` corner radius) with a sliding selection pill and accent text, placed tightly below the search field in the fixed top layer. A category change starts a fresh page motion and scroll position.

Search text is local input until the keyboard Search/Enter action or an explicit submit. Typing does not issue a request or replace the currently submitted result.

The search field stays in the fixed top layer using the same standard glass capsule (`32.dp` corner radius) as the bottom dock. Its vertical travel and compacting track list scroll 1:1 with the Search page title while clearing the top-right menu horizontally first, and return smoothly to full size when scrolled back to the top.

Page-depth changes use a restrained fade and vertical settle, including search categories, show details, Home and Discovery. Main scrolling surfaces draw edge to edge behind the transparent status bar; keep the initial safe top as scrolling content padding instead of a fixed white inset.

Update settings use the same muted grouped cards and compact switches as the rest of Settings. Update checks, release notes and failures use SoftSheet glass surfaces, project accent progress styling and full-width soft actions rather than stock Material dialogs. Release-note text remains publisher-provided and scrolls independently when long.

Long full-player titles stay at two lines when they fit. Overflow titles use a one-line slow marquee instead of permanently hiding the remainder. Artwork responds to playback state with a restrained center-anchored scale, and the title/action row uses optical rather than equal-gap centering.

The full-player subtitle mode keeps publisher text in its original language. It is the same player surface, not an overlay: artwork scales and moves from the centered hero position into a compact upper-left identity row while the title, actions, reading surface and controls settle into subtitle geometry. The leftmost footer subtitle button toggles both directions. The reading surface uses a compact serif hierarchy with stable row heights, animates emphasis between cues, keeps the active line near an upper-middle reading anchor, and follows playback with a short distance-aware scroll unless the user is dragging. It treats tapping a cue as an explicit seek. Native RSS transcripts are the default source; on-device recognition is a separate opt-in model and never starts without user enablement or a manual action.

Read RoundedCorner radii and navigation/safe-drawing insets; keep bottom controls away from large physical corners even with a hidden gesture indicator. Status-bar appearance must observe actual layer coverage, with Compose state read during composition or snapshotFlow. Do not read animation state only inside SideEffect and assume it triggers recomposition.

English defaults: values/strings.xml. Chinese: values-zh and values-b+zh+Hant. Traditional locale resources currently contain the same Chinese wording as the simplified set. Keep all keys synchronized. LocalizedComponents/UiStrings preserve persisted navigation IDs. Do not translate publisher names or episode titles. Test long English labels and accessibility descriptions. Language-scoped cache prevents stale Chinese headings after switching to English.

Research references (study only):
- https://github.com/Zennmn/AM-plus-plus
- https://github.com/NEORUAA/MeiloX
- https://github.com/NEORUAA/Glasmio
- https://github.com/youshen2/MeloX
- https://developer.android.com/develop/ui/views/layout/insets/rounded-corners
- https://developer.android.com/design/ui/mobile/guides/patterns/predictive-back

Vendor demonstrations are not a published set of reusable timing constants. Compatibility with every navigation mode, font scale and device remains a test obligation.
