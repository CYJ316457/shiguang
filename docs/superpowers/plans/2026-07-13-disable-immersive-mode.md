# Disable Immersive Mode Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the Android status bar and navigation bar permanently visible while the app is open, with colors and icon contrast matching the active Compose theme.

**Architecture:** `MainActivity` will stop opting into edge-to-edge rendering and stop issuing status-bar hiding commands, returning layout ownership of system-bar insets to the standard Android window. `ShiGuangTheme` remains the single owner of system-bar appearance and will configure both bars in its existing `SideEffect`.

**Tech Stack:** Kotlin, AndroidX Activity, AndroidX Core `WindowCompat`, Jetpack Compose, Material3.

---

## File Structure

- Modify: `app/src/main/java/com/shiguang/baby/MainActivity.kt` — remove all immersive-mode setup while preserving OAuth intent handling and Compose content setup.
- Modify: `app/src/main/java/com/shiguang/baby/ui/theme/Theme.kt` — make both visible system bars use the active color-scheme background and correct light/dark icon contrast.
- No test files — this is activity/window integration behavior that cannot be covered by the existing pure Kotlin unit-test setup. Verify using a debug build and an Android device or emulator.

### Task 1: Restore Standard Activity Window Behavior

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/MainActivity.kt:3-37`
- Test: Manual device/emulator verification in Task 3

- [ ] **Step 1: Remove immersive-mode-only imports**

In `app/src/main/java/com/shiguang/baby/MainActivity.kt`, replace the import block with:

```kotlin
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.shiguang.baby.ui.navigation.AppNavigation
import com.shiguang.baby.ui.theme.ShiGuangTheme
```

- [ ] **Step 2: Remove edge-to-edge and initial status-bar hiding**

In `MainActivity.onCreate`, retain intent handling and `setContent`, but remove both `enableEdgeToEdge()` and `hideStatusBar()`. The method body must be:

```kotlin
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    handleOAuthIntent(intent)
    setContent {
        ShiGuangTheme {
            AppNavigation()
        }
    }
}
```

- [ ] **Step 3: Remove focus-based hiding and its helper**

Delete the entire following implementation from `MainActivity`:

```kotlin
override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) hideStatusBar()
}

private fun hideStatusBar() {
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller.hide(WindowInsetsCompat.Type.statusBars())
}
```

Keep `onNewIntent` and `handleOAuthIntent` unchanged.

- [ ] **Step 4: Build the debug APK**

Run:

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
./gradlew.bat assembleDebug
```

Expected: Gradle ends with `BUILD SUCCESSFUL` and writes `app/build/outputs/apk/debug/app-debug.apk`.

- [ ] **Step 5: Commit the activity behavior change**

This workspace currently has no Git repository. If it is initialized before implementation, run:

```bash
git add app/src/main/java/com/shiguang/baby/MainActivity.kt
git commit -m "fix: disable immersive system bars"
```

Otherwise, record that the commit was skipped because no `.git` directory exists.

### Task 2: Theme the Visible Status and Navigation Bars

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/theme/Theme.kt:51-55`
- Test: Manual device/emulator verification in Task 3

- [ ] **Step 1: Extend the theme side effect to style the navigation bar**

Replace the `SideEffect` block inside `ShiGuangTheme` with:

```kotlin
SideEffect {
    val window = (view.context as Activity).window
    window.statusBarColor = colorScheme.background.toArgb()
    window.navigationBarColor = colorScheme.background.toArgb()
    val controller = WindowCompat.getInsetsController(window, view)
    controller.isAppearanceLightStatusBars = !darkTheme
    controller.isAppearanceLightNavigationBars = !darkTheme
}
```

This uses the active background for both bars and requests dark icons in light theme and light icons in dark theme.

- [ ] **Step 2: Build the debug APK after the theme change**

Run:

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
./gradlew.bat assembleDebug
```

Expected: Gradle ends with `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit the system-bar appearance change**

If Git is available, run:

```bash
git add app/src/main/java/com/shiguang/baby/ui/theme/Theme.kt
git commit -m "fix: theme visible navigation bar"
```

Otherwise, record that the commit was skipped because no `.git` directory exists.

### Task 3: Verify Standard System Bars on Device or Emulator

**Files:**
- Test: `app/src/main/java/com/shiguang/baby/MainActivity.kt`
- Test: `app/src/main/java/com/shiguang/baby/ui/theme/Theme.kt`

- [ ] **Step 1: Install and launch the freshly built debug APK**

Run:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.shiguang.baby/.MainActivity
```

Expected: `adb install` reports `Success`, and Android opens the app home screen.

- [ ] **Step 2: Check the home screen system bars**

On the app home screen, verify all of the following:

- The Android status bar is visible at the top.
- The Android system navigation bar or gesture area is visible at the bottom.
- App content begins below the status bar and ends above the navigation bar; no timeline or top app bar content is obscured.
- Both system bars use the active theme background and their icons retain legible contrast.

- [ ] **Step 3: Check another navigation route**

Open Settings from the home screen, then return to the home screen. Confirm the same four conditions in Step 2 on Settings and again on Home.

- [ ] **Step 4: Check foreground restoration**

Send the app to the background, then reopen it using the Android launcher or recents screen. Confirm the status bar and navigation bar are still visible without requiring a swipe gesture.

- [ ] **Step 5: Record verification results**

Record the build result, Android device/emulator identifier, and pass/fail result for each check in the implementation summary. If any condition fails, capture a screenshot and report which screen and condition failed.

## Plan Self-Review

- **Spec coverage:** Task 1 removes edge-to-edge and status-bar hiding; Task 2 applies active-theme styling to both visible system bars; Task 3 verifies home, settings, and foreground restoration. Data, navigation logic, screen layouts, and media behavior remain untouched.
- **Placeholder scan:** No incomplete implementation steps, undefined APIs, or vague test actions remain.
- **Type consistency:** The plan uses existing AndroidX APIs: `WindowCompat.getInsetsController`, `isAppearanceLightStatusBars`, and `isAppearanceLightNavigationBars`.
