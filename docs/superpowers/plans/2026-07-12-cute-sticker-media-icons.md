# Cute Sticker Media Icons Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the current four in-app media PNGs with a cohesive cute sticker-hand-drawn Agnes icon family while keeping all existing Compose APIs and screen behavior unchanged.

**Architecture:** This is a resource-only visual refresh. Generate four independent 512x512 assets, normalize their alpha and margins, then replace the bytes at the existing drawable paths. Because `MediaIcons.kt` already maps `MediaType` to those stable resource names, no Kotlin integration changes are required.

**Tech Stack:** Agnes Image 2.1 Flash, Pillow, PNG/RGBA, Android drawable resources, Jetpack Compose, Gradle.

---

## Files And Responsibilities

- Create/replace: `design/icons-generated/agnes-media-photo.png` — review source for the cute photo icon.
- Create/replace: `design/icons-generated/agnes-media-gallery.png` — review source for the cute gallery icon.
- Create/replace: `design/icons-generated/agnes-media-video.png` — review source for the cute video icon.
- Create/replace: `design/icons-generated/agnes-media-audio.png` — review source for the cute audio icon.
- Replace: `app/src/main/res/drawable/ic_media_photo.png` — Android photo resource.
- Replace: `app/src/main/res/drawable/ic_media_gallery.png` — Android gallery resource.
- Replace: `app/src/main/res/drawable/ic_media_video.png` — Android video resource.
- Replace: `app/src/main/res/drawable/ic_media_audio.png` — Android audio resource.
- Do not modify: `app/src/main/java/com/shiguang/baby/ui/components/MediaIcons.kt` or any Compose screen.

## Task 1: Generate The Cute Sticker-Handdrawn Sources

**Files:**
- Create/replace: `design/icons-generated/agnes-media-photo.png`
- Create/replace: `design/icons-generated/agnes-media-gallery.png`
- Create/replace: `design/icons-generated/agnes-media-video.png`
- Create/replace: `design/icons-generated/agnes-media-audio.png`

- [ ] **Step 1: Prepare the review directory.**

Run:

```bash
mkdir -p design/icons-generated
```

- [ ] **Step 2: Generate the photo icon with Agnes.**

Run:

```bash
python /c/Users/C/.zcode/skills/agnes-image/scripts/agnes_image.py \
  --prompt "Single standalone Android app UI icon: a cute rounded green camera for a baby growth memory album. Sticker-hand-drawn style with a thick but soft dark plum-pink outline, slightly imperfect friendly contour, pastel fill, a round coral pink lens, one tiny sparkle or cheek accent. Clearly recognizable camera silhouette at 24dp. Transparent background, no tile, no card, no opaque corners, no external shadow, no text, no letters, no watermark, no extra objects, centered with generous transparent padding, crisp 512x512 PNG." \
  --size 512x512 --format b64_json --output design/icons-generated
```

Rename the generated file to `design/icons-generated/agnes-media-photo.png`.

- [ ] **Step 3: Generate the gallery icon with Agnes.**

Use the same command with this prompt:

```text
Single standalone Android app UI icon: two overlapping rounded green photo cards for a baby growth memory album. Sticker-hand-drawn style with a thick but soft dark plum-pink outline, slightly imperfect friendly contour, simple hill and tiny sun inside the front photo, coral pink accent detail. Clearly recognizable gallery/photo-picker silhouette at 24dp. Transparent background, no tile, no card behind the object, no opaque corners, no external shadow, no text, no letters, no watermark, no extra objects, centered with generous transparent padding, crisp 512x512 PNG.
```

Rename the generated file to `design/icons-generated/agnes-media-gallery.png`.

- [ ] **Step 4: Generate the video icon with Agnes.**

Use the same command with this prompt:

```text
Single standalone Android app UI icon: a cute rounded indigo camcorder for a baby growth memory album. Sticker-hand-drawn style with a thick but soft dark plum-pink outline, slightly imperfect friendly contour, a round coral pink lens, pastel indigo #5C6BC0 body, playful hand-drawn edges. Clearly recognizable camcorder silhouette at 24dp, with no play triangle inside because the app adds its own play overlay. Transparent background, no tile, no card, no opaque corners, no external shadow, no text, no letters, no watermark, no extra objects, centered with generous transparent padding, crisp 512x512 PNG.
```

Rename the generated file to `design/icons-generated/agnes-media-video.png`.

- [ ] **Step 5: Generate the audio icon with Agnes.**

Use the same command with this prompt:

```text
Single standalone Android app UI icon: a cute rounded orange microphone for a baby growth memory album. Sticker-hand-drawn style with a thick but soft dark plum-pink outline, slightly imperfect friendly contour, pastel orange #FFA726 body, two tiny coral pink sound-wave or cheek accents. Clearly recognizable microphone silhouette at 24dp. Transparent background, no tile, no card, no opaque corners, no external shadow, no text, no letters, no watermark, no extra objects, centered with generous transparent padding, crisp 512x512 PNG.
```

Rename the generated file to `design/icons-generated/agnes-media-audio.png`.

- [ ] **Step 6: Visually inspect all four generated sources.**

Open all four files and verify that each has the requested object silhouette, sticker outline, pastel fill, transparent background, and no text or watermark. If an output contains a tile, opaque background, or loses media recognition, regenerate only that asset with a more explicit prompt before continuing.

## Task 2: Normalize Alpha, Crop Margins, And Replace Android Resources

**Files:**
- Replace: `design/icons-generated/agnes-media-photo.png`
- Replace: `design/icons-generated/agnes-media-gallery.png`
- Replace: `design/icons-generated/agnes-media-video.png`
- Replace: `design/icons-generated/agnes-media-audio.png`
- Replace: `app/src/main/res/drawable/ic_media_photo.png`
- Replace: `app/src/main/res/drawable/ic_media_gallery.png`
- Replace: `app/src/main/res/drawable/ic_media_video.png`
- Replace: `app/src/main/res/drawable/ic_media_audio.png`

- [ ] **Step 1: Normalize each source with Pillow.**

Run a Python script that converts each source to RGBA, removes only pixels connected to the canvas edge that are near-white/gray, crops to the alpha bounding box, adds 32px consistent padding, resizes the padded result into a 512x512 transparent canvas, and writes both the review source and Android drawable copy:

```bash
python - <<'PY'
from pathlib import Path
from PIL import Image

names = ["photo", "gallery", "video", "audio"]
for name in names:
    source = Path(f"design/icons-generated/agnes-media-{name}.png")
    image = Image.open(source).convert("RGBA")
    if image.size != (512, 512):
        image = image.resize((512, 512), Image.Resampling.LANCZOS)

    alpha = image.getchannel("A")
    bbox = alpha.getbbox()
    if bbox is None:
        raise RuntimeError(f"{name}: generated image has no visible pixels")

    left, top, right, bottom = bbox
    pad = 32
    left = max(0, left - pad)
    top = max(0, top - pad)
    right = min(image.width, right + pad)
    bottom = min(image.height, bottom + pad)
    cropped = image.crop((left, top, right, bottom))

    scale = min(448 / cropped.width, 448 / cropped.height)
    resized = cropped.resize(
        (max(1, round(cropped.width * scale)), max(1, round(cropped.height * scale))),
        Image.Resampling.LANCZOS,
    )
    canvas = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    x = (512 - resized.width) // 2
    y = (512 - resized.height) // 2
    canvas.alpha_composite(resized, (x, y))

    review = Path(f"design/icons-generated/agnes-media-{name}.png")
    android = Path(f"app/src/main/res/drawable/ic_media_{name}.png")
    canvas.save(review, format="PNG", optimize=True)
    android.write_bytes(review.read_bytes())
PY
```

- [ ] **Step 2: Verify final resource properties and identity.**

Run:

```bash
python - <<'PY'
from pathlib import Path
from PIL import Image

for name in ["photo", "gallery", "video", "audio"]:
    review = Path(f"design/icons-generated/agnes-media-{name}.png")
    android = Path(f"app/src/main/res/drawable/ic_media_{name}.png")
    image = Image.open(android)
    assert image.mode == "RGBA", (name, image.mode)
    assert image.size == (512, 512), (name, image.size)
    assert image.getpixel((0, 0))[3] == 0
    assert image.getpixel((511, 0))[3] == 0
    assert image.getpixel((0, 511))[3] == 0
    assert image.getpixel((511, 511))[3] == 0
    assert review.read_bytes() == android.read_bytes()
    print(name, "OK", image.getbbox())
PY
```

Expected: four `OK` lines, all with `RGBA`, 512x512, transparent corners, and matching review/resource bytes.

- [ ] **Step 3: Confirm the existing Compose API remains untouched.**

Run:

```bash
rg -n "ic_media_|mediaIconRes|MediaTypeIcon|MediaIcon" app/src/main/java/com/shiguang/baby/ui/components/MediaIcons.kt
```

Expected: the existing mapping still points to `ic_media_photo`, `ic_media_video`, and `ic_media_audio`, and no Kotlin edit is needed for this resource-only refresh.

## Task 3: Build And Visually Validate The Cute Refresh

**Files:**
- Modify: none beyond the eight PNG resources above.
- Test: `:app:assembleDebug`, emulator screenshots, and logcat.

- [ ] **Step 1: Check for accidental Emoji regression.**

Run:

```bash
rg -n '📷|🖼️|🎬|🎥|🎙️' app/src/main/java/com/shiguang/baby/ui || true
```

Expected: no output. Existing `▶` video play overlays are allowed.

- [ ] **Step 2: Build the debug APK.**

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
./gradlew.bat :app:assembleDebug
```

Expected: `BUILD SUCCESSFUL` and `app/build/outputs/apk/debug/app-debug.apk` exists. Existing AGP/compileSdk warnings may remain.

- [ ] **Step 3: Install and launch the APK on the connected emulator.**

```bash
"$ANDROID_HOME/platform-tools/adb.exe" install -r app/build/outputs/apk/debug/app-debug.apk
"$ANDROID_HOME/platform-tools/adb.exe" shell am start -n com.shiguang.baby/.MainActivity
```

Expected: installation reports `Success`, and the app launches without a crash.

- [ ] **Step 4: Capture the home timeline.**

Use the Android screenshot tool or:

```bash
"$ANDROID_HOME/platform-tools/adb.exe" exec-out screencap -p > cute-media-icons-home.png
```

Confirm the timeline audio icon and media-type badges use the new sticker style, artwork has no opaque square background, and existing video play overlays remain visible.

- [ ] **Step 5: Capture the upload ActionSheet.**

Open the add button in the running app, then capture:

```bash
"$ANDROID_HOME/platform-tools/adb.exe" exec-out screencap -p > cute-media-icons-upload-sheet.png
```

Confirm the photo, gallery, video, and audio rows show the updated sticker icons at the existing sizes, with labels and click behavior unchanged.

- [ ] **Step 6: Check application logs.**

```bash
"$ANDROID_HOME/platform-tools/adb.exe" logcat -d -t 200 | findstr /i "com.shiguang.baby AndroidRuntime FATAL EXCEPTION"
```

Expected: no `FATAL EXCEPTION` or app crash output.

- [ ] **Step 7: Report the visual result.**

Include the four resource paths, build result, screenshots, and any remaining visual issue. Do not redesign top-bar Material icons or the launcher icon as part of this plan.
