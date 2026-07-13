# 安全审查最终报告

## 1. 报告概览

| 项目 | 内容 |
|---|---|
| **项目名称** | ShiGuang (拾光) - 宝宝成长记录 App |
| **审查类型** | Android 应用安全审查（静态分析） |
| **审查日期** | 2026-07-07 |
| **审查范围** | AndroidManifest.xml 配置、Gradle 构建配置、数据持久化层（Room 数据库、Entity、DAO）、媒体文件处理（MediaFileHelper、UploadActionSheet）、领域模型与 UseCase、UI 层（SettingsScreen、HomeScreen）、依赖配置（libs.versions.toml） |
| **审查人员** | 4 位安全专家 |
| **代码库位置** | `C:\AI\giuhub\拾光` |

---

## 2. 风险汇总统计

### 2.1 按风险等级统计

| 风险等级 | 数量 | 占比 |
|---|---|---|
| **HIGH** | 7 | 25.9% |
| **MEDIUM** | 12 | 44.4% |
| **LOW** | 8 | 29.6% |
| **合计** | **27** | **100%** |

### 2.2 按风险类别统计

| 类别 | HIGH | MEDIUM | LOW | 合计 |
|---|---|---|---|---|
| 数据存储与加密 | 2 | 1 | 0 | 3 |
| 备份与数据泄露防护 | 1 | 0 | 0 | 1 |
| FileProvider 配置 | 2 | 0 | 0 | 2 |
| 构建与混淆 | 1 | 0 | 0 | 1 |
| 数据库迁移与完整性 | 1 | 3 | 2 | 6 |
| 输入验证与异常处理 | 0 | 4 | 3 | 7 |
| 权限与网络安全配置 | 0 | 3 | 1 | 4 |
| 运行时稳定性 | 0 | 1 | 1 | 2 |
| 元数据泄露 | 0 | 0 | 1 | 1 |

---

## 3. 发现详细描述

### 3.1 HIGH 风险发现

---

#### H-01: Room 数据库未加密，宝宝 PII 以明文存储

| 属性 | 内容 |
|---|---|
| **风险等级** | HIGH |
| **风险类别** | 数据存储与加密 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/data/database/AppDatabase.kt` (第 28-34 行) |
| **相关文件** | `app/src/main/java/com/shiguang/baby/domain/model/BabyInfo.kt` (第 4-9 行) |
| **来源报告** | 专家 2 (HIGH), 专家 1 (相关) |

**风险说明：**
Room 数据库 `shiguang.db` 使用 SQLite 明文存储，未集成任何加密方案（无 SQLCipher/SupportFactory）。数据库中存储的敏感信息包括：
- 宝宝真实姓名（`BabyInfoEntity.name`，字符串明文）
- 精确出生日期（`BabyInfoEntity.birthDate`，epoch 毫秒值）
- 所有媒体文件 URI 路径和时间戳
- 缩略图路径

项目 `gradle/libs.versions.toml` 中未引入任何加密库（无 `net.zetetic:android-database-sqlcipher`、无 `androidx.security:security-crypto`、无 Conscrypt/Bouncy Castle）。整个数据层完全依赖文件系统级访问控制，缺乏静态加密能力。

**攻击向量：**
- 具有 root 权限的攻击者可直接读取 SQLite 数据库文件
- 通过 ADB 调试接口可导出数据库
- 设备丢失/被盗后，攻击者可通过物理访问提取全部数据

**修复建议：**
1. 集成 SQLCipher：在 `libs.versions.toml` 中添加 `net.zetetic:android-database-sqlcipher` 依赖
2. 在 Room 构建时配置 `SupportFactory` 并传入由 Android KeyStore 保护的加密密钥：
   ```kotlin
   Room.databaseBuilder(context, AppDatabase::class.java, "shiguang.db")
       .openHelperFactory(SupportFactory(passphrase))
       .build()
   ```
3. 使用 Android KeyStore 生成并保护加密密钥（优先使用硬件 backed 安全元件 TEE/StrongBox）
4. 在完整数据库加密实施前，可先对宝宝姓名等敏感字段使用 AES-GCM 单独加密

---

#### H-02: Android Auto Backup 未限制，数据库与媒体文件可被完整备份提取

| 属性 | 内容 |
|---|---|
| **风险等级** | HIGH |
| **风险类别** | 备份与数据泄露防护 |
| **文件位置** | `app/src/main/AndroidManifest.xml` (第 15 行) |
| **来源报告** | 专家 1 (HIGH), 专家 2 (HIGH), 专家 4 (HIGH) |

**风险说明：**
`AndroidManifest.xml` 中 `android:allowBackup="true"`（默认为 true），且**未设置** `android:dataExtractionRules` 属性。这意味着：
- 系统自动将整个 App 内部存储备份到 Google Drive，包括未加密的 Room 数据库、`filesDir` 下的照片/视频/音频文件
- 通过 `adb backup` 命令可一键完整导出所有宝宝隐私数据
- Android 12+ 虽启用客户端加密，但数据仍存储在云端，扩大了数据暴露面

**攻击向量：**
- Google 账号被盗或云数据泄露导致宝宝照片、姓名、出生日期等 PII 泄露
- 设备丢失后，拿到设备的第三方可通过 USB 调试（若已授权）或 ADB backup 提取全部数据
- 即使设备锁定，物理取证工具仍可提取未加密的备份数据

**修复建议：**
方案 A（推荐）：将 `allowBackup` 设为 `false`：
```xml
android:allowBackup="false"
```

方案 B（如需为用户提供数据迁移便利）：使用 `dataExtractionRules` 精确排除敏感数据：
```xml
android:allowBackup="true"
android:dataExtractionRules="@xml/data_extraction_rules"
```

创建 `res/xml/data_extraction_rules.xml`：
```xml
<?xml version="1.0" encoding="utf-8"?>
<data-extraction-rules>
    <cloud-backup>
        <exclude domain="database" path="shiguang.db"/>
        <exclude domain="file" path="Pictures/"/>
        <exclude domain="file" path="Movies/"/>
        <exclude domain="file" path="Music/"/>
    </cloud-backup>
    <device-transfer>
        <exclude domain="database" path="shiguang.db"/>
        <exclude domain="file" path="Pictures/"/>
        <exclude domain="file" path="Movies/"/>
        <exclude domain="file" path="Music/"/>
    </device-transfer>
</data-extraction-rules>
```

---

#### H-03: FileProvider cache-path="/" 暴露整个缓存目录

| 属性 | 内容 |
|---|---|
| **风险等级** | HIGH |
| **风险类别** | FileProvider 配置 |
| **文件位置** | `app/src/main/res/xml/file_paths.xml` (第 6 行) |
| **来源报告** | 专家 1 (HIGH), 专家 2 (MEDIUM), 专家 3 (HIGH) |

**风险说明：**
`<cache-path name="cache" path="/" />` 将 FileProvider 可访问范围设置为整个缓存目录根路径。结合 `grantUriPermissions="true"`，任何通过 FileProvider 接收临时 URI 的第三方应用均可访问缓存目录下的所有文件。

**攻击向量：**
当 App 启动系统相机拍照/录像时，相机 App 获得 FileProvider 临时 URI。存在拦截此 Intent 的恶意应用可借助该 URI 访问缓存目录下所有文件，包括其他功能缓存的敏感数据缩略图等。

**修复建议：**
将通配路径改为指向最小化的专用子目录：
```xml
<cache-path name="camera_shared" path="camera/" />
```
或删除该条目（如果相机 Intent 实际使用 `files-path` 而非 `cache-path`）。

---

#### H-04: Release 构建未启用代码混淆 (R8/ProGuard) 与资源压缩

| 属性 | 内容 |
|---|---|
| **风险等级** | HIGH |
| **风险类别** | 构建与混淆 |
| **文件位置** | `app/build.gradle.kts` (第 20-22 行) |
| **来源报告** | 专家 1 (HIGH), 专家 2 (LOW), 专家 4 (MEDIUM) |

**风险说明：**
Release 构建类型中 `isMinifyEnabled = false`，导致 R8 代码压缩、混淆和优化完全禁用。同时 `isShrinkResources` 也未启用。产生以下后果：
- APK 可被 Jadx 等工具完全反向工程，Room 数据库 Schema、业务逻辑、API 设计、字符串常量全部明文暴露
- APK 体积偏大，未使用的代码和资源未被剔除
- 即使后续开启 minify，缺少 `proguard-rules.pro` 文件也会导致 Room 实体类和 Compose 回调在混淆时被错误重命名，引发运行时崩溃

**修复建议：**
1. 在 `build.gradle.kts` 中启用混淆和资源压缩：
```kotlin
buildTypes {
    release {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(
            getDefaultProguardFile("proguard-android-optimize.txt"),
            "proguard-rules.pro"
        )
    }
}
```

2. 创建 `app/proguard-rules.pro`，至少包含以下 Keep 规则：
```
# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao interface *
-keepclassmembers class * {
    @androidx.room.* <fields>;
}

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# Compose
-keep class androidx.compose.** { *; }

# Serialization (if used)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
```

---

#### H-05: fallbackToDestructiveMigration 将导致数据库升级时数据永久丢失

| 属性 | 内容 |
|---|---|
| **风险等级** | HIGH |
| **风险类别** | 数据库迁移与完整性 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/data/database/AppDatabase.kt` (第 33 行) |
| **来源报告** | 专家 2 (HIGH), 专家 4 (LOW) |

**风险说明：**
`AppDatabase.kt` 第 33 行使用 `.fallbackToDestructiveMigration()`，且 `exportSchema = false`（第 15 行）。这意味着：
- 数据库版本升级且未提供 Migration 策略时，Room 将直接删除并重建所有表，**所有用户数据永久丢失**
- `exportSchema = false` 阻止 Room 生成 Schema 历史文件，增加未来编写正确 Migration 的难度
- 如果发布后需要升级数据库版本（添加字段、修改表结构等），所有用户将丢失所有宝宝记录和媒体映射数据

**修复建议：**
1. 移除 `fallbackToDestructiveMigration()`，替换为自动迁移（AutoMigration）或手动 Migration 对象
2. 设置 `exportSchema = true`
3. 在 `build.gradle.kts` 中配置 Schema 导出目录：
```kotlin
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
```
4. 为未来可能的结构变更编写 Migration 策略：
```kotlin
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE baby_info ADD COLUMN avatar_uri TEXT")
    }
}
```

---

#### H-06: FileProvider 未配置 external-files-path 导致相机/录像/录音功能崩溃

| 属性 | 内容 |
|---|---|
| **风险等级** | HIGH |
| **风险类别** | FileProvider 配置 |
| **文件位置** | `app/src/main/res/xml/file_paths.xml`, `app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt` (第 156, 185, 206 行) |
| **来源报告** | 专家 3 (HIGH) |

**风险说明：**
`UploadActionSheet` 使用 `context.getExternalFilesDir()` 创建相机、视频、音频录制的临时文件，指向的是**外部应用专属存储**。但 `file_paths.xml` 仅配置了 `files-path`（映射内部存储 `Context.getFilesDir()`）和 `cache-path`，**缺少 `external-files-path` 条目**。当 `FileProvider.getUriForFile()` 尝试为外部存储文件生成 URI 时，因为没有匹配的路径条目，将抛出 `IllegalArgumentException`。

**影响：**
- 相机拍照、视频录制、音频录音三大媒体采集功能**完全不可用**
- 任何用户尝试使用这些功能时，App 直接崩溃
- 这是功能性阻断级别的缺陷

**修复建议：**
方案 A（推荐，更安全）：将临时文件创建位置从 `context.getExternalFilesDir()` 改为 `context.filesDir`：
```kotlin
// 修改 UploadActionSheet.kt 第 156、185、206 行
val tempDir = context.filesDir  // 而非 context.getExternalFilesDir()
```

方案 B（备选）：在 `file_paths.xml` 中添加 `external-files-path` 条目：
```xml
<external-files-path name="external_pictures" path="Pictures/" />
<external-files-path name="external_movies" path="Movies/" />
<external-files-path name="external_music" path="Music/" />
```

---

#### H-07: MediaType.valueOf() 反序列化未捕获异常可致 App 崩溃

| 属性 | 内容 |
|---|---|
| **风险等级** | HIGH |
| **风险类别** | 数据库迁移与完整性 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/data/database/entity/MediaItemEntity.kt` (第 43 行) |
| **来源报告** | 专家 4 (HIGH) |

**风险说明：**
`toDomain()` 方法中调用 `MediaType.valueOf(mediaType)` 将数据库存储的字符串转为枚举。如果数据库中 `media_type` 列的值不是 `PHOTO` / `VIDEO` / `AUDIO` 三者之一（例如数据库损坏、迁移出错、手动修改数据库），会抛出 `IllegalArgumentException` 且未被任何 try-catch 包裹，导致整个数据加载流程崩溃，形成**拒绝服务**。

**修复建议：**
定义安全的转换方法，在枚举值不匹配时返回默认值：
```kotlin
companion object {
    fun safeOf(value: String): MediaType =
        entries.find { it.name == value } ?: PHOTO
}
```
在 `toDomain()` 中替换为 `MediaType.safeOf(mediaType)`。

---

### 3.2 MEDIUM 风险发现

---

#### M-01: 缺少网络安全配置 (Network Security Config)

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 权限与网络安全配置 |
| **文件位置** | `app/src/main/AndroidManifest.xml` (第 18 行) |
| **来源报告** | 专家 1 (MEDIUM) |

**风险说明：**
未定义 `network_security_config.xml`，也未设置 `android:usesCleartextTraffic`。合并后的清单显示依赖库请求了 `ACCESS_NETWORK_STATE` 权限（可能来自 Coil 或 Media3），表明某些依赖可能尝试网络访问。没有网络安全策略意味着系统默认行为可能允许明文流量。

**修复建议：**
创建 `res/xml/network_security_config.xml`：
```xml
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <base-config cleartextTrafficPermitted="false">
        <trust-anchors>
            <certificates src="system" />
        </trust-anchors>
    </base-config>
</network-security-config>
```
在 `AndroidManifest.xml` 的 `<application>` 标签中添加：
```xml
android:networkSecurityConfig="@xml/network_security_config"
```

---

#### M-02: READ_MEDIA_AUDIO 权限可能不必要

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 权限与网络安全配置 |
| **文件位置** | `app/src/main/AndroidManifest.xml` (第 11 行) |
| **来源报告** | 专家 1 (MEDIUM) |

**风险说明：**
App 声明了 `READ_MEDIA_AUDIO` 权限，允许读取媒体库中所有音频文件。宝宝成长记录 App 主要涉及照片和视频。如果音频录制通过 App 内置功能完成（文件保存在内部存储）或通过系统相机 Intent 完成，则无需此权限。

**修复建议：**
确认 App 功能是否需要读取外部存储中的音频文件。如不需要，删除：
```xml
<!-- <uses-permission android:name="android.permission.READ_MEDIA_AUDIO" /> -->
```
同样检查 `RECORD_AUDIO`：仅当 App 内自定义录制时才需要。

---

#### M-03: ProfileInstallReceiver 被导出且可被外部触发

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 权限与网络安全配置 |
| **文件位置** | `app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml` (第 78 行) |
| **来源报告** | 专家 1 (MEDIUM) |

**风险说明：**
AndroidX 库引入的 `ProfileInstallReceiver` 被设置为 `exported="true"`，虽然受 `android.permission.DUMP`（signature 级别）权限保护，但任何具有 DUMP 权限或相同签名的应用均可触发该 Receiver。

**修复建议：**
在 App 的 `AndroidManifest.xml` 中显式覆盖其导出状态：
```xml
<receiver
    android:name="androidx.profileinstaller.ProfileInstallReceiver"
    android:permission="android.permission.DUMP"
    android:exported="false"
    tools:node="merge" />
```
需在 `<application>` 标签中添加 `xmlns:tools="http://schemas.android.com/tools"`。

---

#### M-04: 媒体文件名嵌入时间戳，泄露时间元数据

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 元数据泄露 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt` (第 31 行) |
| **来源报告** | 专家 2 (MEDIUM) |

**风险说明：**
`copyToInternalStorage()` 生成的文件名格式为 `SHIGUANG_yyyyMMdd_HHmmss_nanotimestamp.extension`，将精确拍摄时间戳嵌入文件名。如果媒体文件通过备份、FileProvider 或其他途径泄露，文件名会暴露宝宝活动的精确时间信息，无需数据库访问即可获得时间元数据。

**修复建议：**
使用随机/不透明文件名替代基于时间戳的命名：
```kotlin
val targetFile = File(dir, "${UUID.randomUUID()}$extension")
```
时间戳仅存储在已加密的数据库中。

---

#### M-05: 相机/录像/录音临时文件创建后未清理

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 数据存储与加密 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt` (第 152 行) |
| **来源报告** | 专家 3 (MEDIUM) |

**风险说明：**
相机、视频、音频录制创建临时文件到 `context.getExternalFilesDir()` 后，`processMedia()` 成功将内容复制到内部存储，但原始临时文件**从未被删除**。临时文件包含宝宝照片/视频/音频，在外部应用专属存储中持续积累，可通过 Android Storage Access Framework、ADB 等途径访问。

**修复建议：**
在 `processMedia()` 成功完成后添加清理步骤：
```kotlin
file.delete()  // 或 file.deleteOnExit()
```
用户取消录制时也应清理临时文件。

---

#### M-06: ContentResolver 查询使用 null projection 过度获取元数据

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 输入验证与异常处理 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt` (第 83 行) |
| **来源报告** | 专家 3 (MEDIUM) |

**风险说明：**
`getFileSize()`（第 83 行）和 `processMedia()` 调用 `contentResolver.query(uri, null, ...)` 时传入 `null` projection，检索内容提供者返回的**所有元数据列**，包括 GPS 位置信息（`LATITUDE` / `LONGITUDE`）、相机型号（`MODEL`）等不必要字段。

**修复建议：**
将 `null` 替换为显式的列数组：
```kotlin
// getFileSize():
arrayOf(OpenableColumns.SIZE)

// processMedia() 日期查询:
arrayOf(MediaStore.Images.Media.DATE_TAKEN)

// 时长查询:
arrayOf(MediaStore.Video.Media.DURATION)
```

---

#### M-07: 多处异常被静默吞没，安全与数据完整性错误无法被发现

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 输入验证与异常处理 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt` (第 49 行), `UploadActionSheet.kt` (第 80、100 行) |
| **来源报告** | 专家 2 (LOW), 专家 3 (MEDIUM), 专家 4 (MEDIUM) |

**风险说明：**
多处使用空的 `catch (e: Exception) { ... }` 块静默丢弃所有异常：
- `MediaFileHelper.copyToInternalStorage()`：复制失败时静默回退到原始 `sourceUri`，该 URI 可能具有临时权限，重启后过期不可访问
- `UploadActionSheet.processMedia()`：ContentResolver 操作异常被吞没

**具体风险链：**
1. 从相册选择照片后，复制到内部存储失败 → 静默回退到 content URI
2. content URI 的临时权限在 Activity 结束后过期
3. App 重启后 Coil 加载该 URI 失败 → 用户看到空白图片
4. 无任何日志或错误提示，问题不可追溯

**修复建议：**
1. 至少记录异常日志：`Log.e(TAG, "Failed to copy media", e)`
2. 在复制失败时返回 `null`（而非回退到 sourceUri），让调用方决定如何处理
3. 在 UI 层给出用户可理解的错误提示

---

#### M-08: SettingsViewModel.save() 存在竞态条件

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 输入验证与异常处理 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/ui/settings/SettingsViewModel.kt` (第 58 行) |
| **来源报告** | 专家 4 (MEDIUM) |

**风险说明：**
`save()` 方法启动协程后先读取 `_uiState.value` 和 `getBabyInfoOnce()`。如果用户在确认对话框中快速连续点击"确认修改"，多个协程同时执行，读取相同的 `existing.id` 后顺序写入数据库。虽然 `OnConflictStrategy.REPLACE` 防止脏数据，但保存过程中用户若再次修改 name/birthDate 而未触发新 `save()`，后执行的协程会用过期 state 覆盖最新数据。

**修复建议：**
使用 `Mutex` 确保同一时间只有一个保存协程在执行：
```kotlin
private val saveMutex = Mutex()

fun save() {
    viewModelScope.launch {
        saveMutex.withLock {
            // 保存逻辑
        }
    }
}
```

---

#### M-09: 日期计算忽略闰年导致年龄显示偏差

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 数据库迁移与完整性 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/domain/usecase/CalculateRelativeTimeUseCase.kt` (第 23 行) |
| **来源报告** | 专家 4 (MEDIUM) |

**风险说明：**
`calculateDeltaDays()` 使用固定的 365 天/年计算天数差。跨越闰年时（如 2024 年 3 月 1 日出生到 2025 年 3 月 1 日），实际 366 天但代码仅计算为 365 天，导致周年纪念日显示为"宝宝 11 个月 29 天"而非"宝宝 1 岁"，影响核心功能准确性。

**修复建议：**
使用 `java.time` 包精确计算天数差：
```kotlin
return ChronoUnit.DAYS.between(
    LocalDate.ofInstant(Instant.ofEpochMilli(birthDate), ZoneId.systemDefault()),
    LocalDate.ofInstant(Instant.ofEpochMilli(takenAt), ZoneId.systemDefault())
).toInt()
```

---

#### M-10: 时间线列表使用 hashCode() 作为 LazyColumn key 存在碰撞风险

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 运行时稳定性 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt` (第 138 行) |
| **来源报告** | 专家 4 (MEDIUM) |

**风险说明：**
`LazyColumn` 使用 `item.hashCode()` 作为 key。`hashCode()` 不保证唯一性，且 `TimelineItem` 的 data class 默认 hashCode 基于所有字段计算，字段值变化会生成新 hashCode，导致不必要的重组和动画丢失。

**修复建议：**
使用唯一且稳定的标识符：
```kotlin
items(items, key = { item ->
    when (item) {
        is TimelineItem.Media -> "media_${item.mediaItem.id}"
        is TimelineItem.BirthMarker -> "birth_marker"
    }
})
```

---

#### M-11: pendingUri 在 Activity 重建时丢失导致空指针风险

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 输入验证与异常处理 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt` (第 53、110-111、126-127 行) |
| **来源报告** | 专家 3 (MEDIUM) |

**风险说明：**
`pendingUri` 通过 `mutableStateOf<Uri?>(null)` 存储，Activity 重建（配置变更、进程死亡）后状态丢失变为 `null`。但回调中使用 `!!` 非空断言，将抛出 `NullPointerException`。

**修复建议：**
1. 使用 `rememberSaveable` 替代 `remember` 持久化 `pendingUri`
2. 或替换 `!!` 为 safe-call `?.` 并给出用户友好的错误处理

---

#### M-12: 宝宝姓名输入无验证与数据完整性约束

| 属性 | 内容 |
|---|---|
| **风险等级** | MEDIUM |
| **风险类别** | 输入验证与异常处理 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/ui/settings/SettingsScreen.kt` (第 140 行) |
| **来源报告** | 专家 2 (LOW), 专家 4 (HIGH) |

**风险说明：**
宝宝姓名输入框无任何验证：无长度限制、无字符过滤、无空白校验。虽然纯本地应用不存在 SQL 注入或 XSS 风险，但超长字符串（数万字符）或控制字符可能导致 UI 布局异常、数据库记录膨胀、Text 组件渲染性能问题。

**修复建议：**
在 `SettingsViewModel.updateName()` 中添加验证：
```kotlin
_uiState.value = _uiState.value.copy(
    name = name.take(50).filter { it.isDefined() || it.isWhitespace() }.trim()
)
```

---

### 3.3 LOW 风险发现

---

#### L-01: ACCESS_NETWORK_STATE 权限暗示库可能发起网络请求

| 属性 | 内容 |
|---|---|
| **风险等级** | LOW |
| **风险类别** | 权限与网络安全配置 |
| **文件位置** | `app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml` (第 20 行) |
| **来源报告** | 专家 1 (LOW) |

**风险说明：**
合并后清单显示 `ACCESS_NETWORK_STATE` 权限（来自依赖库，非原始声明），对于声称"纯本地应用，无网络请求"的 App，需要确认哪些库引入了它。

**修复建议：**
审查确认 Coil 只在本地 `file://` URI 使用，永远不会加载 `http(s)://` 图片。如确认完全不需要，在清单中移除：
```xml
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" tools:node="remove" />
```

---

#### L-02: Application 单例全局暴露数据仓库引用

| 属性 | 内容 |
|---|---|
| **风险等级** | LOW |
| **风险类别** | 输入验证与异常处理 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/ShiGuangApp.kt` (第 25 行) |
| **来源报告** | 专家 2 (LOW) |

**风险说明：**
`ShiGuangApp.instance` 是公开的 companion object，全局暴露 `babyRepository` 和 `mediaRepository`。如果任何第三方库或注入代码在相同进程运行，可直接访问所有数据仓库。

**修复建议：**
考虑使用依赖注入框架（Hilt/Koin）；如维持现状，对 `instance` 添加空安全检查和 internal 可见性限制。

---

#### L-03: 媒体文件复制无输入流大小限制

| 属性 | 内容 |
|---|---|
| **风险等级** | LOW |
| **风险类别** | 输入验证与异常处理 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt` (第 36 行) |
| **来源报告** | 专家 3 (LOW) |

**风险说明：**
`copyToInternalStorage()` 使用 `input.copyTo(output)` 无大小限制。如果源文件异常巨大，可耗尽内部存储空间。

**修复建议：**
在复制前检查文件大小，拒绝超过合理阈值（如 100MB）的文件：
```kotlin
val size = getFileSize(context, sourceUri)
if (size > MAX_FILE_SIZE) {
    throw FileSizeLimitException("File too large: $size")
}
```

---

#### L-04: EXIF/GPS 元数据在媒体文件复制时保留

| 属性 | 内容 |
|---|---|
| **风险等级** | LOW |
| **风险类别** | 元数据泄露 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt` (第 34 行) |
| **来源报告** | 专家 3 (LOW) |

**风险说明：**
逐字节复制保留完整 EXIF 元数据，包括 GPS 坐标、相机型号等。若未来增加分享/导出功能，GPS 位置信息可能随宝宝照片泄露。

**修复建议：**
使用 `ExifInterface` 清除 JPEG 图像中的 GPS 标签：
```kotlin
ExifInterface(targetFile.absolutePath).apply {
    setAttribute(ExifInterface.TAG_GPS_LATITUDE, null)
    setAttribute(ExifInterface.TAG_GPS_LONGITUDE, null)
    setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, null)
    setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, null)
    saveAttributes()
}
```

---

#### L-05: 确认对话框 isSaved 检查因协程异步导致导航失效

| 属性 | 内容 |
|---|---|
| **风险等级** | LOW |
| **风险类别** | 运行时稳定性 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/ui/settings/SettingsScreen.kt` (第 70 行) |
| **来源报告** | 专家 4 (LOW) |

**风险说明：**
确认对话框的 `confirmButton.onClick` 中先调用 `viewModel.save()`（异步），然后立即检查 `uiState.isSaved`。由于 `save()` 尚未完成，`isSaved` 必然为 `false`，因此 `onNavigateBack()` 永远不会执行，用户需按返回键才能离开。

**修复建议：**
将导航触发移到 ViewModel 中，使用事件通道在保存完成后触发导航。

---

#### L-06: 音频录制使用 CreateDocument 后尝试读取 URI 导致元数据获取失败

| 属性 | 内容 |
|---|---|
| **风险等级** | LOW |
| **风险类别** | 输入验证与异常处理 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt` (第 133 行) |
| **来源报告** | 专家 4 (LOW) |

**风险说明：**
音频录制使用 `ActivityResultContracts.CreateDocument("audio/m4a")`，合约返回的 URI 仅具有写入权限。后续 `processMedia()` 尝试 `query()` 和 `openInputStream()` 读取该 URI 信息，缺少读权限导致操作失败，MIME 类型、文件大小和拍摄时间使用默认值。

**修复建议：**
音频录制场景改用 `ActivityResultContracts.RecordAudio()`；或先使用 FileProvider 创建目标文件 URI 并授予读写权限。

---

#### L-07: 返回按钮行为异常：未保存时触发保存而非仅导航

| 属性 | 内容 |
|---|---|
| **风险等级** | LOW |
| **风险类别** | 输入验证与异常处理 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/ui/settings/SettingsScreen.kt` (第 93 行) |
| **来源报告** | 专家 4 (LOW) |

**风险说明：**
TopAppBar 返回按钮逻辑：若 `isSaved` 为 true 则导航返回，否则调用 `save()`。即使用户未做任何修改只想返回，也会触发不必要的数据库写入。

**修复建议：**
在 ViewModel 中增加状态跟踪：仅在 name 或 birthDate 确实变化时才触发 `save()`，否则直接导航。

---

#### L-08: 出生前日期显示在极小负数时语义不准确

| 属性 | 内容 |
|---|---|
| **风险等级** | LOW |
| **风险类别** | 数据库迁移与完整性 |
| **文件位置** | `app/src/main/java/com/shiguang/baby/domain/usecase/CalculateRelativeTimeUseCase.kt` (第 54 行) |
| **来源报告** | 专家 4 (LOW) |

**风险说明：**
`formatBeforeBirth()` 在 `deltaDays` 为 -1 到 -29 时统一使用向上取整的月数显示。`deltaDays = -1`（拍摄于出生前 1 天）显示为"宝宝 -1 个月"，精度过于粗糙。

**修复建议：**
对绝对值小于 30 天的负数 `deltaDays` 显示天数而非月数，如"出生前 5 天"。

---

## 4. 已确认的安全实践清单

以下是在审查中被各专家标记为正确的安全实践，按类别分组。

### 4.1 安全配置类

| # | 实践描述 | 报告来源 |
|---|---|---|
| GP-01 | **FileProvider 安全配置**：`exported="false"` 阻止外部应用直接访问；Authority 遵循 `${applicationId}.fileprovider` 命名规范；使用 `grantUriPermissions="true"` 实现受控的 Intent 授权访问。 | 专家 1, 3, 4 |
| GP-02 | **compileSdk / targetSdk 均为 36**：紧跟最新 Android 平台，确保使用最新的安全特性和 API 行为。 | 专家 1 |
| GP-03 | **READ_EXTERNAL_STORAGE 限制 maxSdkVersion=32**：Android 13+ 上不会请求已废弃的存储权限，正确使用分媒体类型权限。 | 专家 1 |
| GP-04 | **无网络权限声明**：AndroidManifest.xml 未声明 INTERNET 权限，与纯本地应用设计目标一致，消除网络数据泄露面。 | 专家 3, 4 |
| GP-05 | **Room 相关 Service 组件 exported=false**：`MultiInstanceInvalidationService` 正确设置为非导出。 | 专家 1 |
| GP-06 | **Activity 数量最小化**：只有一个 Activity，无多余 Intent Filter，减少 Intent 注入攻击面。 | 专家 1 |
| GP-07 | **minSdk=26 提供良好安全基线**：避免旧版 Android 已知漏洞，支持 Scoped Storage 等现代安全机制。 | 专家 1 |
| GP-08 | **Scoped Media Permissions (Android 10+)**：正确声明 `READ_MEDIA_IMAGES`、`READ_MEDIA_VIDEO`、`READ_MEDIA_AUDIO`，适配 Android 13+ 运行时权限模型。 | 专家 3 |

### 4.2 数据访问安全类

| # | 实践描述 | 报告来源 |
|---|---|---|
| GP-09 | **DAO 层使用 Room 编译时参数化查询**：所有 `@Query` 注解使用 bind 参数（`:id` 等），天然防止 SQL 注入。无 `RawQuery` 或字符串拼接。 | 专家 2, 4 |
| GP-10 | **媒体文件正确复制到内部存储**：`MediaFileHelper.copyToInternalStorage()` 将外部 content URI 内容复制到 App 内部存储 `context.filesDir`，避免 content URI 临时权限过期导致的文件访问问题。 | 专家 2, 3, 4 |
| GP-11 | **数据库 MODE_PRIVATE**：Room 默认私有模式，未使用已废弃的 `MODE_WORLD_READABLE` / `MODE_WORLD_WRITABLE`。 | 专家 2 |

### 4.3 架构与代码质量类

| # | 实践描述 | 报告来源 |
|---|---|---|
| GP-12 | **领域模型使用密封类**：`TimelineItem` 使用 sealed class 及区分类型（Media, BirthMarker），编译时确保类型安全。 | 专家 2 |
| GP-13 | **ViewModel 结构化并发**：所有后台操作通过 `viewModelScope.launch` 启动，ViewModel 清除时自动取消协程。 | 专家 2, 4 |
| GP-14 | **媒体删除二次确认**：长按 -> 菜单 -> 请求删除 -> 确认对话框 -> 实际删除，防止误操作。 | 专家 2 |
| GP-15 | **Flow 实现响应式数据映射**：正确使用 Kotlin Flow 从 Entity 到 Domain Model 的映射，保持层级分离。 | 专家 2 |
| GP-16 | **ContentResolver 资源管理**：所有 `query()` 和 `openInputStream()` 调用使用 Kotlin `use {}` 保证资源关闭，不存在 Cursor 泄漏。 | 专家 3, 4 |
| GP-17 | **AppDatabase 双重检查锁定**：使用 `@Volatile` + `synchronized` 实现线程安全的懒加载单例。 | 专家 4 |

---

## 5. 整改优先级建议

### 第一优先级：立即修复（HIGH 风险 — 数据泄露与功能阻断）

以下问题涉及用户隐私数据泄露或核心功能不可用，建议在下一个版本中优先修复：

| 优先级 | ID | 发现 | 预估工作量 |
|---|---|---|---|
| P0 | H-06 | FileProvider 未配置 external-files-path 导致相机/录像/录音崩溃 | 小（修改 3 行路径或 3 行 XML） |
| P0 | H-01 | Room 数据库未加密，PII 明文存储 | 中（集成 SQLCipher + KeyStore） |
| P0 | H-02 | Android Auto Backup 未限制，数据可被完整备份提取 | 小（添加 XML 配置） |
| P0 | H-03 | FileProvider cache-path="/" 暴露整个缓存目录 | 极小（修改 1 行 XML） |

### 第二优先级：尽快修复（HIGH 风险 — 数据丢失与崩溃）

| 优先级 | ID | 发现 | 预估工作量 |
|---|---|---|---|
| P1 | H-05 | fallbackToDestructiveMigration 导致数据库升级时数据丢失 | 中（替换为正确 Migration） |
| P1 | H-04 | Release 构建未启用代码混淆与资源压缩 | 中（配置 R8 + ProGuard rules） |
| P1 | H-07 | MediaType.valueOf() 未捕获异常可致 App 崩溃 | 极小（添加 safeOf 函数） |

### 第三优先级：计划修复（MEDIUM 风险）

| 优先级 | ID | 发现 | 预估工作量 |
|---|---|---|---|
| P2 | M-01 | 缺少网络安全配置 | 小（创建 XML + 修改 Manifest） |
| P2 | M-04 | 媒体文件名嵌入时间戳 | 小（UUID 替代时间戳） |
| P2 | M-05 | 临时文件创建后未清理 | 小（添加 delete 调用） |
| P2 | M-07 | 多处异常被静默吞没 | 中（逐处添加日志和错误处理） |
| P2 | M-08 | SettingsViewModel.save() 竞态条件 | 小（添加 Mutex） |
| P2 | M-09 | 日期计算忽略闰年 | 极小（改用 java.time API） |
| P2 | M-10 | 时间线列表 hashCode key 碰撞 | 极小（改为稳定 ID） |
| P2 | M-11 | pendingUri Activity 重建丢失 | 小（改用 rememberSaveable） |
| P2 | M-12 | 宝宝姓名输入无验证 | 极小（添加 take/filter） |
| P2 | M-02 | READ_MEDIA_AUDIO 权限可能不必要 | 极小（确认后删除行） |
| P2 | M-03 | ProfileInstallReceiver 被导出 | 极小（添加 XML 覆盖） |
| P2 | M-06 | null projection 过度获取元数据 | 小（替换为显式列数组） |

### 第四优先级：纳入后续迭代（LOW 风险）

| 优先级 | ID | 发现 |
|---|---|---|
| P3 | L-01 | ACCESS_NETWORK_STATE 权限来源确认 |
| P3 | L-02 | Application 单例全局暴露 |
| P3 | L-03 | 媒体复制无输入流大小限制 |
| P3 | L-04 | EXIF/GPS 元数据保留 |
| P3 | L-05 | isSaved 导航失效 |
| P3 | L-06 | 音频 URI 读写权限 |
| P3 | L-07 | 返回按钮触发非必要保存 |
| P3 | L-08 | 出生前日期显示精度 |

---

## 6. 总结

本次安全审查共发现 **27 个安全与质量问题**（7 HIGH、12 MEDIUM、8 LOW），同时确认了 **17 项已正确实施的安全实践**。

**核心问题链条：** 未加密的 Room 数据库 + 不受限的 Auto Backup + 过于宽泛的 FileProvider 配置 + 未混淆的 Release 构建，构成了一条从"设备/云端数据提取"到"APK 逆向分析"的完整攻击路径。对于存储宝宝照片、姓名、出生日期等高度敏感 PII 的应用，这些问题的修复具有紧迫性。

**建议优先执行以下 4 项修复（P0）：**
1. 修复 FileProvider path 配置以恢复相机/录像/录音功能
2. 集成 SQLCipher 加密 Room 数据库
3. 通过 dataExtractionRules 限制 Auto Backup 范围
4. 收紧 FileProvider cache-path 作用域

以上 4 项预计可在 2-3 个工作日内完成，将显著提升应用的安全性基线。