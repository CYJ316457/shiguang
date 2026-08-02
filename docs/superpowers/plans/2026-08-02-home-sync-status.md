# 首页同步状态 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在首页顶部栏展示可点击、带动效的百度网盘同步状态，并在同步成功或失败时仅提示用户一次。

**Architecture:** `SyncCoordinator` 继续拥有同步进度，并通过独立的一次性结果通知器发布终结事件。纯 Kotlin 映射将领域进度转换为首页展示状态；`HomeViewModel` 订阅两条流并将其保存到 `HomeUiState`，顶部栏仅渲染状态及触发导航。成功和失败弹窗由首页状态驱动，关闭后由 ViewModel 清除。

**Tech Stack:** Kotlin、Kotlin Coroutines Flow、Android ViewModel、Jetpack Compose Material3、Android drawable PNG。

---

## 文件结构

- 修改：`app/src/main/java/com/shiguang/baby/domain/sync/SyncModels.kt`
  - 增加同步结果事件与首页状态映射所需的纯 Kotlin 模型。
- 新建：`app/src/main/java/com/shiguang/baby/domain/sync/SyncHomePresentation.kt`
  - 将 `SyncProgress` 和同步结果事件映射为首页可显示的文案、动效类型及弹窗数据。
- 新建：`app/src/main/java/com/shiguang/baby/data/sync/SyncResultNotifier.kt`
  - 只负责向订阅者发布一次性成功或失败事件。
- 修改：`app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt`
  - 对外暴露结果事件流，并在每次同步终结时发布一次事件。
- 新建：`app/src/test/java/com/shiguang/baby/domain/sync/SyncHomePresentationTest.kt`
  - 验证进度映射、结果弹窗和一次性事件的纯 Kotlin 行为。
- 新建：`app/src/test/java/com/shiguang/baby/data/sync/SyncResultNotifierTest.kt`
  - 验证成功与失败各只产生一个结果事件。
- 修改：`app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt`
  - 订阅同步进度与结果事件，将状态暴露给首页并提供弹窗消耗方法。
- 修改：`app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt`
  - 将同步状态传给顶部栏，并显示成功或失败弹窗。
- 修改：`app/src/main/java/com/shiguang/baby/ui/navigation/AppNavigation.kt`
  - 为首页注入进入既有百度同步路由的回调。
- 修改：`app/src/main/java/com/shiguang/baby/ui/components/ActionIcons.kt`
  - 注册同步图标资源。
- 新建：`app/src/main/res/drawable/ic_action_sync.png`
  - 手绘贴纸风格的同步图标。
- 新建：`app/src/main/java/com/shiguang/baby/ui/components/SyncStatusAction.kt`
  - 渲染可访问、带旋转或呼吸动效的同步状态入口。
- 修改：`app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt`
  - 在右侧工具区接收并显示同步状态入口。

### Task 1: 定义并测试首页同步展示映射

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/domain/sync/SyncModels.kt`
- Create: `app/src/main/java/com/shiguang/baby/domain/sync/SyncHomePresentation.kt`
- Test: `app/src/test/java/com/shiguang/baby/domain/sync/SyncHomePresentationTest.kt`

- [ ] **Step 1: 编写失败的进度映射测试**

```kotlin
package com.shiguang.baby.domain.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SyncHomePresentationTest {
    @Test
    fun activeProgress_mapsToVisibleHomeIndicator() {
        assertEquals(
            HomeSyncIndicator("上传 2/8", SyncIndicatorMotion.ROTATE),
            SyncProgress.Uploading(current = 2, total = 8).toHomeSyncIndicator()
        )
        assertEquals(
            HomeSyncIndicator("正在比对", SyncIndicatorMotion.BREATHE),
            SyncProgress.Comparing.toHomeSyncIndicator()
        )
    }

    @Test
    fun terminalProgress_hidesHomeIndicator() {
        assertNull(SyncProgress.Idle.toHomeSyncIndicator())
        assertNull(
            SyncProgress.Completed(1, 0, 0, "同步完成：上传 1，下载 0")
                .toHomeSyncIndicator()
        )
        assertNull(SyncProgress.Failed("网络不可用").toHomeSyncIndicator())
    }

    @Test
    fun syncResultEvent_mapsToExpectedHomeDialog() {
        assertEquals(
            HomeSyncDialog.Success("同步完成：上传 1，下载 0"),
            SyncResultEvent.Completed("同步完成：上传 1，下载 0").toHomeSyncDialog()
        )
        assertEquals(
            HomeSyncDialog.Failure("网络不可用"),
            SyncResultEvent.Failed("网络不可用").toHomeSyncDialog()
        )
    }
}
```

- [ ] **Step 2: 运行测试，确认因生产类型尚不存在而失败**

Run:

```powershell
.\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.domain.sync.SyncHomePresentationTest
```

Expected: 测试编译失败，错误明确指出 `HomeSyncIndicator`、`SyncIndicatorMotion`、`SyncResultEvent` 或映射函数尚未定义。

- [ ] **Step 3: 实现最小的纯 Kotlin 展示模型与映射**

在 `SyncModels.kt` 的 `SyncProgress` 后增加：

```kotlin
sealed class SyncResultEvent {
    data class Completed(val message: String) : SyncResultEvent()
    data class Failed(val message: String) : SyncResultEvent()
}
```

创建 `SyncHomePresentation.kt`：

```kotlin
package com.shiguang.baby.domain.sync

enum class SyncIndicatorMotion { ROTATE, BREATHE }

data class HomeSyncIndicator(
    val label: String,
    val motion: SyncIndicatorMotion
)

sealed class HomeSyncDialog {
    data class Success(val message: String) : HomeSyncDialog()
    data class Failure(val message: String) : HomeSyncDialog()
}

fun SyncProgress.toHomeSyncIndicator(): HomeSyncIndicator? = when (this) {
    SyncProgress.LoggingIn -> HomeSyncIndicator("登录中", SyncIndicatorMotion.BREATHE)
    SyncProgress.Comparing -> HomeSyncIndicator("正在比对", SyncIndicatorMotion.BREATHE)
    is SyncProgress.Uploading -> HomeSyncIndicator("上传 $current/$total", SyncIndicatorMotion.ROTATE)
    is SyncProgress.Downloading -> HomeSyncIndicator("下载 $current/$total", SyncIndicatorMotion.ROTATE)
    SyncProgress.WritingMeta -> HomeSyncIndicator("正在保存", SyncIndicatorMotion.BREATHE)
    SyncProgress.Idle, is SyncProgress.Completed, is SyncProgress.Failed -> null
}

fun SyncResultEvent.toHomeSyncDialog(): HomeSyncDialog = when (this) {
    is SyncResultEvent.Completed -> HomeSyncDialog.Success(message)
    is SyncResultEvent.Failed -> HomeSyncDialog.Failure(message)
}
```

- [ ] **Step 4: 运行映射测试，确认通过**

Run:

```powershell
.\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.domain.sync.SyncHomePresentationTest
```

Expected: `SyncHomePresentationTest` 的 3 个测试通过；若既有 JUnit 类路径问题阻止执行，运行 `compileDebugUnitTestKotlin` 并确认退出码为 0。

- [ ] **Step 5: 提交纯 Kotlin 展示模型**

```powershell
git add -- app/src/main/java/com/shiguang/baby/domain/sync/SyncModels.kt app/src/main/java/com/shiguang/baby/domain/sync/SyncHomePresentation.kt app/src/test/java/com/shiguang/baby/domain/sync/SyncHomePresentationTest.kt
git commit -m "新增：首页同步状态展示模型"
```

### Task 2: 发布并测试一次性同步结果事件

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/data/sync/SyncResultNotifier.kt`
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt`
- Test: `app/src/test/java/com/shiguang/baby/data/sync/SyncResultNotifierTest.kt`

- [ ] **Step 1: 编写失败的一次性结果事件测试**

```kotlin
package com.shiguang.baby.data.sync

import com.shiguang.baby.domain.sync.SyncResultEvent
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncResultNotifierTest {
    @Test
    fun completedSync_publishesOneCompletedEvent() = runBlocking {
        val notifier = SyncResultNotifier()
        val received = async(start = CoroutineStart.UNDISPATCHED) { notifier.events.first() }

        notifier.publish(SyncResultEvent.Completed("同步完成：上传 1，下载 0"))

        assertEquals(SyncResultEvent.Completed("同步完成：上传 1，下载 0"), received.await())
    }

    @Test
    fun failedSync_publishesOneFailedEvent() = runBlocking {
        val notifier = SyncResultNotifier()
        val received = async(start = CoroutineStart.UNDISPATCHED) { notifier.events.first() }

        notifier.publish(SyncResultEvent.Failed("网络不可用"))

        assertEquals(SyncResultEvent.Failed("网络不可用"), received.await())
    }
}
```

- [ ] **Step 2: 运行测试，确认因通知器尚不存在而失败**

Run:

```powershell
.\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.data.sync.SyncResultNotifierTest
```

Expected: 测试编译失败，错误明确指出 `SyncResultNotifier` 未定义。

- [ ] **Step 3: 实现通知器并接入同步终结路径**

创建 `SyncResultNotifier.kt`：

```kotlin
package com.shiguang.baby.data.sync

import com.shiguang.baby.domain.sync.SyncResultEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

internal class SyncResultNotifier {
    private val _events = MutableSharedFlow<SyncResultEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<SyncResultEvent> = _events.asSharedFlow()

    fun publish(event: SyncResultEvent) {
        _events.tryEmit(event)
    }
}
```

在 `SyncCoordinator.kt` 中添加通知器和公开流，并用一个私有终结函数统一所有返回分支：

```kotlin
private val resultNotifier = SyncResultNotifier()
val resultEvents = resultNotifier.events

private fun finish(progress: SyncProgress): SyncProgress {
    _progress.value = progress
    when (progress) {
        is SyncProgress.Completed -> resultNotifier.publish(SyncResultEvent.Completed(progress.message))
        is SyncProgress.Failed -> resultNotifier.publish(SyncResultEvent.Failed(progress.message))
        else -> Unit
    }
    return progress
}
```

将 `sync()` 中所有 `Completed` 和 `Failed` 的 `_progress.value = ...; return ...` 改为 `return finish(...)`；活跃进度赋值保持原样，确保每次同步仅通过一个终结分支发布一次结果事件。

- [ ] **Step 4: 运行通知器和既有同步领域测试，确认通过**

Run:

```powershell
.\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.data.sync.SyncResultNotifierTest --tests com.shiguang.baby.domain.sync.SyncMergerTest
```

Expected: 两个测试类全部通过；若仍受既有测试运行时类路径问题影响，运行 `compileDebugUnitTestKotlin` 并记录完整错误。

- [ ] **Step 5: 提交通知器与协调器接入**

```powershell
git add -- app/src/main/java/com/shiguang/baby/data/sync/SyncResultNotifier.kt app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt app/src/test/java/com/shiguang/baby/data/sync/SyncResultNotifierTest.kt
git commit -m "新增：发布同步完成结果事件"
```

### Task 3: 在首页 ViewModel 保存同步入口与弹窗状态

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt`

- [ ] **Step 1: 扩展已存在的纯 Kotlin 展示测试**

在 `SyncHomePresentationTest.kt` 追加活跃状态覆盖，确保登录、下载和保存阶段均具有固定文案和动效类型：

```kotlin
@Test
fun everyActivePhase_hasExpectedLabelAndMotion() {
    assertEquals(HomeSyncIndicator("登录中", SyncIndicatorMotion.BREATHE), SyncProgress.LoggingIn.toHomeSyncIndicator())
    assertEquals(HomeSyncIndicator("下载 1/3", SyncIndicatorMotion.ROTATE), SyncProgress.Downloading(1, 3).toHomeSyncIndicator())
    assertEquals(HomeSyncIndicator("正在保存", SyncIndicatorMotion.BREATHE), SyncProgress.WritingMeta.toHomeSyncIndicator())
}
```

- [ ] **Step 2: 运行展示测试，确认 ViewModel 将复用的映射正确**

Run:

```powershell
.\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.domain.sync.SyncHomePresentationTest
```

Expected: 新增断言通过，证明 ViewModel 将复用的展示映射正确；若测试运行器无法发现类，运行 `compileDebugUnitTestKotlin`。

- [ ] **Step 3: 将同步流收集到 `HomeUiState`**

在 `HomeViewModel.kt` 添加 `SyncCoordinator` 构造参数，并在 `HomeUiState` 追加：

```kotlin
val syncIndicator: HomeSyncIndicator? = null,
val syncDialog: HomeSyncDialog? = null
```

在 `init` 中增加两个协程：

```kotlin
viewModelScope.launch {
    syncCoordinator.progress.collect { progress ->
        _uiState.update { it.copy(syncIndicator = progress.toHomeSyncIndicator()) }
    }
}
viewModelScope.launch {
    syncCoordinator.resultEvents.collect { event ->
        _uiState.update { it.copy(syncDialog = event.toHomeSyncDialog()) }
    }
}
```

并加入：

```kotlin
fun consumeSyncDialog() {
    _uiState.update { it.copy(syncDialog = null) }
}
```

在 `Factory.create` 中传入 `app.syncCoordinator`。保留现有导入、时间轴、刷新和消息通道行为不变。

- [ ] **Step 4: 编译生产与测试 Kotlin 源**

Run:

```powershell
.\gradlew.bat compileDebugKotlin compileDebugUnitTestKotlin
```

Expected: 两个任务退出码均为 0；编译器不会报告 `HomeSyncIndicator`、`HomeSyncDialog`、`SyncCoordinator` 或 Flow 收集相关错误。

- [ ] **Step 5: 提交首页状态接入**

```powershell
git add -- app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt app/src/test/java/com/shiguang/baby/domain/sync/SyncHomePresentationTest.kt
git commit -m "新增：首页订阅同步状态"
```

### Task 4: 创建手绘同步图标与带动效的顶部栏入口

**Files:**
- Create: `app/src/main/res/drawable/ic_action_sync.png`
- Modify: `app/src/main/java/com/shiguang/baby/ui/components/ActionIcons.kt`
- Create: `app/src/main/java/com/shiguang/baby/ui/components/SyncStatusAction.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt`

- [ ] **Step 1: 生成同步图标资源**

生成 `ic_action_sync.png`，尺寸为 `96x96` 像素、透明背景。图像提示词：

```text
Android app action icon, transparent background, cute hand-drawn sticker style. A pale sky-blue fluffy cloud in the center, surrounded by two warm-pink circular sync arrows. Rounded proportions, thick soft irregular dark-pink outline, tiny cream highlight, one subtle pastel yellow sparkle, no text, no emoji, no square background, clean readable at 28dp, matches a modern baby growth album app.
```

将导出的 PNG 放入 `app/src/main/res/drawable/ic_action_sync.png`，检查透明边缘没有白色画布，并在浅色顶部栏上清晰可辨。

- [ ] **Step 2: 注册资源并创建同步状态入口组件**

在 `ActionIcons.kt` 添加：

```kotlin
@DrawableRes val sync = R.drawable.ic_action_sync
```

创建 `SyncStatusAction.kt`：

```kotlin
package com.shiguang.baby.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.shiguang.baby.domain.sync.HomeSyncIndicator
import com.shiguang.baby.domain.sync.SyncIndicatorMotion
import com.shiguang.baby.R

@Composable
fun SyncStatusAction(status: HomeSyncIndicator, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "sync-status")
    val rotation = transition.animateFloat(
        initialValue = 0f,
        targetValue = if (status.motion == SyncIndicatorMotion.ROTATE) 360f else 0f,
        animationSpec = infiniteRepeatable(tween(2_400, easing = LinearEasing)),
        label = "sync-rotation"
    )
    val scale = transition.animateFloat(
        initialValue = 1f,
        targetValue = if (status.motion == SyncIndicatorMotion.BREATHE) 1.08f else 1f,
        animationSpec = infiniteRepeatable(tween(900), repeatMode = androidx.compose.animation.core.RepeatMode.Reverse),
        label = "sync-scale"
    )

    Row(
        modifier = Modifier
            .semantics {
                contentDescription = "同步状态：${status.label}"
                role = Role.Button
            }
            .clickable(onClick = onClick)
            .sizeIn(minHeight = 44.dp)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(R.drawable.ic_action_sync),
            contentDescription = null,
            modifier = Modifier.size(30.dp).rotate(rotation.value).scale(scale.value)
        )
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp)
        )
    }
}
```

- [ ] **Step 3: 在顶部栏显示入口并保持多选状态可见**

给 `ShiGuangTopBar` 增加：

```kotlin
syncIndicator: HomeSyncIndicator? = null,
onSyncClick: (() -> Unit)? = null,
```

在 `actions` 的多选和普通分支最前面加入：

```kotlin
if (syncIndicator != null && onSyncClick != null) {
    SyncStatusAction(status = syncIndicator, onClick = onSyncClick)
}
```

普通模式下该入口必须出现在“更多操作” `IconButton` 之前；多选模式下必须出现在“全选”之前。不要在同步未激活时保留空白占位，也不要改变添加、更多、全选和删除的回调逻辑。

- [ ] **Step 4: 编译 Compose 代码并检查资源引用**

Run:

```powershell
.\gradlew.bat assembleDebug
```

Expected: `assembleDebug` 退出码为 0，aapt2 能解析 `ic_action_sync.png`，Compose 编译器不会报告动画、语义或图标资源错误。

- [ ] **Step 5: 提交顶部栏同步入口**

```powershell
git add -- app/src/main/res/drawable/ic_action_sync.png app/src/main/java/com/shiguang/baby/ui/components/ActionIcons.kt app/src/main/java/com/shiguang/baby/ui/components/SyncStatusAction.kt app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt
git commit -m "新增：首页顶部同步状态入口"
```

### Task 5: 连接首页导航并显示同步结果弹窗

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/navigation/AppNavigation.kt`

- [ ] **Step 1: 将进入同步页的回调传入首页**

在 `HomeScreen` 参数中增加：

```kotlin
onOpenBaiduSync: () -> Unit = {},
```

并在 `AppNavigation.kt` 的 `HomeScreen` 调用中增加：

```kotlin
onOpenBaiduSync = { navController.navigate(Routes.BAIDU_SYNC) },
```

在首页 `ShiGuangTopBar` 调用中增加：

```kotlin
syncIndicator = uiState.syncIndicator,
onSyncClick = onOpenBaiduSync,
```

- [ ] **Step 2: 显示并消耗成功或失败弹窗**

在 `HomeScreen` 中、已有删除确认弹窗之前，加入：

```kotlin
when (val syncDialog = uiState.syncDialog) {
    is HomeSyncDialog.Success -> AlertDialog(
        onDismissRequest = viewModel::consumeSyncDialog,
        title = { Text("同步完成") },
        text = { Text(syncDialog.message) },
        confirmButton = {
            TextButton(onClick = viewModel::consumeSyncDialog) { Text("知道了") }
        }
    )
    is HomeSyncDialog.Failure -> AlertDialog(
        onDismissRequest = viewModel::consumeSyncDialog,
        title = { Text("同步失败") },
        text = { Text(syncDialog.message) },
        confirmButton = {
            TextButton(onClick = {
                viewModel.consumeSyncDialog()
                onOpenBaiduSync()
            }) { Text("查看同步") }
        },
        dismissButton = {
            TextButton(onClick = viewModel::consumeSyncDialog) { Text("知道了") }
        }
    )
    null -> Unit
}
```

增加 `HomeSyncDialog` 导入。弹窗显示不依赖同步入口存在，因此终结进度将入口隐藏后仍可提示用户。

- [ ] **Step 3: 编译并安装 debug APK**

Run:

```powershell
.\gradlew.bat assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Expected: 构建和安装均成功。若没有已连接设备，记录 `adb` 无设备错误，但 `assembleDebug` 必须成功。

- [ ] **Step 4: 手动验证完整流程**

1. 在设置中打开“百度网盘同步”，启动一次包含上传或下载的同步。
2. 同步尚未结束时返回首页：顶部栏显示粉蓝手绘同步入口和正确文案；上传或下载时箭头旋转，比对或保存时图标呼吸。
3. 点击入口：进入既有“百度网盘同步”页，并继续显示同一同步进度。
4. 同步成功：首页入口立即隐藏，出现一次“同步完成”弹窗；关闭后不因旋转屏幕或再次进入首页重复出现。
5. 断网或使用失效登录触发失败：首页入口隐藏，出现“同步失败”弹窗；“查看同步”进入同步页，“知道了”仅关闭弹窗。
6. 同步期间进入多选：同步入口仍可见，且全选与删除保持可用。

- [ ] **Step 5: 提交首页交互与导航**

```powershell
git add -- app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt app/src/main/java/com/shiguang/baby/ui/navigation/AppNavigation.kt
git commit -m "新增：首页同步结果提示"
```

### Task 6: 最终回归验证

**Files:**
- Verify only: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt`
- Verify only: `app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt`
- Verify only: `app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt`
- Verify only: `app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt`

- [ ] **Step 1: 执行所有百度和首页新增单元测试**

Run:

```powershell
.\gradlew.bat testDebugUnitTest --tests 'com.shiguang.baby.domain.sync.*' --tests 'com.shiguang.baby.data.sync.SyncResultNotifierTest'
```

Expected: 所有指定测试通过；若已知 Kotlin 2.0.21 与 AGP 8.7.3 的测试类路径问题再次阻止运行，保存完整错误并继续执行下一步的测试代码编译。

- [ ] **Step 2: 验证测试代码和 debug APK 编译**

Run:

```powershell
.\gradlew.bat compileDebugUnitTestKotlin assembleDebug
```

Expected: 两个任务退出码均为 0，最终 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

- [ ] **Step 3: 检查工作区与提交历史**

Run:

```powershell
git status --short
git log -4 --oneline
```

Expected: 工作区没有未预期文件；最近 4 个提交分别覆盖展示模型、结果事件、首页订阅和 UI 交互。
