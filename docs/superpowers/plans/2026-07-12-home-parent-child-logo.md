# 首页手绘「拾光」Logo Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将首页顶部栏当前的亲子圆形图标替换为可清楚识别中文“拾光”的横向手绘可爱字标。

**Architecture:** 使用 Agnes Image 2.1 Flash 生成横向“拾光”候选字标，人工检查中文笔画与风格后，将候选图本地处理为透明 RGBA PNG。Compose 顶部栏继续使用同一个 `R.drawable.ic_app_logo` 资源，只将显示尺寸从方形 32dp 改为横向 72×32dp；多选状态和宝宝姓名副标题保持原逻辑。

**Tech Stack:** Agnes Image 2.1 Flash、Pillow、Kotlin 2.0.21、Jetpack Compose Material3、Android resource system、Gradle/AGP 8.7.3、Android Emulator。

---

## File Structure

- Replace: `app/src/main/res/drawable/ic_app_logo.png` — 横向、透明、包含正确中文“拾光”的手绘字标。
- Modify: `app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt:68-82` — 将 Logo 的显示约束从 `32.dp` 改为 `width(72.dp).height(32.dp)`。
- Modify: `tools/verify_logo_asset.sh` — 校验横向 RGBA 资源、透明像素和合理长宽比，不再要求 1024×1024 方图。
- Modify: `docs/design/DESIGN_SYSTEM.md` — 将亲子拥抱圆环规范修订为横向手绘“拾光”字标规范。

### Task 1: Generate and Select a Correct Chinese Wordmark

**Files:**
- Replace: `app/src/main/res/drawable/ic_app_logo.png`

- [ ] **Step 1: Generate the first horizontal Agnes candidate.**

Run the Agnes generator with a 1024×512 canvas and this exact prompt:

```text
A horizontal Chinese app wordmark logo containing exactly the two correct Simplified Chinese characters “拾光”, clearly readable and spelled exactly as provided. The characters are the main subject and occupy most of the composition. Draw them in a thick rounded candy-like handwritten style: soft, playful, cute, slightly irregular hand-drawn strokes, suitable for a warm baby growth photo album app. Dominant warm pink #FF7C8C, creamy-white inner highlights and sticker outline, with only one tiny sparkle and one tiny heart as restrained decorations. Preserve every Chinese stroke accurately; do not stylize the characters into illegible symbols. No English, no APP text, no extra Chinese characters, no parent-child figure, no circular badge, no rectangle, no background scene, no shadow, no watermark. Transparent background. Wide horizontal composition with generous transparent padding, optimized to remain readable at 72×32dp.
```

Command:

```bash
python /c/Users/C/.codex/skills/agnes-image/scripts/agnes_image.py \
  --prompt "<the exact prompt above>" \
  --size 1024x512 \
  --format b64_json \
  --output "C:/AI/giuhub/拾光/app/src/main/res/drawable"
```

- [ ] **Step 2: Inspect the candidate before accepting it.**

Open the generated image and reject it if any of these are true:

- “拾” or “光” is misspelled, missing strokes, merged beyond recognition, or replaced by a similar-looking symbol;
- extra English, `APP`, unrelated Chinese characters, people, badges, backgrounds, watermarks, or large decorations appear;
- the style looks like a standard system/print font instead of a rounded hand-drawn candy wordmark;
- the text is too narrow, too detailed, or too low-contrast to read at 72×32dp.

If rejected, generate one additional candidate with the same required text and a stricter phrase: `Typography-first logo. Exact readable Chinese glyphs are more important than decoration.` Select only a candidate that visibly reads “拾光”.

- [ ] **Step 3: Convert the accepted candidate to transparent RGBA.**

Agnes currently returns RGB PNGs even when transparency is requested. Use Pillow to remove only low-saturation light background pixels while preserving pink strokes and creamy-white highlights enclosed by the wordmark. Save the result to:

```text
app/src/main/res/drawable/ic_app_logo.png
```

The processing script must:

- convert the accepted image to `RGBA`;
- derive foreground from warm-pink saturation plus connected creamy-white pixels adjacent to the pink strokes;
- set unrelated gray/white checkerboard pixels to alpha 0;
- crop to the nontransparent bounding box with at least 24px transparent padding;
- place the cropped mark on a transparent horizontal canvas without stretching;
- remove all temporary `agnes-*.png` candidates after the final image is visually approved.

- [ ] **Step 4: Create and inspect a 72×32dp-equivalent preview.**

Composite the transparent wordmark onto `#F8F9FA` at a 144×64 px preview size. Open it and verify:

- both characters are immediately readable as “拾光”;
- hand-drawn rounded strokes remain visible;
- tiny decorations do not look like punctuation or extra characters;
- no checkerboard residue or opaque rectangle remains.

- [ ] **Step 5: Record Git limitation.**

The workspace is not a Git repository, so do not attempt a commit. Report this limitation in the final summary.

### Task 2: Update Asset Validation and Top-Bar Layout

**Files:**
- Modify: `tools/verify_logo_asset.sh`
- Modify: `app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt:68-82`

- [ ] **Step 1: Update the logo validator for a horizontal transparent resource.**

The Pillow fallback must validate:

```python
image = Image.open(asset)
width, height = image.size

if image.mode != "RGBA":
    raise SystemExit(f"Expected RGBA, got {image.mode}")
if width <= height:
    raise SystemExit(f"Expected horizontal logo, got {width}x{height}")
if width / height < 1.7 or width / height > 4.0:
    raise SystemExit(f"Expected aspect ratio between 1.7 and 4.0, got {width / height:.2f}")

alpha_range = image.getchannel("A").getextrema()
if alpha_range != (0, 255):
    raise SystemExit(f"Expected transparent and opaque pixels, got alpha range {alpha_range}")
```

Run:

```bash
bash tools/verify_logo_asset.sh
```

Expected: validation succeeds and prints the actual horizontal dimensions, RGBA mode, aspect ratio, and alpha range.

- [ ] **Step 2: Change the Compose Logo dimensions.**

Add this import if absent:

```kotlin
import androidx.compose.foundation.layout.width
```

Keep the existing `height` import if available; otherwise add:

```kotlin
import androidx.compose.foundation.layout.height
```

Replace:

```kotlin
modifier = Modifier.size(32.dp)
```

with:

```kotlin
modifier = Modifier
    .width(72.dp)
    .height(32.dp)
```

Remove the now-unused `size` import. Keep `ContentScale.Fit`, `contentDescription = "拾光"`, the baby-name block, selection-mode block, navigation controls, actions, and background drawing unchanged.

- [ ] **Step 3: Build the debug APK.**

Run:

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
./gradlew.bat assembleDebug
```

Expected: `BUILD SUCCESSFUL` and `app/build/outputs/apk/debug/app-debug.apk` exists.

### Task 3: Update Documentation and Verify on Emulator

**Files:**
- Modify: `docs/design/DESIGN_SYSTEM.md`
- Verify: `app/src/main/res/drawable/ic_app_logo.png`
- Verify: `app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt`

- [ ] **Step 1: Replace the homepage Logo design-system section.**

Document these exact rules:

```markdown
### 1.5.1 首页品牌 Logo

首页顶部栏使用横向手绘“拾光”字标 `app/src/main/res/drawable/ic_app_logo.png`：

- 字标必须正确、清楚地显示中文“拾光”，不包含英文、`APP` 或其他文字；
- 采用粗圆糖果感手写字，保留轻微手绘不规则感；
- 使用温暖粉 `#FF7C8C`、奶油白高光/贴纸轮廓和少量浅粉层次；
- 只允许一至两处小星光、爱心等装饰，不得遮挡文字；
- 最终资源为横向 RGBA PNG，透明背景，无底板、徽章、阴影和水印；
- Compose 以 72×32dp `ContentScale.Fit` 显示；宝宝姓名继续显示在字标下方；
- 多选状态继续显示“已选 N 项”，不显示 Logo。
```

- [ ] **Step 2: Install and launch on the existing emulator.**

Use `emulator-5554`:

```text
APK: app/build/outputs/apk/debug/app-debug.apk
Application ID: com.shiguang.baby
```

Install with replace enabled, then launch the app.

- [ ] **Step 3: Verify normal and scrolled states.**

Capture normal and scrolled screenshots. Verify:

- the top bar visibly reads “拾光” in a hand-drawn cute style;
- the wordmark does not collide with the settings button, baby name, overflow button, or add button;
- the baby name remains below the wordmark;
- the transparent and opaque top-bar backgrounds both preserve legibility and layout stability.

- [ ] **Step 4: Verify selection mode.**

Enter multi-select through a media card's long-press menu. Confirm:

- the wordmark disappears;
- “已选 1 项” appears;
- exit, select-all, and delete controls remain available.

- [ ] **Step 5: Report test status accurately.**

Report:

- asset validation result;
- `assembleDebug` result;
- emulator screenshots and UI-state checks;
- `testDebugUnitTest` remains blocked by the pre-existing conflict between `kotlin-test-junit5` and `kotlin-test-junit`, unless that unrelated configuration has changed. Do not modify test dependencies as part of this Logo task.

## Plan Self-Review

- **Spec coverage:** The plan requires the exact text “拾光”, hand-drawn candy styling, warm-pink palette, restrained decorations, horizontal 72×32dp layout, transparent RGBA output, normal/scrolled/multi-select verification, and no reuse of the current parent-child icon.
- **Placeholder scan:** The Agnes prompt, rejection rules, processing requirements, Compose code, validator code, build command, documentation content, and emulator acceptance criteria are explicit.
- **Type consistency:** The drawable remains `R.drawable.ic_app_logo`; Compose uses `Modifier.width(72.dp).height(32.dp)` with `ContentScale.Fit`; the validator accepts variable horizontal dimensions rather than the obsolete 1024×1024 square requirement.
