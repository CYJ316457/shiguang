# 4×2 成长卡桌面小组件实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (\`- [ ]\`) syntax for tracking.

**Goal:** 为「拾光」增加一个固定 4×2 的 Android RemoteViews 桌面小组件，展示宝宝头像、姓名、当前年龄和最近一条媒体，并在资料或媒体变化后主动刷新。

**Architecture:** GrowthWidgetProvider 负责 App Widget 生命周期和异步刷新；WidgetSnapshotBuilder 从现有 Repository 生成轻量快照；WidgetRemoteViewsRenderer 在应用进程内解析头像和媒体并写入 RemoteViews。Repository 通过可选回调通知 Widget，保持首页 Compose 和现有数据库结构不变。

**Tech Stack:** Kotlin 2.0.21、Android AppWidget、RemoteViews、Room 2.6.1、BitmapFactory、JUnit 5 Kotlin Test。

---

## 文件职责地图

### 新增

- app/src/main/java/com/shiguang/baby/widget/WidgetSnapshot.kt：WidgetState、WidgetSnapshot、WidgetLatestMedia。
- app/src/main/java/com/shiguang/baby/widget/WidgetSnapshotBuilder.kt：读取资料和最近媒体，计算年龄和三种状态。
- app/src/main/java/com/shiguang/baby/widget/WidgetRemoteViewsRenderer.kt：RemoteViews 渲染、图片降采样、占位图标和点击 PendingIntent。
- app/src/main/java/com/shiguang/baby/widget/GrowthWidgetProvider.kt：系统生命周期、显式刷新广播和 goAsync 后台任务。
- app/src/main/java/com/shiguang/baby/widget/WidgetRefreshScheduler.kt：发送显式刷新广播。
- app/src/main/res/layout/widget_growth.xml：固定 4×2 卡片布局。
- app/src/main/res/xml/widget_growth_info.xml：尺寸、更新周期和初始布局。
- app/src/main/res/drawable/widget_growth_background.xml：卡片背景。
- app/src/main/res/drawable/widget_growth_media_background.xml：媒体区域背景。
- app/src/test/java/com/shiguang/baby/widget/WidgetSnapshotBuilderTest.kt：纯 Kotlin 快照测试。

### 修改

- app/src/main/java/com/shiguang/baby/data/database/dao/MediaItemDao.kt：增加最近媒体查询。
- app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt：暴露最近媒体，并在展示数据写入后回调。
- app/src/main/java/com/shiguang/baby/data/repository/BabyRepository.kt：在资料保存和同步写入后回调。
- app/src/main/java/com/shiguang/baby/ShiGuangApp.kt：向两个 Repository 注入统一刷新回调。
- app/src/main/AndroidManifest.xml：注册 Widget Receiver。
- app/src/main/res/values/strings.xml：增加 Widget 文案和描述。

### 保持不变

首页 Compose、导航路由、Room 表结构、媒体 URI 存储格式、FileProvider 配置均不改；不引入 Glance、配置页、播放控制、常驻服务或精确闹钟。

## Task 1：增加最近媒体读取接口

**Files**

- Modify: app/src/main/java/com/shiguang/baby/data/database/dao/MediaItemDao.kt
- Modify: app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt

- [ ] Step 1：在 MediaItemDao 中加入最近媒体查询。

~~~kotlin
@Query(
    """
    SELECT * FROM media_items
    ORDER BY taken_at DESC, id DESC
    LIMIT 1
    """
)
suspend fun getLatestMediaItemOnce(): MediaItemEntity?
~~~

- [ ] Step 2：在 MediaRepository 中加入一次性 Domain 查询。

~~~kotlin
suspend fun getLatestMediaItemOnce(): MediaItem? {
    return mediaItemDao.getLatestMediaItemOnce()?.toDomain()
}
~~~

- [ ] Step 3：编译数据层。

Run:

~~~powershell
./gradlew.bat :app:compileDebugKotlin
~~~

Expected: BUILD SUCCESSFUL，Room KSP 不报告 DAO 查询错误。

- [ ] Step 4：提交。

~~~powershell
git add app/src/main/java/com/shiguang/baby/data/database/dao/MediaItemDao.kt app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt
git commit -m "功能：增加小组件最近媒体查询"
~~~

## Task 2：建立快照模型并写失败测试

**Files**

- Create: app/src/main/java/com/shiguang/baby/widget/WidgetSnapshot.kt
- Create: app/src/main/java/com/shiguang/baby/widget/WidgetSnapshotBuilder.kt
- Create: app/src/test/java/com/shiguang/baby/widget/WidgetSnapshotBuilderTest.kt

- [ ] Step 1：创建 WidgetSnapshot.kt。

~~~kotlin
package com.shiguang.baby.widget

import com.shiguang.baby.domain.model.MediaType

enum class WidgetState {
    CONFIGURED,
    NO_MEDIA,
    UNCONFIGURED
}

data class WidgetLatestMedia(
    val mediaType: MediaType,
    val uri: String,
    val thumbnailUri: String?,
    val takenAt: Long
)

data class WidgetSnapshot(
    val state: WidgetState,
    val babyName: String,
    val relativeAge: String,
    val todayLabel: String,
    val avatarUri: String?,
    val latestMedia: WidgetLatestMedia?
) {
    companion object {
        fun unconfigured(todayLabel: String) = WidgetSnapshot(
            state = WidgetState.UNCONFIGURED,
            babyName = "拾光",
            relativeAge = "",
            todayLabel = todayLabel,
            avatarUri = null,
            latestMedia = null
        )
    }
}
~~~

- [ ] Step 2：先写失败测试。测试只通过挂起函数注入数据，不创建 Android Context 或 Room。

~~~kotlin
package com.shiguang.baby.widget

import com.shiguang.baby.domain.model.BabyInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class WidgetSnapshotBuilderTest {
    private val birthDate = 1_704_067_200_000L
    private val now = 1_735_689_600_000L

    private fun builder(baby: BabyInfo?, media: MediaItem?) =
        WidgetSnapshotBuilder(
            loadBabyInfo = { baby },
            loadLatestMedia = { media },
            nowMillis = { now }
        )

    @Test
    fun missingBabyReturnsUnconfigured() {
        val result = runBlocking { builder(null, null).build() }
        assertEquals(WidgetState.UNCONFIGURED, result.state)
        assertEquals("拾光", result.babyName)
        assertNull(result.latestMedia)
    }

    @Test
    fun babyWithoutMediaReturnsNoMedia() {
        val baby = BabyInfo(
            name = "小满",
            birthDate = birthDate,
            avatarUri = "android.resource://com.shiguang.baby/drawable/avatar_preset_01"
        )
        val result = runBlocking { builder(baby, null).build() }
        assertEquals(WidgetState.NO_MEDIA, result.state)
        assertEquals("小满", result.babyName)
        assertEquals(baby.avatarUri, result.avatarUri)
        assertNull(result.latestMedia)
    }

    @Test
    fun mapsPhotoVideoAndAudioTypes() {
        fun item(type: MediaType) = MediaItem(
            id = 8,
            uri = "content://com.shiguang.baby.fileprovider/pictures/item",
            mediaType = type,
            takenAt = now,
            mimeType = "application/octet-stream"
        )

        val photo = runBlocking {
            builder(BabyInfo(birthDate = birthDate), item(MediaType.PHOTO)).build()
        }
        val video = runBlocking {
            builder(BabyInfo(birthDate = birthDate), item(MediaType.VIDEO)).build()
        }
        val audio = runBlocking {
            builder(BabyInfo(birthDate = birthDate), item(MediaType.AUDIO)).build()
        }

        assertEquals(MediaType.PHOTO, photo.latestMedia?.mediaType)
        assertEquals(MediaType.VIDEO, video.latestMedia?.mediaType)
        assertEquals(MediaType.AUDIO, audio.latestMedia?.mediaType)
    }
}
~~~

- [ ] Step 3：运行测试确认入口失败。

~~~powershell
./gradlew.bat :app:testDebugUnitTest --tests com.shiguang.baby.widget.WidgetSnapshotBuilderTest
~~~

Expected: FAIL，原因是 WidgetSnapshotBuilder 尚未实现。

## Task 3：实现纯 Kotlin 快照生成器

**Files**

- Modify: app/src/main/java/com/shiguang/baby/widget/WidgetSnapshotBuilder.kt
- Modify: app/src/test/java/com/shiguang/baby/widget/WidgetSnapshotBuilderTest.kt

- [ ] Step 1：实现 WidgetSnapshotBuilder.kt。

~~~kotlin
package com.shiguang.baby.widget

import com.shiguang.baby.domain.model.BabyInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.usecase.CalculateRelativeTimeUseCase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class WidgetSnapshotBuilder(
    private val loadBabyInfo: suspend () -> BabyInfo?,
    private val loadLatestMedia: suspend () -> MediaItem?,
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    suspend fun build(): WidgetSnapshot {
        val now = nowMillis()
        val todayLabel = DATE_FORMATTER.format(
            Instant.ofEpochMilli(now).atZone(ZONE_ID)
        )
        val baby = loadBabyInfo() ?: return WidgetSnapshot.unconfigured(todayLabel)
        val relativeAge = CalculateRelativeTimeUseCase
            .timelineAgeLines(
                CalculateRelativeTimeUseCase.generateRelativeDescription(
                    now,
                    baby.birthDate
                )
            )
            .joinToString(" · ")
        val latest = loadLatestMedia()?.let { item ->
            WidgetLatestMedia(
                mediaType = item.mediaType,
                uri = item.uri,
                thumbnailUri = item.thumbnailUri,
                takenAt = item.takenAt
            )
        }
        return WidgetSnapshot(
            state = if (latest == null) WidgetState.NO_MEDIA else WidgetState.CONFIGURED,
            babyName = baby.name.ifBlank { "我的宝宝" },
            relativeAge = relativeAge,
            todayLabel = todayLabel,
            avatarUri = baby.avatarUri?.takeIf { it.isNotBlank() },
            latestMedia = latest
        )
    }

    private companion object {
        val ZONE_ID: ZoneId = ZoneId.systemDefault()
        val DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
    }
}
~~~

- [ ] Step 2：补充边界测试。

~~~kotlin
@Test
fun blankNameAndBirthDayUseStableFallbacks() {
    val result = runBlocking {
        builder(BabyInfo(name = "", birthDate = now, avatarUri = ""), null).build()
    }
    assertEquals("我的宝宝", result.babyName)
    assertEquals("出生日", result.relativeAge)
    assertNull(result.avatarUri)
}
~~~

- [ ] Step 3：运行快照测试和测试源码编译。

~~~powershell
./gradlew.bat :app:testDebugUnitTest --tests com.shiguang.baby.widget.WidgetSnapshotBuilderTest
./gradlew.bat :app:compileDebugUnitTestKotlin
~~~

Expected: 快照测试通过，测试源码编译成功。若测试执行阶段触发项目已知的 Kotlin 2.0.21 + AGP 8.7.3 类路径问题，最终报告中明确区分“源码编译通过”和“测试运行受阻”。

- [ ] Step 4：提交。

~~~powershell
git add app/src/main/java/com/shiguang/baby/widget/WidgetSnapshot.kt app/src/main/java/com/shiguang/baby/widget/WidgetSnapshotBuilder.kt app/src/test/java/com/shiguang/baby/widget/WidgetSnapshotBuilderTest.kt
git commit -m "功能：增加成长卡小组件快照模型"
~~~

## Task 4：增加固定 4×2 Widget 资源

**Files**

- Create: app/src/main/res/layout/widget_growth.xml
- Create: app/src/main/res/xml/widget_growth_info.xml
- Create: app/src/main/res/drawable/widget_growth_background.xml
- Create: app/src/main/res/drawable/widget_growth_media_background.xml
- Modify: app/src/main/res/values/strings.xml

- [ ] Step 1：增加 strings.xml 文案。

~~~xml
<string name="widget_growth_label">拾光成长卡</string>
<string name="widget_unconfigured">请先在拾光中填写宝宝资料</string>
<string name="widget_no_media">记录第一个瞬间</string>
<string name="widget_media_content_description">最近一条媒体</string>
<string name="widget_avatar_content_description">宝宝头像</string>
<string name="widget_growth_description">展示宝宝姓名、年龄和最近记录的拾光成长卡</string>
~~~

- [ ] Step 2：增加背景 Drawable。

widget_growth_background.xml:

~~~xml
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android">
    <solid android:color="#FFFDFC" />
    <corners android:radius="20dp" />
    <stroke android:width="1dp" android:color="#FFE0E3" />
</shape>
~~~

widget_growth_media_background.xml:

~~~xml
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android">
    <solid android:color="#FFF2F3" />
    <corners android:radius="16dp" />
</shape>
~~~

- [ ] Step 3：创建 RemoteViews 布局。布局必须保留以下固定 ID，Renderer 只使用这些 ID：widget_root、widget_avatar、widget_content、widget_name、widget_age、widget_date、widget_unconfigured_text、widget_media_container、widget_media_image、widget_media_empty_text。

创建 app/src/main/res/layout/widget_growth.xml：

~~~xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/widget_root"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@drawable/widget_growth_background"
    android:gravity="center_vertical"
    android:orientation="horizontal"
    android:padding="16dp">
    <ImageView
        android:id="@+id/widget_avatar"
        android:layout_width="64dp"
        android:layout_height="64dp"
        android:contentDescription="@string/widget_avatar_content_description"
        android:scaleType="centerCrop"
        android:src="@drawable/avatar_preset_01" />
    <LinearLayout
        android:id="@+id/widget_content"
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_marginStart="12dp"
        android:layout_weight="1"
        android:orientation="vertical">
        <TextView
            android:id="@+id/widget_name"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:ellipsize="end"
            android:maxLines="1"
            android:textColor="#2B2527"
            android:textSize="18sp"
            android:textStyle="bold" />
        <TextView
            android:id="@+id/widget_age"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="4dp"
            android:ellipsize="end"
            android:maxLines="1"
            android:textColor="#4F4548"
            android:textSize="14sp" />
        <TextView
            android:id="@+id/widget_date"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="3dp"
            android:textColor="#9B888D"
            android:textSize="12sp" />
        <TextView
            android:id="@+id/widget_unconfigured_text"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="6dp"
            android:ellipsize="end"
            android:maxLines="2"
            android:textColor="#9B656D"
            android:textSize="13sp"
            android:visibility="gone" />
    </LinearLayout>
    <FrameLayout
        android:id="@+id/widget_media_container"
        android:layout_width="92dp"
        android:layout_height="78dp"
        android:layout_marginStart="10dp"
        android:background="@drawable/widget_growth_media_background">
        <ImageView
            android:id="@+id/widget_media_image"
            android:layout_width="match_parent"
            android:layout_height="match_parent"
            android:contentDescription="@string/widget_media_content_description"
            android:scaleType="centerCrop"
            android:src="@drawable/ic_media_photo" />
        <TextView
            android:id="@+id/widget_media_empty_text"
            android:layout_width="match_parent"
            android:layout_height="match_parent"
            android:gravity="center"
            android:padding="8dp"
            android:textColor="#A95764"
            android:textSize="12sp"
            android:visibility="gone" />
    </FrameLayout>
</LinearLayout>
~~~

- [ ] Step 4：创建 widget_growth_info.xml。

~~~xml
<?xml version="1.0" encoding="utf-8"?>
<appwidget-provider xmlns:android="http://schemas.android.com/apk/res/android"
    android:description="@string/widget_growth_description"
    android:initialLayout="@layout/widget_growth"
    android:minHeight="110dp"
    android:minWidth="250dp"
    android:resizeMode="none"
    android:targetCellHeight="2"
    android:targetCellWidth="4"
    android:updatePeriodMillis="1800000"
    android:widgetCategory="home_screen" />
~~~

- [ ] Step 5：构建资源。

~~~powershell
./gradlew.bat :app:assembleDebug
~~~

Expected: 资源链接成功，布局、字符串和 Drawable 引用均存在。

- [ ] Step 6：提交。

~~~powershell
git add app/src/main/res/layout/widget_growth.xml app/src/main/res/xml/widget_growth_info.xml app/src/main/res/drawable/widget_growth_background.xml app/src/main/res/drawable/widget_growth_media_background.xml app/src/main/res/values/strings.xml
git commit -m "界面：增加四乘二成长卡小组件资源"
~~~

## Task 5：实现 RemoteViews 渲染、图片读取和降级

**Files**

- Create: app/src/main/java/com/shiguang/baby/widget/WidgetRemoteViewsRenderer.kt

- [ ] Step 1：固定公开渲染接口和默认状态。

~~~kotlin
class WidgetRemoteViewsRenderer(private val context: Context) {
    fun render(snapshot: WidgetSnapshot): RemoteViews
}
~~~

render 的固定初始化内容：

~~~kotlin
val views = RemoteViews(context.packageName, R.layout.widget_growth)
views.setTextViewText(R.id.widget_name, snapshot.babyName)
views.setTextViewText(R.id.widget_age, snapshot.relativeAge)
views.setTextViewText(R.id.widget_date, snapshot.todayLabel)
views.setTextViewText(
    R.id.widget_unconfigured_text,
    context.getString(R.string.widget_unconfigured)
)
views.setTextViewText(
    R.id.widget_media_empty_text,
    context.getString(R.string.widget_no_media)
)
views.setImageViewResource(R.id.widget_media_image, R.drawable.ic_media_photo)
~~~

状态映射：

- CONFIGURED：显示 media_container 和 media_image，隐藏 media_empty_text、unconfigured_text。
- NO_MEDIA：显示 media_container 和 media_empty_text，隐藏 media_image、unconfigured_text。
- UNCONFIGURED：隐藏 media_container、age、date，显示 unconfigured_text，头像使用默认预设。

核心渲染分支必须显式重置每个状态的可见性，避免桌面宿主复用旧 RemoteViews：

~~~kotlin
when (snapshot.state) {
    WidgetState.CONFIGURED -> {
        views.setViewVisibility(R.id.widget_media_container, View.VISIBLE)
        views.setViewVisibility(R.id.widget_media_image, View.VISIBLE)
        views.setViewVisibility(R.id.widget_media_empty_text, View.GONE)
        views.setViewVisibility(R.id.widget_unconfigured_text, View.GONE)
        renderLatestMedia(views, snapshot.latestMedia)
    }
    WidgetState.NO_MEDIA -> {
        views.setViewVisibility(R.id.widget_media_container, View.VISIBLE)
        views.setViewVisibility(R.id.widget_media_image, View.GONE)
        views.setViewVisibility(R.id.widget_media_empty_text, View.VISIBLE)
        views.setViewVisibility(R.id.widget_unconfigured_text, View.GONE)
    }
    WidgetState.UNCONFIGURED -> {
        views.setViewVisibility(R.id.widget_media_container, View.GONE)
        views.setViewVisibility(R.id.widget_age, View.GONE)
        views.setViewVisibility(R.id.widget_date, View.GONE)
        views.setViewVisibility(R.id.widget_unconfigured_text, View.VISIBLE)
    }
}
~~~

- [ ] Step 2：实现头像读取。

处理顺序：

1. 空 URI 使用 avatar_preset_01。
2. android.resource:// 当前包名的 drawable/name 通过资源名称查找。
3. android.resource:// 当前包名的整数路径通过整数资源 ID 查找。
4. authority、资源 ID 或 Bitmap 解码失败时回退 avatar_preset_01。
5. 目标尺寸为 64dp 对应像素；用 BitmapFactory 解码后进行圆形裁剪，再调用 setImageViewBitmap(widget_avatar, bitmap)。

圆形裁剪必须使用抗锯齿 Paint、居中裁切矩阵和 Canvas clipPath；不得把原始大 Bitmap 直接写入 RemoteViews。

- [ ] Step 3：实现照片缩略图读取和占位图标。

先对 URI 调用 MediaFileHelper.readableUri(context, value)，再尝试 MediaFileHelper.resolveFile(context, uri)，文件不可用时使用 ContentResolver.openInputStream(uri)。解码前先读取边界并设置 inSampleSize，目标媒体区域不超过 256px。

规则固定为：

- PHOTO：优先 thumbnailUri，失败后尝试原始 uri，仍失败显示 ic_media_photo。
- VIDEO：显示 ic_media_video，不启动播放，不把视频 URI 交给桌面进程。
- AUDIO：显示 ic_media_audio。
- 任意异常只记录 Log.w 或 Log.e，不影响其他 Widget 更新。

- [ ] Step 4：设置不可变显式点击 PendingIntent。

~~~kotlin
private fun homePendingIntent(): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    return PendingIntent.getActivity(
        context,
        0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
~~~

在 render 中调用：

~~~kotlin
views.setOnClickPendingIntent(R.id.widget_root, homePendingIntent())
~~~

- [ ] Step 5：编译并提交。

~~~powershell
./gradlew.bat :app:compileDebugKotlin
git add app/src/main/java/com/shiguang/baby/widget/WidgetRemoteViewsRenderer.kt
git commit -m "功能：实现成长卡小组件远程视图渲染"
~~~

Expected: 主源码编译成功，Bitmap、RemoteViews、PendingIntent 和资源 ID 均解析正确。

## Task 6：实现 Provider 生命周期和显式刷新广播

**Files**

- Create: app/src/main/java/com/shiguang/baby/widget/GrowthWidgetProvider.kt
- Create: app/src/main/java/com/shiguang/baby/widget/WidgetRefreshScheduler.kt
- Modify: app/src/main/AndroidManifest.xml

- [ ] Step 1：创建 WidgetRefreshScheduler.kt。

~~~kotlin
package com.shiguang.baby.widget

import android.content.Context
import android.content.Intent

object WidgetRefreshScheduler {
    const val ACTION_REFRESH = "com.shiguang.baby.action.REFRESH_GROWTH_WIDGET"

    fun request(context: Context) {
        context.sendBroadcast(
            Intent(context, GrowthWidgetProvider::class.java)
                .setAction(ACTION_REFRESH)
        )
    }
}
~~~

- [ ] Step 2：创建 GrowthWidgetProvider.kt。

Provider 必须继承 AppWidgetProvider，并实现 onUpdate、onEnabled、onReceive、onAppWidgetOptionsChanged。统一刷新方法使用 goAsync、SupervisorJob 和 Dispatchers.IO：

~~~kotlin
private fun refreshAsync(
    context: Context,
    ids: IntArray,
    pendingResult: PendingResult
) {
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        try {
            val app = context.applicationContext as ShiGuangApp
            val snapshot = WidgetSnapshotBuilder(
                loadBabyInfo = app.babyRepository::getBabyInfoOnce,
                loadLatestMedia = app.mediaRepository::getLatestMediaItemOnce
            ).build()
            val views = WidgetRemoteViewsRenderer(context.applicationContext).render(snapshot)
            AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
        } catch (error: Exception) {
            Log.e("GrowthWidget", "更新小组件失败", error)
        } finally {
            pendingResult.finish()
        }
    }
}
~~~

widgetIds 使用 ComponentName(context, GrowthWidgetProvider::class.java) 查询当前实例。onUpdate 和显式广播使用全部实例；onAppWidgetOptionsChanged 只更新当前 ID。onDeleted 不保存任何业务状态。

- [ ] Step 3：在 AndroidManifest.xml 的 application 内注册 Receiver。

~~~xml
<receiver
    android:name=".widget.GrowthWidgetProvider"
    android:exported="true"
    android:label="@string/widget_growth_label">
    <intent-filter>
        <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />
    </intent-filter>
    <meta-data
        android:name="android.appwidget.provider"
        android:resource="@xml/widget_growth_info" />
</receiver>
~~~

- [ ] Step 4：构建并提交。

~~~powershell
./gradlew.bat :app:assembleDebug
git add app/src/main/java/com/shiguang/baby/widget/GrowthWidgetProvider.kt app/src/main/java/com/shiguang/baby/widget/WidgetRefreshScheduler.kt app/src/main/AndroidManifest.xml
git commit -m "功能：注册成长卡桌面小组件"
~~~

Expected: APK 构建成功，合并 Manifest 包含 Provider、APPWIDGET_UPDATE 和 widget_growth_info。

## Task 7：接入 Repository 主动刷新

**Files**

- Modify: app/src/main/java/com/shiguang/baby/data/repository/BabyRepository.kt
- Modify: app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt
- Modify: app/src/main/java/com/shiguang/baby/ShiGuangApp.kt

- [ ] Step 1：为 BabyRepository 增加可选回调。

构造函数改为：

~~~kotlin
class BabyRepository(
    private val babyInfoDao: BabyInfoDao,
    private val onDataChanged: () -> Unit = {}
)
~~~

saveBabyInfo 和 upsertFromSync 在 insertOrUpdate 成功后各调用一次 onDataChanged；读取方法不变。

- [ ] Step 2：为 MediaRepository 增加可选回调。

构造函数改为：

~~~kotlin
class MediaRepository(
    private val mediaItemDao: MediaItemDao,
    private val appContext: Context,
    private val onDataChanged: () -> Unit = {}
)
~~~

成功写入后回调的路径：insert、非空 insertAll、update、upsertFromSync、deleteById、非空 deleteByIds。批量删除只回调一次。updateSyncMeta、clearDirty 和 ensureContentHashes 只改同步元数据，不回调。

- [ ] Step 3：在 ShiGuangApp.onCreate 中注入同一个回调。

~~~kotlin
val requestWidgetRefresh = { WidgetRefreshScheduler.request(this) }
babyRepository = BabyRepository(database.babyInfoDao(), requestWidgetRefresh)
mediaRepository = MediaRepository(database.mediaItemDao(), this, requestWidgetRefresh)
~~~

本地设置、媒体编辑和百度同步因此共享同一条刷新链路，不在 ViewModel 或 SyncCoordinator 中重复发广播。

- [ ] Step 4：编译现有调用方和测试源码。

~~~powershell
./gradlew.bat :app:compileDebugKotlin
./gradlew.bat :app:compileDebugUnitTestKotlin
~~~

Expected: 主源码和测试源码编译成功，现有无参 Repository 构造调用仍可通过默认回调参数兼容。

- [ ] Step 5：提交。

~~~powershell
git add app/src/main/java/com/shiguang/baby/data/repository/BabyRepository.kt app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt app/src/main/java/com/shiguang/baby/ShiGuangApp.kt
git commit -m "功能：接入成长卡数据变更主动刷新"
~~~

## Task 8：APK 构建和一加 Ace 3 手动验收

**Files**

- No source changes expected; only build output and manual verification.

- [ ] Step 1：运行构建和单元测试编译。

~~~powershell
./gradlew.bat assembleDebug
./gradlew.bat compileDebugUnitTestKotlin
~~~

Expected: app/build/outputs/apk/debug/app-debug.apk 生成；测试源码编译成功。测试执行被已知类路径问题阻塞时，只报告源码编译结果和实际异常。

- [ ] Step 2：安装并启动。

~~~powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.shiguang.baby/.MainActivity
~~~

- [ ] Step 3：验证未配置资料。

~~~powershell
adb shell pm clear com.shiguang.baby
adb shell am start -n com.shiguang.baby/.MainActivity
~~~

在一加 Ace 3 桌面添加「拾光成长卡」4×2 Widget，确认小组件列表可见、默认头像和未配置文案可见，点击整张卡片进入现有引导。

- [ ] Step 4：验证已配置和无媒体。

填写姓名、出生日期和头像，回到桌面确认姓名、当前年龄和日期主动更新；无媒体时右侧显示“记录第一个瞬间”。修改姓名或出生日期后保存，确认内容再次更新。

- [ ] Step 5：验证最近照片和媒体降级。

添加照片、视频和音频，分别确认照片缩略图、视频贴纸、音频贴纸；删除或破坏缩略图 URI 后显示照片占位图，删除最近媒体后回退到下一条或暂无媒体状态，整个过程不崩溃。

- [ ] Step 6：验证生命周期。

移除并重新添加 Widget、强制停止应用、重启设备后确认能恢复渲染；系统周期刷新后年龄和日期重新计算；桌面不可调整 Widget 尺寸，不出现文字挤压。

- [ ] Step 7：检查工作区和提交日志。

~~~powershell
git status --short
git log --oneline -8
~~~

Expected: 只包含本次 Widget 相关文件，提交日志为中文，未修改首页和数据库结构。

## 规格覆盖自检

- 固定 4×2 和不可调整大小：Task 4 的 widget_growth_info.xml。
- 头像、姓名、年龄、最近媒体：Task 4 布局和 Task 5 Renderer。
- CONFIGURED、NO_MEDIA、UNCONFIGURED：Task 2、Task 3、Task 5。
- FileProvider URI 在应用进程内解析并降采样：Task 5。
- 视频、音频、坏文件使用贴纸占位：Task 5。
- 资料和媒体写入后的主动刷新：Task 7。
- 系统周期刷新作为跨天年龄兜底：Task 4 和 Task 8。
- 点击 MainActivity 并复用现有引导：Task 5、Task 6、Task 8。
- 测试、APK 构建和一加 Ace 3 验收：Task 2、Task 3、Task 8。
