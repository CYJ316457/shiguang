# Disable Immersive Mode Design

## Goal

Run the app in a standard Android window where the system status bar and system navigation bar remain visible on every screen.

## Scope

- Remove global edge-to-edge and status-bar hiding behavior from `MainActivity`.
- Retain system-bar color and icon appearance configuration in the Compose theme.
- Configure the navigation bar with the active theme background and matching light/dark icon appearance.
- Leave app routes, screen layouts, media behavior, and data storage unchanged.

## Architecture

`MainActivity` will rely on the Android window default, which constrains Compose content between the status and navigation bars. It will no longer call `enableEdgeToEdge()`, hide status bars, or hide them again after focus changes.

`ShiGuangTheme` remains the sole owner of visual system-bar styling. Its existing `SideEffect` will continue to set the status-bar color and icon appearance, and will additionally set the navigation-bar color and icon appearance according to the active color scheme.

## Behavior

- The system status bar remains visible whenever the app is open or returns to the foreground.
- The system navigation bar remains visible on every route.
- Light theme uses the app background for both system bars and dark icons.
- Dark theme uses the app background for both system bars and light icons.
- Compose screen content does not draw behind either system bar.

## Error Handling

No new runtime errors or recoverable operations are introduced. Existing activity intent handling remains unchanged.

## Verification

1. Build the debug APK.
2. Launch the app and inspect the home screen.
3. Navigate to settings and back.
4. Background and foreground the app.
5. Confirm both system bars remain visible and match the active theme on each screen.
