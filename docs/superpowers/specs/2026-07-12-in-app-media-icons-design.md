# In-App Media Icon Trial Design

## Scope

Replace the emoji-based media icons in the Compose UI with four independently generated transparent PNG assets:

- Photo: camera motif, existing green media color
- Gallery: stacked-photo motif, existing green media color
- Video: camcorder motif, existing indigo media color
- Audio: microphone motif, existing orange media color

The trial does not replace top-bar actions such as settings, add, back, overflow, share, or delete. Those remain Material icons so the visual comparison stays focused on media icons.

## Visual Direction

Use Agnes Image 2.1 Flash to generate a cohesive icon family. Each asset is a 512x512 PNG with transparent background, no text, no badge, no colored tile, no border, and no watermark. Forms are compact, rounded, softly dimensional, and readable at 24dp. Warm coral `#FF7C8C` is used for subtle highlight accents while each media type keeps its current recognition color:

- Photo and gallery: `#4CAF50`
- Video: `#5C6BC0`
- Audio: `#FFA726`

The assets should be visually compatible with the existing modern, warm, glass-like ShiGuang design system without adding a separate icon background shape.

## Integration

Store generated files under `app/src/main/res/drawable/` using stable names:

- `ic_media_photo.png`
- `ic_media_gallery.png`
- `ic_media_video.png`
- `ic_media_audio.png`

Expose a small Compose mapping from `MediaType` or upload action to the matching drawable resource. Replace emoji rendering in `MediaCard`, `DayGroupCard`, `DayDetailScreen`, `EditMediaSheet`, `MediaPreviewScreen`, and `UploadActionSheet` where the icon represents a media type. Preserve existing play overlays and accessibility descriptions.

## Validation

- Inspect each generated asset at full size and at approximately 24dp.
- Verify PNG alpha at corner pixels is zero and no background tile is present.
- Build `:app:assembleDebug`.
- Install and launch the debug APK on the connected emulator.
- Visually inspect the home timeline and upload action sheet.
- Report any legibility or edge artifacts before expanding the icon replacement to top-bar actions.
