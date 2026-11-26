# 面对面同步「信任设备」实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在局域网面对面同步中加入双向信任设备白名单，首次配对可将对方保存为信任设备，之后同一对被信任设备同步时免输配对码，但仍保留每次人工接受确认。

**Architecture:** 新增独立 JSON 信任存储 `TrustedDeviceStore`；协议升级到 v2，把「请求同步」与「配对码校验」拆成 `Hello → PairCodeRequired → PairCodeProof → HelloAck`；被连接方先读取 `Hello` 再展示确认面板；同步引擎、ViewModel、Compose 页面按新状态机分步改造。

**Tech Stack:** Kotlin、Jetpack Compose、kotlinx.coroutines、org.json、kotlin-test/JUnit5。

**Spec:** `docs/superpowers/specs/2026-11-25-trusted-device-design.md`

---

## 文件结构

- 新建 `app/src/main/java/com/shiguang/baby/data/p2p/TrustedDeviceStore.kt`
  - `TrustedDevice` 数据模型、`TrustedDeviceStore` 接口、`TrustedDeviceCodec`、`FileTrustedDeviceStore`。
  - 只依赖 `java.io.File` 与 `org.json`，可直接 JVM 测试。
- 修改 `app/src/main/java/com/shiguang/baby/data/p2p/P2pProtocol.kt`
  - 协议版本 v2、新消息、错误码、`HelloAck.trustGranted`。
- 修改 `app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt`
  - 拆出 `readHello()`，改造 `runInitiator()` / `runResponder()`，新增 `reject()`。
- 修改 `app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncViewModel.kt`
  - 新增 `AwaitingPeer`、信任列表、握手前置读取、配对码异步提交。
- 修改 `app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncScreen.kt`
  - 信任列表、信任勾选框、已信任面板、等待页与错误文案。
- 修改 `app/src/main/java/com/shiguang/baby/ShiGuangApp.kt`
  - 创建并注入唯一 `FileTrustedDeviceStore`。
- 新建 `app/src/test/java/com/shiguang/baby/data/p2p/TrustedDeviceStoreTest.kt`
- 修改 `app/src/test/java/com/shiguang/baby/data/p2p/P2pProtocolTest.kt`
- 修改 `app/src/test/java/com/shiguang/baby/data/p2p/P2pSyncEngineTest.kt`

---

### Task 1: 信任设备存储

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/data/p2p/TrustedDeviceStore.kt`
- Test: `app/src/test/java/com/shiguang/baby/data/p2p/TrustedDeviceStoreTest.kt`

- [ ] **Step 1: 写失败测试**

```kotlin
class TrustedDeviceStoreTest {
    private fun newStore(): Pair<FileTrustedDeviceStore, File> {
        val dir = Files.createTempDirectory("trusted").toFile()
        val file = File(dir, "trusted_devices.json")
        return FileTrustedDeviceStore(file) to file
    }

    @Test
    fun `信任后可按设备 ID 查询并跨实例持久化`() {
        val (store, file) = newStore()
        assertTrue(store.trust("abc123", "Pixel 8", now = 100L))
        assertTrue(store.isTrusted("abc123"))
        assertEquals("Pixel 8", FileTrustedDeviceStore(file).find("abc123")?.displayName)
    }

    @Test
    fun `无效设备 ID 拒绝写入与匹配`() {
        val (store, _) = newStore()
        assertFalse(store.trust("", "x"))
        assertFalse(store.trust("unknown", "x"))
        assertFalse(store.trust("a".repeat(129), "x"))
        assertFalse(store.isTrusted("unknown"))
    }

    @Test
    fun `重复信任保留 trustedAt 并更新 lastSeenAt`() {
        val (store, _) = newStore()
        store.trust("abc", "旧名字", now = 100L)
        store.trust("abc", "新名字", now = 200L)
        val d = store.find("abc")!!
        assertEquals(100L, d.trustedAt)
        assertEquals(200L, d.lastSeenAt)
        assertEquals("新名字", d.displayName)
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew.bat --no-daemon testDebugUnitTest --tests "com.shiguang.baby.data.p2p.TrustedDeviceStoreTest"`
Expected: 编译失败，`FileTrustedDeviceStore` 未定义。

- [ ] **Step 3: 实现存储**

```kotlin
data class TrustedDevice(
    val deviceId: String,
    val displayName: String,
    val trustedAt: Long,
    val lastSeenAt: Long
)

interface TrustedDeviceStore {
    fun all(): List<TrustedDevice>
    fun find(deviceId: String): TrustedDevice?
    fun isTrusted(deviceId: String): Boolean
    fun trust(deviceId: String, displayName: String, now: Long = System.currentTimeMillis()): Boolean
    fun touch(deviceId: String, displayName: String, now: Long = System.currentTimeMillis()): Boolean
    fun remove(deviceId: String): Boolean
}

class FileTrustedDeviceStore(
    private val storeFile: File,
    private val onError: (Throwable) -> Unit = {}
) : TrustedDeviceStore {
    companion object {
        const val MAX_DEVICE_ID_LENGTH = 128
        fun normalizeId(raw: String): String = raw.trim().lowercase(Locale.ROOT)
        fun isValidDeviceId(raw: String): Boolean {
            val id = normalizeId(raw)
            return id.isNotEmpty() && id != "unknown" && id.length <= MAX_DEVICE_ID_LENGTH
        }
    }
    // all/find/trust/touch/remove 全部 synchronized(this)；
    // 写盘采用 .tmp + renameTo，失败回退直接写目标文件。
}
```

- [ ] **Step 4: 补齐容错测试**

覆盖：损坏 JSON 返回空列表、按 `lastSeenAt` 倒序、同一 ID 重复记录以后者为准、`touch` 不存在返回 false、`remove` 不存在返回 true。

- [ ] **Step 5: 运行测试**

Run: `./gradlew.bat --no-daemon testDebugUnitTest --tests "com.shiguang.baby.data.p2p.TrustedDeviceStoreTest"`
Expected: PASS。

- [ ] **Step 6: 提交**

```bash
git add app/src/main/java/com/shiguang/baby/data/p2p/TrustedDeviceStore.kt \
  app/src/test/java/com/shiguang/baby/data/p2p/TrustedDeviceStoreTest.kt
git commit -m "功能：新增局域网信任设备存储"
```

---

### Task 2: 协议 v2

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/P2pProtocol.kt`
- Test: `app/src/test/java/com/shiguang/baby/data/p2p/P2pProtocolTest.kt`

- [ ] **Step 1: 写失败测试**

```kotlin
@Test
fun `Hello v2 不含配对码`() {
    val msg = P2pMessage.Hello(P2P_PROTOCOL_VERSION, "Pixel", "id-1")
    assertEquals(msg, P2pProtocol.decode(P2pProtocol.encode(msg)))
    assertFalse(P2pProtocol.encode(msg).contains("pairCode"))
}

@Test
fun `配对码协商消息往返`() {
    val req = P2pMessage.PairCodeRequired(P2P_PROTOCOL_VERSION, "Pixel", "id-1")
    assertEquals(req, P2pProtocol.decode(P2pProtocol.encode(req)))
    val proof = P2pMessage.PairCodeProof("123456")
    assertEquals(proof, P2pProtocol.decode(P2pProtocol.encode(proof)))
}

@Test
fun `HelloAck 信任标记缺省 false`() {
    val decoded = P2pProtocol.decode(
        """{"t":"HelloAck","protocolVersion":2,"mediaIndexJson":"{}","deleteLogJson":"{}"}"""
    ) as P2pMessage.HelloAck
    assertFalse(decoded.trustGranted)
}
```

- [ ] **Step 2: 运行确认失败**

Expected: `Hello` 构造参数不匹配、`PairCodeRequired` 未定义。

- [ ] **Step 3: 实现协议改动**

```kotlin
const val P2P_PROTOCOL_VERSION = 2

data class Hello(val protocolVersion: Int, val deviceName: String, val deviceId: String)
data class PairCodeRequired(val protocolVersion: Int, val deviceName: String, val deviceId: String)
data class PairCodeProof(val pairCode: String)

data class HelloAck(
    /* 原有字段 */,
    val trustGranted: Boolean = false
)

const val ERR_VERSION = 1
const val ERR_PAIR_CODE = 2
const val ERR_REJECTED = 3
const val ERR_PROTOCOL = 4
```

`encode` / `decode` 补三个新消息与 `trustGranted`，缺失字段默认 `false`。

- [ ] **Step 4: 运行协议测试**

Expected: PASS。

- [ ] **Step 5: 提交**

```bash
git add app/src/main/java/com/shiguang/baby/data/p2p/P2pProtocol.kt \
  app/src/test/java/com/shiguang/baby/data/p2p/P2pProtocolTest.kt
git commit -m "协议：局域网同步升级到 v2 并支持信任设备握手"
```

---

### Task 3: 同步引擎握手改造

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt`
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/P2pConnection.kt`
- Test: `app/src/test/java/com/shiguang/baby/data/p2p/P2pSyncEngineTest.kt`

- [ ] **Step 1: 写首次配对勾选信任的失败测试**

```kotlin
@Test
fun `首次配对勾选信任后双方都保存对方`() = runBlocking {
    val (iConn, rConn) = pipePair()
    val iTrust = memoryTrustStore()
    val rTrust = memoryTrustStore()
    val iEngine = P2pSyncEngine(FakeStore(), iTrust)
    val rEngine = P2pSyncEngine(FakeStore(), rTrust)
    val rJob = async(Dispatchers.IO) {
        val hello = rEngine.readHello(rConn)
        rEngine.runResponder(
            rConn, hello, "R-Device", "r-id", trustRequested = true,
            onPairCode = {}, onAuthorized = {}
        )
    }
    val iResult = iEngine.runInitiator(
        iConn, "I-Device", "i-id",
        requestPairCode = { "123456" },
        onAuthorized = {},
        resolveConflicts = { emptyMap() }
    )
    assertEquals(P2pProgress.Done::class, iResult::class)
    assertEquals(P2pProgress.Done::class, rJob.await()::class)
    assertTrue(iTrust.isTrusted("r-id"))
    assertTrue(rTrust.isTrusted("i-id"))
}
```

- [ ] **Step 2: 运行确认失败**

Expected: 新签名未定义。

- [ ] **Step 3: 实现引擎**

```kotlin
class P2pSyncEngine(
    private val store: P2pLocalStore,
    private val trustedDevices: TrustedDeviceStore
)

suspend fun readHello(conn: P2pConnection): P2pMessage.Hello

suspend fun runInitiator(
    conn: P2pConnection,
    deviceName: String,
    deviceId: String,
    requestPairCode: suspend (PairCodeRequest) -> String,
    onAuthorized: () -> Unit,
    resolveConflicts: suspend (List<SyncConflict>) -> Map<String, String>
): P2pProgress

suspend fun runResponder(
    conn: P2pConnection,
    hello: P2pMessage.Hello,
    deviceName: String,
    deviceId: String,
    trustRequested: Boolean,
    onPairCode: (String) -> Unit,
    onAuthorized: () -> Unit
): P2pProgress

fun reject(conn: P2pConnection, message: String = "对方拒绝同步")
```

关键行为：
- `readHello()` 使用 `HELLO_TIMEOUT_MS = 10_000`，成功后恢复 `HANDSHAKE_TIMEOUT_MS`。
- 发起方先发 `Hello`；收到 `PairCodeRequired` 时计算 `wasTrusted`、清除陈旧信任、取码、发 `PairCodeProof`。
- 被连接方已信任时直接 `touch` 并发 `HelloAck(trustGranted=false)`；未信任时生成 6 位码、发 `PairCodeRequired`、校验 `PairCodeProof`。
- 只有信任落盘成功才回 `trustGranted=true`；发起方收到后才写对方信任。
- 原有快照交换、冲突、拉取、推送、删除逻辑保持不动。

- [ ] **Step 4: 补齐引擎用例**

至少覆盖：不勾选信任、已信任免码、反向免码、撤销信任触发 `wasTrusted=true`、拒绝、配对码错误、版本不一致、信任写失败仍完成同步。

- [ ] **Step 5: 运行引擎测试**

Run: `./gradlew.bat --no-daemon testDebugUnitTest --tests "com.shiguang.baby.data.p2p.P2pSyncEngineTest"`
Expected: PASS，原有媒体/宝宝/头像/删除测试不回归。

- [ ] **Step 6: 提交**

```bash
git add app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt \
  app/src/main/java/com/shiguang/baby/data/p2p/P2pConnection.kt \
  app/src/test/java/com/shiguang/baby/data/p2p/P2pSyncEngineTest.kt
git commit -m "功能：面对面同步支持信任设备免配对码"
```

---

### Task 4: ViewModel 状态机

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncViewModel.kt`

- [ ] **Step 1: 扩展状态**

```kotlin
enum class F2FPhase { Discovering, Connecting, AwaitingPeer, AwaitingAccept, Pairing, Syncing, Done, Failed }

data class FaceToFaceUiState(
    val trustedDevices: List<TrustedDevice> = emptyList(),
    val peerDeviceName: String? = null,
    val peerDeviceId: String? = null,
    val peerTrusted: Boolean = false,
    val peerTrustable: Boolean = false,
    val trustDevice: Boolean = true,
    val staleTrustCleared: Boolean = false,
    val pairCodeSubmitting: Boolean = false,
    /* 原有字段 */
)
```

- [ ] **Step 2: 改造被连接方流程**

```kotlin
val hello = runCatching { engine.readHello(conn) }
    .onFailure { /* 关闭连接、提示版本/超时、继续 accept 循环 */ }
    .getOrThrow()
val trusted = trustedDevices.isTrusted(hello.deviceId)
_uiState.update {
    it.copy(
        phase = F2FPhase.AwaitingAccept,
        peerDeviceName = hello.deviceName.ifBlank { "未知设备" },
        peerDeviceId = hello.deviceId,
        peerTrusted = trusted,
        peerTrustable = TrustedDeviceStore.isValidDeviceId(hello.deviceId),
        trustDevice = !trusted && TrustedDeviceStore.isValidDeviceId(hello.deviceId)
    )
}
```

用户拒绝时 `engine.reject(conn)` 并回发现页；接受后把勾选值传给 `runResponder`。

- [ ] **Step 3: 改造发起方流程**

建连成功后立即进入 `AwaitingPeer` 并调用 `runInitiator`；`requestPairCode` 回调切到 `Pairing` 并用 `CompletableDeferred` 等输入；提交后回 `AwaitingPeer` 展示「正在验证配对码…」；`onAuthorized` 切 `Syncing`。

- [ ] **Step 4: 信任列表**

初始化、`retry()`、会话结束后 `refreshTrustedDevices()`；`removeTrustedDevice()` 调 store 并刷新。

- [ ] **Step 5: 编译检查**

Run: `./gradlew.bat --no-daemon compileDebugKotlin`
Expected: 编译通过（页面尚未改造前允许 UI 引用错误，本步可与 Task 5 合并验证）。

---

### Task 5: Compose 页面

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncScreen.kt`

- [ ] **Step 1: 发现页信任列表**

在「发现的设备」与「或手动连接」之间加入：

```kotlin
if (state.trustedDevices.isNotEmpty()) {
    Text("已信任设备", style = MaterialTheme.typography.titleMedium)
    state.trustedDevices.forEach { device ->
        Row(/* 设备名 + #前8位 + 移除 */) { TextButton(onClick = { viewModel.removeTrustedDevice(device.deviceId) }) { Text("移除") } }
    }
}
```

- [ ] **Step 2: 确认面板**

未信任显示设备名、ID 前 8 位、`Checkbox`「信任此设备，下次无需配对码」；已信任显示「已信任设备 · 本次无需配对码」；无效 ID 隐藏勾选框并提示无法保存信任。

- [ ] **Step 3: 新增 AwaitingPeer 页**

展示「等待对方确认…」、对端名称、`pairCodeSubmitting` 时的「正在验证配对码…」。

- [ ] **Step 4: Pairing 页**

追加「配对码 3 分钟内有效」；`staleTrustCleared` 时提示「对方已取消信任，需要重新配对」；6 位才可提交。

- [ ] **Step 5: 编译**

Run: `./gradlew.bat --no-daemon compileDebugKotlin`
Expected: PASS。

---

### Task 6: 应用装配、文档与验证

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ShiGuangApp.kt`
- Modify: `AGENTS.md`
- Modify: `docs/design/DESIGN_SYSTEM.md`
- Modify: `docs/prd/PRD.md`

- [ ] **Step 1: 装配 store**

```kotlin
lateinit var trustedDeviceStore: TrustedDeviceStore
    private set

trustedDeviceStore = FileTrustedDeviceStore(File(filesDir, "sync/trusted_devices.json")) { error ->
    android.util.Log.e("ShiGuangApp", "信任设备写盘失败", error)
}
p2pSyncEngine = P2pSyncEngine(p2pLocalStore, trustedDeviceStore)
```

- [ ] **Step 2: 更新文档**

- `AGENTS.md`：架构树补 `TrustedDeviceStore`；同步机制补协议 v2 与免配对码语义。
- `docs/design/DESIGN_SYSTEM.md`：面对面同步阶段补信任列表、勾选框、`AwaitingPeer`。
- `docs/prd/PRD.md`：F-21 / AC-26 补信任设备验收。

- [ ] **Step 3: 全量单测（ASCII 路径）**

```powershell
powershell -NoProfile -Command "subst S: 'C:\AI\giuhub\拾光'"
cd S:\
./gradlew.bat --no-daemon testDebugUnitTest
```

Expected: BUILD SUCCESSFUL，全部测试通过。

- [ ] **Step 4: 构建**

```powershell
$env:JAVA_HOME="C:\AI\Android\JDK"
$env:ANDROID_HOME="C:\AI\Android\SDK"
./gradlew.bat assembleDebug
```

Expected: BUILD SUCCESSFUL。

- [ ] **Step 5: 提交**

```bash
git add ShiGuangApp.kt AGENTS.md docs/design/DESIGN_SYSTEM.md docs/prd/PRD.md
git commit -m "文档：补充信任设备与协议 v2 说明"
```

---

## 验收清单

- [ ] 首次配对勾选信任：双方保存对方，反向同步免码。
- [ ] 首次配对不勾选：双方不保存，下一次仍要配对码。
- [ ] 已信任会话仍弹「接受同步」，不静默同步。
- [ ] 移除信任后对方再连入需要配对码，并提示已取消信任。
- [ ] 拒绝、配对码错误、版本不一致均不写信任。
- [ ] 信任文件损坏不崩溃，退化为每次配对。
- [ ] 现有媒体、宝宝信息、头像、删除传播、冲突裁决测试全部通过。
