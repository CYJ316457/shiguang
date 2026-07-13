# In-App Media Icons Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Generate four cohesive transparent Agnes PNG icons and replace the app's media-related emoji in Compose while preserving existing Material top-bar icons and play overlays.

**Architecture:** Keep generated assets as Android drawable resources and centralize media-type-to-resource mapping in one Compose UI helper. Update each existing media presentation site to consume that helper, while upload actions accept an explicit drawable resource. No media-domain or repository behavior changes are needed.

**Tech Stack:** Agnes Image 2.1 Flash, PNG/RGBA assets, Pillow for deterministic alpha cleanup, Kotlin, Jetpack Compose Material3, Coil, Gradle Android plugin.

---

## Files And Responsibilities

- Create: `design/icons-generated/` — review copies returned by Agnes before Android integration.
- Create: `app/src/main/res/drawable/ic_media_photo.png` — camera/photo icon.
- Create: `app/src/main/res/drawable/ic_media_gallery.png` — stacked-photo gallery icon.
- Create: `app/src/main/res/drawable/ic_media_video.png` — camcorder/video icon.
- Create: `app/src/main/res/drawable/ic_media_audio.png` — microphone/audio icon.
- Create: `app/src/main/java/com/shiguang/baby/ui/components/MediaIcons.kt` — drawable mapping and reusable Compose image wrapper.
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/MediaCard.kt` — replace timeline badge and audio placeholder emoji.
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/DayGroupCard.kt` — replace compact audio thumbnail emoji.
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/DayDetailScreen.kt` — replace detail-grid audio thumbnail emoji.
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/EditMediaSheet.kt` — replace edit-preview audio emoji.
- Modify: `app/src/main/java/com/shiguang/baby/ui/preview/MediaPreviewScreen.kt` — replace full-screen audio player emoji.
- Modify: `app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt` — replace upload action emoji with generated assets.

## Task 1: Generate And Normalize The Four PNG Assets

**Files:**
- Create: `design/icons-generated/agnes-media-photo.png`
- Create: `design/icons-generated/agnes-media-gallery.png`
- Create: `design/icons-generated/agnes-media-video.png`
- Create: `design/icons-generated/agnes-media-audio.png`
- Create: `app/src/main/res/drawable/ic_media_photo.png`
- Create: `app/src/main/res/drawable/ic_media_gallery.png`
- Create: `app/src/main/res/drawable/ic_media_video.png`
- Create: `app/src/main/res/drawable/ic_media_audio.png`

- [ ] **Step 1: Generate the photo icon.**

Run from the project root:

```bash
mkdir -p design/icons-generated
python /c/Users/C/.zcode/skills/agnes-image/scripts/agnes_image.py \
  --prompt "Single standalone app UI icon, a friendly rounded camera silhouette for a baby memory album, transparent background, no card, no tile, no border, no shadow, no text, no letters, no watermark. Compact centered object with soft glass-like dimensional highlights, clean simple geometry, warm coral #FF7C8C highlight accents and fresh green #4CAF50 main body, premium modern family app style, crisp edges, readable at 24dp, isolated object with generous transparent padding." \
  --size 512x512 --format b64_json --output design/icons-generated
```

Rename the generated file to `design/icons-generated/agnes-media-photo.png`.

- [ ] **Step 2: Generate the gallery icon.**

Use the same command with this prompt:

```text
Single standalone app UI icon, two overlapping rounded photographs representing a gallery picker for a baby memory album, transparent background, no card, no tile, no border, no shadow, no text, no letters, no watermark. Compact centered object with soft glass-like dimensional highlights, clean simple geometry, warm coral #FF7C8C highlight accents and fresh green #4CAF50 main body, premium modern family app style, crisp edges, readable at 24dp, isolated object with generous transparent padding.
```

Save as `design/icons-generated/agnes-media-gallery.png`.

- [ ] **Step 3: Generate the video icon.**

Use the same command with this prompt:

```text
Single standalone app UI icon, a friendly rounded camcorder silhouette for a baby memory album, transparent background, no card, no tile, no border, no shadow, no text, no letters, no watermark. Compact centered object with soft glass-like dimensional highlights, clean simple geometry, warm coral #FF7C8C highlight accents and indigo #5C6BC0 main body, premium modern family app style, crisp edges, readable at 24dp, isolated object with generous transparent padding.
```

Save as `design/icons-generated/agnes-media-video.png`.

- [ ] **Step 4: Generate the audio icon.**

Use the same command with this prompt:

```text
Single standalone app UI icon, a friendly rounded studio microphone silhouette for a baby memory album, transparent background, no card, no tile, no border, no shadow, no text, no letters, no watermark. Compact centered object with soft glass-like dimensional highlights, clean simple geometry, warm coral #FF7C8C highlight accents and orange #FFA726 main body, premium modern family app style, crisp edges, readable at 24dp, isolated object with generous transparent padding.
```

Save as `design/icons-generated/agnes-media-audio.png`.

- [ ] **Step 5: Normalize each returned file to 512x512 RGBA and remove edge backgrounds.**

For each file, run a Pillow normalization command that preserves the icon interior, makes pixels connected to the outer edge transparent when they are near-white/near-gray, and writes a PNG with alpha:

```bash
python -c "from PIL import Image; from pathlib import Path; import collections; src=Path('design/icons-generated/agnes-media-photo.png'); im=Image.open(src).convert('RGBA').resize((512,512), Image.Resampling.LANCZOS); px=im.load(); w,h=im.size; q=collections.deque([(x,y) for x in range(w) for y in (0,h-1)] + [(x,y) for y in range(h) for x in (0,w-1)]); seen=set(q); 
while q:
 x,y=q.popleft(); r,g,b,a=px[x,y];
 if a == 0 or max(r,g,b)-min(r,g,b) <= 18 and min(r,g,b) >= 220:
  px[x,y]=(r,g,b,0)
  for nx,ny in ((x-1,y),(x+1,y),(x,y-1),(x,y+1)):
   if 0 <= nx < w and 0 <= ny < h and (nx,ny) not in seen: seen.add((nx,ny)); q.append((nx,ny))
 else: continue
im.save('app/src/main/res/drawable/ic_media_photo.png', optimize=True)"
```

Repeat the same normalization for `gallery`/`video`/`audio`, changing the source and output names. If Agnes already returns transparent corners, the flood-fill leaves the interior unchanged.

- [ ] **Step 6: Verify every normalized asset before touching Kotlin.**

Run:

```bash
python -c "from PIL import Image; from pathlib import Path; names=['photo','gallery','video','audio'];
for name in names:
 p=Path('app/src/main/res/drawable/ic_media_'+name+'.png'); im=Image.open(p); assert im.mode == 'RGBA' and im.size == (512,512), (name, im.mode, im.size); assert im.getpixel((0,0))[3] == 0, name; print(name, im.mode, im.size, 'corner-alpha=0')"
```

Expected: four lines reporting `RGBA (512, 512) corner-alpha=0`.

## Task 2: Add A Central Compose Media Icon Helper

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/ui/components/MediaIcons.kt`

- [ ] **Step 1: Add the resource mapping and image wrapper.**

Create this file:

```kotlin
package com.shiguang.baby.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.shiguang.baby.R
import com.shiguang.baby.domain.model.MediaType

@DrawableRes
fun mediaIconRes(mediaType: MediaType): Int = when (mediaType) {
    MediaType.PHOTO -> R.drawable.ic_media_photo
    MediaType.VIDEO -> R.drawable.ic_media_video
    MediaType.AUDIO -> R.drawable.ic_media_audio
}

@Composable
fun MediaTypeIcon(
    mediaType: MediaType,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    Image(
        painter = painterResource(mediaIconRes(mediaType)),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}

@Composable
fun MediaIcon(
    @DrawableRes iconRes: Int,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    Image(
        painter = painterResource(iconRes),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}
```

- [ ] **Step 2: Compile the helper in isolation.**

Run:

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
./gradlew.bat :app:compileDebugKotlin
```

Expected: `BUILD SUCCESSFUL`.

## Task 3: Replace Timeline Card Media Emoji

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/MediaCard.kt`

- [ ] **Step 1: Replace the emoji state with a resource id.**

Import `MediaTypeIcon`, `MediaIcon`, and `mediaIconRes` from `ui.components`. Replace the `typeEmoji` `when` block with:

```kotlin
val typeIconRes = mediaIconRes(mediaItem.mediaType)
```

- [ ] **Step 2: Update the type badges.**

Change `TypeIconBadge` calls from `emoji = typeEmoji` to `iconRes = typeIconRes`. Change the helper signature and body to:

```kotlin
@Composable
private fun TypeIconBadge(
    @DrawableRes iconRes: Int,
    color: Color,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(if (compact) 24.dp else 28.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center
    ) {
        MediaIcon(
            iconRes = iconRes,
            modifier = Modifier.size(if (compact) 15.dp else 18.dp)
        )
    }
}
```

Add `androidx.annotation.DrawableRes` to imports and remove the now-unused `sp` import if no other text uses it.

- [ ] **Step 3: Replace the large audio placeholder.**

Replace the audio branch's centered `Text("🎙️", ...)` with:

```kotlin
MediaTypeIcon(
    mediaType = MediaType.AUDIO,
    modifier = Modifier.size(if (density == TimelineDensity.COMPACT) 40.dp else 64.dp),
    contentDescription = "音频"
)
```

Keep the date, duration, type badge, gradients, and video play overlay unchanged.

## Task 4: Replace Grid And Detail Audio Emoji

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/DayGroupCard.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/DayDetailScreen.kt`

- [ ] **Step 1: Update `DayGroupCard.kt`.**

Import `MediaTypeIcon` from `ui.components`. In `MediaThumb`, replace:

```kotlin
Text("🎙️", fontSize = 20.sp)
```

with:

```kotlin
MediaTypeIcon(
    mediaType = MediaType.AUDIO,
    modifier = Modifier.size(32.dp),
    contentDescription = "音频"
)
```

Keep `sp` if it is still used by the edit/delete menu text; it is used elsewhere in this file.

- [ ] **Step 2: Update `DayDetailScreen.kt`.**

Import `MediaTypeIcon`. In `DayDetailThumbContent`, replace:

```kotlin
Text(text = "🎙️", fontSize = 28.sp)
```

with:

```kotlin
MediaTypeIcon(
    mediaType = MediaType.AUDIO,
    modifier = Modifier.size(44.dp),
    contentDescription = "音频"
)
```

Retain all video thumbnail and play-overlay behavior.

## Task 5: Replace Edit, Preview, And Upload Emoji

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/EditMediaSheet.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/preview/MediaPreviewScreen.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt`

- [ ] **Step 1: Update the edit sheet audio preview.**

Import `MediaTypeIcon` and replace the audio branch's `Text("🎙️", style = MaterialTheme.typography.displaySmall)` with:

```kotlin
MediaTypeIcon(
    mediaType = MediaType.AUDIO,
    modifier = Modifier.size(64.dp),
    contentDescription = "音频"
)
```

- [ ] **Step 2: Update the full-screen audio preview.**

Import `MediaTypeIcon` and replace the first line in the `isAudio` column:

```kotlin
Text("🎙️", style = MaterialTheme.typography.displayLarge)
```

with:

```kotlin
MediaTypeIcon(
    mediaType = MediaType.AUDIO,
    modifier = Modifier.size(96.dp),
    contentDescription = "音频"
)
```

Keep the player controls and `音频播放中` label unchanged.

- [ ] **Step 3: Change upload options from text emoji to drawable ids.**

Import `androidx.annotation.DrawableRes`, `com.shiguang.baby.R`, and `com.shiguang.baby.ui.components.MediaIcon`. Replace the four option declarations with:

```kotlin
UploadOption(iconRes = R.drawable.ic_media_photo, label = "拍照") {
    withPermission(Manifest.permission.CAMERA) { launchCameraCapture() }
}
UploadOption(iconRes = R.drawable.ic_media_gallery, label = "从相册选照片（可多选）") {
    galleryImageLauncher.launch(
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    )
}
UploadOption(iconRes = R.drawable.ic_media_video, label = "从相册选视频（可多选）") {
    galleryVideoLauncher.launch(
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
    )
}
UploadOption(iconRes = R.drawable.ic_media_video, label = "录制视频") {
    withPermission(Manifest.permission.CAMERA) { launchVideoCapture() }
}
UploadOption(iconRes = R.drawable.ic_media_audio, label = "录音") {
    withPermission(Manifest.permission.RECORD_AUDIO) { showRecorder = true }
}
```

Change the helper signature and icon row from `String`/`Text` to:

```kotlin
@Composable
private fun UploadOption(
    @DrawableRes iconRes: Int,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        MediaIcon(
            iconRes = iconRes,
            modifier = Modifier.size(28.dp),
            contentDescription = label
        )
        Spacer(modifier = Modifier.size(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
```

- [ ] **Step 4: Search for remaining media emoji.**

Run:

```bash
rg -n '📷|🖼️|🎬|🎥|🎙️' app/src/main/java/com/shiguang/baby/ui
```

Expected: no media icon emoji in Compose UI files. A remaining `▶` play overlay is expected because this trial explicitly preserves play controls.

## Task 6: Build And Visually Validate The Trial

**Files:**
- Modify: none beyond the files above.
- Test: generated PNG alpha and Android debug build.

- [ ] **Step 1: Run the focused Kotlin compilation.**

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
./gradlew.bat :app:compileDebugKotlin
```

Expected: `BUILD SUCCESSFUL` with no Kotlin errors.

- [ ] **Step 2: Build the complete debug APK.**

```bash
./gradlew.bat assembleDebug
```

Expected: `BUILD SUCCESSFUL` and `app/build/outputs/apk/debug/app-debug.apk` exists.

- [ ] **Step 3: Install and launch on the connected emulator.**

```bash
"$ANDROID_HOME/platform-tools/adb.exe" install -r app/build/outputs/apk/debug/app-debug.apk
"$ANDROID_HOME/platform-tools/adb.exe" shell am start -n com.shiguang.baby/.MainActivity
```

Expected: install reports `Success` and the app launches without a crash.

- [ ] **Step 4: Inspect the home timeline.**

Capture a screenshot and check that photo/video badges and audio placeholders use the generated icons, remain centered, and have no opaque square backgrounds. Confirm the existing play button remains visible on video cards.

- [ ] **Step 5: Inspect the upload sheet.**

Open the add action and confirm the five rows show generated camera, gallery, video, video, and audio icons with the existing labels and tap behavior unchanged.

- [ ] **Step 6: Inspect detail/edit/preview paths.**

Open an audio item if available and verify the generated audio icon appears in the detail grid, edit sheet, and full-screen preview. If no audio sample is available, verify the composable paths compile and report that runtime coverage was skipped.

- [ ] **Step 7: Record trial outcome.**

Document the build result, alpha validation, emulator screenshots, and any visual issue in the final response. Do not expand the replacement to top-bar Material icons until the user evaluates this trial.
