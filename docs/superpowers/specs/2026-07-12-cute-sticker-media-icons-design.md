# Cute Sticker Media Icons Design

## Scope

Refresh the four existing in-app media icons with a cuter sticker-hand-drawn visual style while keeping the current resource names, Compose mapping, screen integrations, and top-bar Material icons unchanged.

Affected media resources:

- Photo: `ic_media_photo.png`
- Gallery: `ic_media_gallery.png`
- Video: `ic_media_video.png`
- Audio: `ic_media_audio.png`

The redesign covers the review copies under `design/icons-generated/` and the Android drawable copies under `app/src/main/res/drawable/`.

## Visual Direction

Use Agnes Image 2.1 Flash to generate four independent 512x512 PNG assets. Each icon is a single recognizable media object with transparent background, a thick but soft sticker outline, slightly hand-drawn irregular edges, pastel fills, and small playful accents. The icons should feel cheerful and baby-oriented without becoming animal mascots or losing media-type recognition at 24dp.

Shared style constraints:

- Transparent background with no tile, card, opaque corners, text, letters, watermark, or external shadow.
- Rounded, friendly proportions and a slightly imperfect hand-drawn contour.
- Sticker-like outline in a soft dark plum/pink tone rather than a hard black outline.
- Small coral `#FF7C8C` accents such as a lens highlight, cheek, sound wave, or sparkle.
- Preserve media color roles from the design system:
  - Photo and gallery main fill: green `#4CAF50`.
  - Video main fill: indigo `#5C6BC0`.
  - Audio main fill: orange `#FFA726`.
- Use compact silhouettes with enough solid artwork to remain visible in 24dp and 28dp placements.

Icon-specific motifs:

- Photo: rounded green camera body, pink lens, small friendly highlight, sticker contour.
- Gallery: two overlapping green photo cards, simple hill/sun shapes, pink accent, sticker contour.
- Video: rounded indigo camcorder, pink lens, playful hand-drawn contour, no play triangle inside the icon.
- Audio: rounded orange microphone, pink sound-wave or cheek accents, sticker contour.

## Integration Contract

Keep the existing `MediaTypeIcon`, `MediaIcon`, and `mediaIconRes()` APIs unchanged. Replace only the PNG bytes at the existing resource paths so all current Compose call sites automatically receive the redesign.

Do not change:

- `MediaIcons.kt` mapping or API.
- Top-bar Material icons.
- Video play overlays (`▶`).
- Upload labels, permissions, recorder flow, player flow, accessibility descriptions, or layout sizes.
- Application launcher icon.

## Asset Processing

For each Agnes result:

1. Save the raw review copy under `design/icons-generated/agnes-media-<name>.png`.
2. Convert to RGBA and normalize to exactly 512x512.
3. Remove only connected outer background pixels, preserving pale sticker highlights and interior details.
4. Crop transparent margins to the artwork bounds plus consistent padding, then place back on a 512x512 transparent canvas.
5. Copy the final bytes to `app/src/main/res/drawable/ic_media_<name>.png`.

## Acceptance Criteria

- Four final review and Android PNG pairs exist and are byte-identical.
- Each file is 512x512 RGBA with transparent corners and no opaque tile.
- Each icon visibly follows the C sticker-hand-drawn direction and retains its media-type silhouette.
- The icon family uses the required green, indigo, orange, and coral palette roles.
- `rg` finds no reintroduced media Emoji in the Compose UI.
- `:app:assembleDebug` succeeds.
- The emulator shows the updated style in the home timeline and upload ActionSheet without crashes or log errors.
- The user can compare the final screenshots before any future redesign of top-bar icons.
