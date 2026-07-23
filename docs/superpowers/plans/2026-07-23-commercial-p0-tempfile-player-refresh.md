# Commercial P0: Temp File Cleanup + Player Lifecycle + Upload Refresh

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the three commercial P0 gaps: (1) capture temp-file leak + FileProvider over-exposure, (2) media preview player lifecycle/fullscreen edge cases, (3) upload success reliability so the timeline always reflects new media.

**Architecture:** Keep the existing Room + Flow timeline. Capture files already live under `context.filesDir` via `MediaFileHelper.createCaptureFile`; this plan only adds cancel/failure cleanup and narrows FileProvider cache paths. Player keeps Compose-owned fullscreen state and ExoPlayer lifecycle observers, but must avoid double-release and resume after user-initiated pause. Upload continues to write through `MediaRepository.insert` and Room Flow; this plan hardens single-capture error paths and explicit success feedback without forcing a manual refresh.

**Tech Stack:** Kotlin, Jetpack Compose, Room Flow, Media3 ExoPlayer, AndroidX FileProvider, Git Bash + Gradle on Windows.

**Current-state baseline (do not re-fix):**
- Capture already uses `context.filesDir` (`Pictures/Movies/Music`), not `getExternalFilesDir`.
- BabyInfo already persists via Room (`BabyRepository.saveBabyInfo`).
- Home timeline already collects `mediaRepository.getAllMediaItems()` Flow after insert.
- Fullscreen orientation no longer uses `DisposableEffect(isFullscreen)` race pattern; uses `LaunchedEffect(activity, isFullscreen)`.
- Player pause/resume already records `playWhenReady` on `ON_PAUSE`.

**Remaining real gaps this plan targets:**
1. Camera/video cancel leaves orphan files under `filesDir`.
2. Single-capture insert failure does not delete the internal capture file.
3. `file_paths.xml` still exposes entire `cache/` root.
4. Player can double-`release()` on destroy path.
5. Fullscreen may leave system bars/orientation inconsistent if user leaves while rotating.
6. Single upload lacks clear success/failure message; failed prepare can leave capture file.

---

## File Structure

| File | Responsibility |
|------|----------------|
| Modify: `app/src/main/res/xml/file_paths.xml` | Narrow cache FileProvider path to `share/` only |
| Modify: `app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt` | Safe delete helpers for capture/orphan files |
| Modify: `app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt` | Cancel cleanup for camera/video; audio dispose cleanup |
| Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt` | Single-capture insert try/catch + delete on failure + success message |
| Modify: `app/src/main/java/com/shiguang/baby/ui/preview/MediaPreviewScreen.kt` | Player single-release, lifecycle resume correctness, leave-fullscreen safety |
| Optional verify only: `app/src/main/java/com/shiguang/baby/data/share/TimelinePosterRenderer.kt` | Confirm share still writes `cacheDir/share/` after FileProvider change |
| Manual verify: device/emulator | Capture cancel, upload appear, fullscreen, background resume |

No new unit-test target required for UI lifecycle; pure helper delete logic may be validated by a tiny JVM-free check or manual steps because current project unit tests still have Kotlin/AGP classpath issues.

---

### Task 1: Harden FileProvider cache path

**Files:**
- Modify: `app/src/main/res/xml/file_paths.xml`
- Verify: `app/src/main/java/com/shiguang/baby/data/share/TimelinePosterRenderer.kt` (writes `cache/share`)
- Verify: `app/src/main/java/com/shiguang/baby/util/ShareHelper.kt`

- [ ] **Step 1: Confirm share output directory**

Open `TimelinePosterRenderer.kt` and confirm it creates:

```kotlin
val dir = File(context.cacheDir, "share").apply { mkdirs() }
```

If it uses any other cache subpath, either keep that path in `file_paths.xml` or move write path to `share/`. Current expected path is `cache/share`.

- [ ] **Step 2: Narrow FileProvider cache entry**

Replace `app/src/main/res/xml/file_paths.xml` entire contents with:

```xml
<?xml version="1.0" encoding="utf-8"?>
<paths>
    <files-path name="pictures" path="Pictures/" />
    <files-path name="movies" path="Movies/" />
    <files-path name="music" path="Music/" />
    <!-- Only share exports are exposed from cache; never expose cache root -->
    <cache-path name="share" path="share/" />
</paths>
```

- [ ] **Step 3: Confirm `MediaFileHelper.resolveFile` still resolves share cache URIs**

In `MediaFileHelper.resolveFile`, content URI branch currently maps:

```kotlin
"cache" -> File(context.cacheDir, relative)
```

After renaming path name from `cache` to `share`, FileProvider URI path becomes `/share/...`, so update the branch to:

```kotlin
when (name) {
    "pictures" -> File(context.filesDir, "Pictures/$relative")
    "movies" -> File(context.filesDir, "Movies/$relative")
    "music" -> File(context.filesDir, "Music/$relative")
    "share", "cache" -> File(context.cacheDir, if (name == "share") "share/$relative" else relative)
    else -> null
}
```

Keep `"cache"` only as a read compatibility branch for any old in-memory URI; new exports must use `share`.

Also update `deleteInternalUri` if it only checks cache root: current code already allows any path under `cacheDir`, so no change required there.

- [ ] **Step 4: Compile resources**

Run:

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
cd /c/AI/giuhub/拾光
./gradlew.bat :app:processDebugResources
```

Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/res/xml/file_paths.xml app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt
git commit -m "$(cat <<'EOF'
fix(security): 收窄 FileProvider 缓存暴露范围

仅暴露 cache/share，并兼容解析 share 路径。
EOF
)"
```

---

### Task 2: Capture cancel / failure temp-file cleanup

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt`

- [ ] **Step 1: Add a safe delete helper for FileProvider/content capture URIs**

In `MediaFileHelper.kt`, add:

```kotlin
/**
 * 删除拍照/录像/录音产生的内部文件。
 * 仅允许删除 filesDir 或 cacheDir 下的文件，避免误删外部 URI。
 */
fun deleteCaptureUri(context: Context, uri: Uri?) {
    if (uri == null) return
    deleteInternalUri(context, uri.toString())
}

fun deleteCaptureUriString(context: Context, uriString: String?) {
    deleteInternalUri(context, uriString)
}
```

These are thin wrappers around existing `deleteInternalUri` so call sites stay readable.

- [ ] **Step 2: Clean camera/video cancel in `UploadActionSheet`**

In `UploadActionSheet.kt`, change camera and video launcher callbacks to delete the pending file when cancelled or failed:

```kotlin
val cameraLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.TakePicture()
) { success ->
    val uri = pendingUri
    pendingUri = null
    if (success && uri != null) {
        processMedia(uri, defaultMime = "image/jpeg", alreadyInternal = true)
    } else {
        MediaFileHelper.deleteCaptureUri(context, uri)
    }
}

val videoLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CaptureVideo()
) { success ->
    val uri = pendingUri
    pendingUri = null
    if (success && uri != null) {
        processMedia(uri, defaultMime = "video/mp4", alreadyInternal = true)
    } else {
        MediaFileHelper.deleteCaptureUri(context, uri)
    }
}
```

Important: clear `pendingUri` immediately so a later gallery pick cannot reuse a stale capture URI.

- [ ] **Step 3: If `processMedia` fails for an already-internal capture, delete it**

Update local `processMedia` so failure on internal capture does not leave orphans:

```kotlin
fun processMedia(
    sourceUri: Uri,
    defaultMime: String = "image/jpeg",
    defaultTakenAt: Long = System.currentTimeMillis(),
    alreadyInternal: Boolean = false,
    durationOverrideMs: Long? = null
) {
    when (
        val result = MediaImportHelper.prepareFromUri(
            context = context,
            sourceUri = sourceUri,
            defaultMime = defaultMime,
            defaultTakenAt = defaultTakenAt,
            alreadyInternal = alreadyInternal,
            durationOverrideMs = durationOverrideMs
        )
    ) {
        is MediaImportHelper.PrepareResult.Success -> onMediaCapturedState(result.media)
        is MediaImportHelper.PrepareResult.Failure -> {
            if (alreadyInternal) {
                MediaFileHelper.deleteCaptureUri(context, sourceUri)
            }
            onErrorState(result.message)
        }
    }
}
```

Note: for `alreadyInternal = true`, `prepareFromUri` keeps `sourceUri` as final URI; deleting on failure is correct. For gallery imports (`alreadyInternal = false`), `prepareFromUri` already deletes the copied file when future-time validation fails; do not delete the original gallery URI.

- [ ] **Step 4: Audio dialog dispose cleanup**

In `AudioRecordDialog`, current dispose only releases the recorder. Update dispose so an in-progress cancel path does not leave an empty file if composition is disposed mid-record:

```kotlin
DisposableEffect(Unit) {
    onDispose {
        try {
            recorder?.release()
        } catch (_: Exception) {
        }
        // 若对话框被销毁且未走 stopInternal(save=true)，删除未提交录音
        val file = outputFile
        if (file != null && !isRecording) {
            // no-op: already finalized by stopInternal
        }
        if (file != null && isRecording) {
            try {
                file.delete()
            } catch (_: Exception) {
            }
        }
    }
}
```

Because `isRecording`/`outputFile` are Compose state captured at effect creation time, prefer a more reliable pattern using remembered holders:

```kotlin
val recorderRef = remember { arrayOfNulls<MediaRecorder>(1) }
val outputFileRef = remember { arrayOfNulls<File>(1) }
val committedRef = remember { booleanArrayOf(false) }

// whenever recorder/outputFile/commit changes, assign into refs
// in stopInternal(save=true): committedRef[0] = true before onRecorded
// onDispose:
DisposableEffect(Unit) {
    onDispose {
        try { recorderRef[0]?.release() } catch (_: Exception) {}
        if (!committedRef[0]) {
            outputFileRef[0]?.delete()
        }
        recorderRef[0] = null
        outputFileRef[0] = null
    }
}
```

Apply this carefully: after successful save, set `committedRef[0] = true` so the saved file is not deleted.

- [ ] **Step 5: Single-capture insert failure cleanup + success feedback in ViewModel**

In `HomeViewModel.addCapturedMedia`, wrap insert and clean up on failure:

```kotlin
fun addCapturedMedia(captured: CapturedMedia) {
    viewModelScope.launch {
        val babyInfo = babyRepository.getBabyInfoOnce()
        if (babyInfo == null) {
            MediaFileHelper.deleteCaptureUriString(appContext, captured.uri)
            messageEvent.trySend("请先完善宝宝信息")
            return@launch
        }
        if (captured.takenAt > System.currentTimeMillis() + 60_000) {
            MediaFileHelper.deleteCaptureUriString(appContext, captured.uri)
            messageEvent.trySend("拍摄时间不能是未来时间")
            return@launch
        }
        try {
            insertCaptured(captured, babyInfo.id)
            hideUploadSheet()
            messageEvent.trySend(
                when (captured.mediaType) {
                    MediaType.PHOTO -> "照片已添加"
                    MediaType.VIDEO -> "视频已添加"
                    MediaType.AUDIO -> "音频已添加"
                }
            )
        } catch (_: Exception) {
            MediaFileHelper.deleteCaptureUriString(appContext, captured.uri)
            messageEvent.trySend("保存失败，请重试")
        }
    }
}
```

Import `MediaType` if not already imported in `HomeViewModel`.

Do **not** call `refresh()` here. Room Flow already updates `rawMediaItems`; manual refresh is redundant and can race with import progress UI.

- [ ] **Step 6: Build**

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
cd /c/AI/giuhub/拾光
./gradlew.bat :app:compileDebugKotlin
```

Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 7: Commit**

```bash
git add \
  app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt \
  app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt \
  app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt
git commit -m "$(cat <<'EOF'
fix: 清理拍照录像取消与上传失败产生的残留文件

取消捕获、准备失败、入库失败时删除内部捕获文件，并给出成功提示。
EOF
)"
```

---

### Task 3: Player lifecycle + fullscreen residual fixes

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/preview/MediaPreviewScreen.kt`
- Already present (do not re-add): `app/src/main/AndroidManifest.xml` `android:configChanges="orientation|screenSize"`

- [ ] **Step 1: Prevent double ExoPlayer release**

In `MediaPlayerBox`, current observer handles `ON_DESTROY` by releasing the player, and `onDispose` also releases. Replace with a single-release path:

```kotlin
DisposableEffect(lifecycleOwner, player) {
    var resumeAfterLifecyclePause = false
    var released = false
    fun releaseOnce() {
        if (released) return
        released = true
        playerViewRef[0]?.let { view ->
            unbindPlayerControls(view, player)
            view.player = null
            playerViewRef[0] = null
        }
        try {
            player.pause()
            player.clearMediaItems()
            player.release()
        } catch (_: Exception) {
        }
    }

    val observer = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_PAUSE -> {
                resumeAfterLifecyclePause = player.isPlaying || player.playWhenReady
                // 用户已手动暂停时不要在回前台自动播放
                if (!player.isPlaying && !player.playWhenReady) {
                    resumeAfterLifecyclePause = false
                }
                player.pause()
            }
            Lifecycle.Event.ON_RESUME -> {
                if (resumeAfterLifecyclePause && !released) {
                    player.play()
                    resumeAfterLifecyclePause = false
                }
            }
            Lifecycle.Event.ON_DESTROY -> releaseOnce()
            else -> Unit
        }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
        lifecycleOwner.lifecycle.removeObserver(observer)
        releaseOnce()
    }
}
```

Notes:
- Prefer `player.isPlaying || player.playWhenReady` only when the pause was system-driven. The second check above ensures pure user pause stays paused after resume.
- Remove the old `ON_STOP -> Unit` only branch if unused.

- [ ] **Step 2: Make leave-fullscreen restoration explicit and idempotent**

Keep `LaunchedEffect(activity, isFullscreen)` for enter/exit, but extract a small helper in the same file to avoid drift between leave paths:

```kotlin
private fun applyFullscreenChrome(
    activity: Activity?,
    insetsController: WindowInsetsControllerCompat?,
    fullscreen: Boolean
) {
    if (activity == null) return
    if (fullscreen) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        insetsController?.hide(WindowInsetsCompat.Type.systemBars())
        insetsController?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    } else {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        insetsController?.show(WindowInsetsCompat.Type.systemBars())
    }
}
```

Then:

```kotlin
LaunchedEffect(activity, isFullscreen) {
    applyFullscreenChrome(activity, insetsController, isFullscreen)
}

DisposableEffect(activity, view) {
    onDispose {
        applyFullscreenChrome(activity, insetsController, fullscreen = false)
    }
}
```

Also ensure BackHandler and page-change paths only set `isFullscreen = false` and rely on the LaunchedEffect for chrome restoration (already true; do not also force orientation inline).

- [ ] **Step 3: Avoid forced autoplay resume after user pause (controller sync)**

In `bindPlayerControls`, keep icon updates based on `player.isPlaying || player.playWhenReady`, but when bottom play/pause is clicked:

```kotlin
playPauseBtn?.setOnClickListener {
    if (player.isPlaying) {
        player.pause()
        player.playWhenReady = false
    } else {
        player.play()
    }
    playerView.showController()
    updatePlayPauseIcons(playerView, player.isPlaying || player.playWhenReady)
}
```

This makes user pause durable across activity `ON_PAUSE/ON_RESUME`.

- [ ] **Step 4: Compile**

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
cd /c/AI/giuhub/拾光
./gradlew.bat :app:compileDebugKotlin
```

Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/ui/preview/MediaPreviewScreen.kt
git commit -m "$(cat <<'EOF'
fix: 加固媒体预览播放器释放与全屏恢复

避免 ExoPlayer 重复 release，用户暂停后回前台不再误续播。
EOF
)"
```

---

### Task 4: Upload → timeline reliability (no redundant refresh)

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt` (only if Task 2 success message not enough)
- Verify: `app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt` message snackbar collection
- Verify: `app/src/main/java/com/shiguang/baby/data/database/dao/MediaItemDao.kt` Flow query

- [ ] **Step 1: Confirm Room Flow invalidates on insert**

Open `MediaItemDao` and ensure:

```kotlin
@Query("SELECT * FROM media_items ORDER BY takenAt DESC")
fun getAllMediaItems(): Flow<List<MediaItemEntity>>
```

(or equivalent). Room must observe the table. If query exists as Flow, insert already invalidates collectors. No manual `refresh()` after `addCapturedMedia`.

- [ ] **Step 2: Confirm HomeScreen shows `messageEvent`**

Search `HomeScreen.kt` for `messageEvent` / `LaunchedEffect` / Snackbar host. If messages from `viewModel.messageEvent` are already collected into a Snackbar, Task 2 success/failure strings will surface automatically.

If not collected, add a small collector near other Home effects:

```kotlin
val snackbarHostState = remember { SnackbarHostState() }
LaunchedEffect(Unit) {
    for (msg in viewModel.messageEvent) {
        snackbarHostState.showSnackbar(msg)
    }
}
```

and attach `snackbarHost = { SnackbarHost(snackbarHostState) }` to the Scaffold if missing.

Only implement this if the collector is truly absent; do not duplicate hosts.

- [ ] **Step 3: Batch import already cleans failed copies**

Confirm `importBatch` still does:

```kotlin
MediaFileHelper.deleteInternalUri(appContext, prepared.media.uri)
```

on insert exception. No change needed if present (current code already does this).

- [ ] **Step 4: Optional defensive rawMediaItems bump after single insert**

Only if device testing shows Flow lag after single capture (rare), after successful `insertCaptured` add:

```kotlin
// Room Flow is source of truth; do not assign rawMediaItems manually unless Flow fails on device.
```

Do **not** implement a manual list prepend unless Flow is proven broken. Prefer fixing DAO/Flow over dual-write.

- [ ] **Step 5: Build**

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
cd /c/AI/giuhub/拾光
./gradlew.bat :app:assembleDebug
```

Expected: `BUILD SUCCESSFUL` and APK at `app/build/outputs/apk/debug/app-debug.apk`.

- [ ] **Step 6: Commit only if HomeScreen snackbar wiring changed**

```bash
git add app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt
git commit -m "$(cat <<'EOF'
fix: 确保上传结果通过首页 Snackbar 提示

单条媒体保存成功/失败消息可被用户看到。
EOF
)"
```

Skip this commit if no file changed.

---

### Task 5: End-to-end verification on emulator/device

**Files:**
- None (manual verification)

- [ ] **Step 1: Install latest debug APK**

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
cd /c/AI/giuhub/拾光
./gradlew.bat assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.shiguang.baby/.MainActivity
```

- [ ] **Step 2: Temp-file cancel checks**

1. Tap ➕ → 拍照 → 进入相机后按返回取消。
2. Tap ➕ → 录制视频 → 取消。
3. Run:

```bash
adb shell run-as com.shiguang.baby ls -R files/Pictures files/Movies files/Music 2>/dev/null
```

Expected: no new orphan `IMG_*/VID_*` files from cancelled captures. Successful captures may remain because they are the final stored files.

- [ ] **Step 3: Upload refresh checks**

1. Set baby info if needed.
2. Capture one photo successfully.
3. Expect: snackbar “照片已添加”, timeline shows the new card without pull-to-refresh.
4. Import multiple gallery photos; progress UI completes; cards appear; summary snackbar shows.

- [ ] **Step 4: Player lifecycle / fullscreen checks**

1. Open a video preview.
2. Play, press Home (app background), return: playback resumes.
3. Play, user taps pause, press Home, return: stays paused.
4. Enter fullscreen: landscape + system bars hidden.
5. Back once: exit fullscreen to portrait, bars restored, still on preview.
6. Back again: leave preview to home, portrait + bars restored.
7. While fullscreen, swipe/page change if multi-item: exits fullscreen and does not leave landscape stuck.
8. Rapid enter/exit fullscreen several times: no stuck landscape, no crash.

- [ ] **Step 5: Share still works after FileProvider narrow**

From share timeline / poster flow, generate long image and share once. Expected: share sheet opens; no FileProvider `IllegalArgumentException` in logcat.

```bash
adb logcat -d | rg -i "FileProvider|IllegalArgumentException|ExoPlayer|Fatal" | tail -40
```

Expected: no new fatal stack traces related to these changes.

- [ ] **Step 6: Final commit only if verification fixes were needed**

If verification forced small fixes, commit them with a focused message. Otherwise stop with clean tree.

```bash
git status -sb
```

Expected: clean working tree, or only unrelated local files.

---

## Self-Review

1. **Spec coverage**
   - Item 1 temp-file + permission/FileProvider: Tasks 1–2, verified in Task 5.
   - Item 2 player lifecycle + fullscreen: Task 3, verified in Task 5.
   - Item 3 upload timeline refresh reliability: Tasks 2 + 4 (Flow + messages + failure cleanup), verified in Task 5.

2. **Placeholder scan**
   - No TBD/TODO steps.
   - Concrete file paths, code, commands, and expected results included.

3. **Type/name consistency**
   - Helpers: `deleteCaptureUri`, `deleteCaptureUriString`, `applyFullscreenChrome`.
   - Upload path remains `CapturedMedia` → `addCapturedMedia` → `insertCaptured` → Room Flow.
   - FileProvider cache name becomes `share` with legacy `"cache"` resolve compatibility.

4. **Out of scope (intentionally not in this plan)**
   - Kotlin/AGP unit-test classpath repair.
   - R8/minify release hardening.
   - Timeline pinch zoom / month jump / multi-baby / cloud sync.
   - Full security-report re-audit beyond FileProvider cache root.

---

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-07-23-commercial-p0-tempfile-player-refresh.md`.

Two execution options:

1. **Subagent-Driven (recommended)** — fresh subagent per task, review between tasks
2. **Inline Execution** — execute tasks in this session with checkpoints

Which approach?
