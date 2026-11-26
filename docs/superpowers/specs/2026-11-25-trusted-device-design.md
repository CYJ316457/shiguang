# 面对面同步「信任设备」增量设计（免配对码）

## 1. 背景与目标

现有面对面同步每次都要由被连接方生成 6 位配对码、发起方输入，两台常用设备反复同步时操作繁琐。

本设计在现有局域网同步之上增加「信任设备」：

- 首次配对时，被连接方可勾选「信任此设备」；
- 配对成功后，双方各自持久化对方的设备身份；
- 之后任一方发起，被连接方确认后不再要求配对码；
- 每次同步仍保留被连接方的「接受 / 拒绝」确认，不做静默自动同步。

本设计是增量能力，不改变现有同步语义：媒体、宝宝信息、头像、删除日志、冲突裁决与文件传输流程均沿用原实现。

## 2. 范围

### 做

- 新增 `TrustedDeviceStore`，以本地 JSON 文件持久化信任设备。
- 协议升级到 v2：拆分「请求同步」与「配对码校验」，支持已信任设备直接授权。
- 首次配对增加「信任此设备」勾选项，默认勾选。
- 信任关系双向建立：被连接方保存发起方，发起方在收到 `trustGranted=true` 后保存被连接方。
- 发现页展示信任设备列表，支持移除。
- 处理拒绝、配对码错误、协议版本不一致、信任撤销后的降级重配对。
- 更新协议、存储、引擎与页面测试。

### 不做

- 不做随机令牌、HMAC 或证书等强身份认证；本期只做 `deviceId` 白名单。
- 不做后台自动同步、靠近自动连接。
- 不做信任关系云端/百度网盘同步，信任只存在本机。
- 不做信任过期、自动清理、按设备分配权限。
- 不做超过两台设备的并发仲裁；仍是两两顺序同步。
- 不为 v1 客户端保留兼容握手分支；v1 与 v2 不互通。
- 不改变媒体合并、删除传播、冲突裁决和文件传输协议。

## 3. 现状与关键改造点

当前流程：

1. 两端进入页面后启动 `P2pServer`、NSD 注册与发现。
2. 发起方建立 TCP 连接，进入 `Pairing`，用户输入配对码。
3. 被连接方 `accept()` 后进入 `AwaitingAccept`，此时尚未读取 `Hello`。
4. 被连接方用户接受后生成配对码，调用 `P2pSyncEngine.runResponder()`。
5. `runResponder()` 读取 `Hello`，校验协议版本与 `pairCode`，通过后发 `HelloAck`。
6. 发起方收到 `HelloAck`，再发自己的 `HelloAck`，双方进入快照交换与传输。

新增信任后，被连接方必须在确认面板中展示：

- 对方设备名；
- 对方设备 ID 前 8 位；
- 对方是否已在信任列表中。

因此被连接方必须在弹出确认前读取并解析 `Hello`。这是本功能对现有流程最大的结构性调整。

主要涉及文件：

- `data/p2p/P2pProtocol.kt`
- `data/p2p/P2pSyncEngine.kt`
- `data/p2p/TrustedDeviceStore.kt`（新增）
- `ui/p2p/FaceToFaceSyncViewModel.kt`
- `ui/p2p/FaceToFaceSyncScreen.kt`
- `ShiGuangApp.kt`
- `app/src/test/java/com/shiguang/baby/data/p2p/` 下相关测试

## 4. 信任模型与安全边界

### 4.1 信任关系

- 信任关系是双向的：首次配对勾选信任后，双方都保存对方。
- 授权判定只发生在被连接方：被连接方检查自己的信任列表，决定本次是否需要配对码。
- 发起方的信任列表不参与本次授权，只影响它作为被连接方时的未来会话。
- 每次会话仍必须由被连接方用户手动点「接受同步」。信任只免除配对码，不免除人工确认。
- 信任在「配对/授权成功」时建立，不要求后续文件同步成功。同步中途失败不回滚信任。

### 4.2 安全边界

`deviceId` 取自 Android `ANDROID_ID`，会出现在 NSD 服务名中，局域网内其他设备可以看到，也可以伪造。

因此本功能的定位是**便利性白名单，不是身份认证**：

- 保留每次人工确认；
- 确认面板展示设备名和 ID 前 8 位，供用户目视核对；
- 不提供「静默同步」或「自动接受」；
- 设备名同样可伪造，只作为辅助信息。

后续若需要更强安全性，可另立设计加入随机设备令牌或挑战应答；本期明确不做。

### 4.3 撤销语义

- 移除信任只影响本机：本机不再自动认可对方的入站连接。
- 对方可能仍保留对本机的信任。下次对方连本机时，本机会要求配对码；对方收到 `PairCodeRequired` 后清除本地对本机的信任，回退到配对流程。
- 如果移除方主动连接对方，对方仍可能因自己的信任列表而免码。这是「移除只作用于本机入站授权」的预期行为，不在本期做双向撤销广播。

## 5. 信任设备存储

### 5.1 数据模型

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
```

字段含义：

- `deviceId`：完整设备 ID，落盘主键，读写前统一 `trim().lowercase(Locale.ROOT)`。
- `displayName`：最近一次握手看到的设备名；空白时规范为「未知设备」，最长保留 64 个字符。
- `trustedAt`：首次建立信任的时间，后续更新不覆盖。
- `lastSeenAt`：最近一次成功授权/识别到该设备的时间，用于列表排序。

`all()` 按 `lastSeenAt` 倒序返回；相同时间按 `deviceId` 升序，保证 UI 与测试稳定。

### 5.2 文件格式

路径：`filesDir/sync/trusted_devices.json`

```json
{
  "devices": [
    {
      "deviceId": "a1b2c3d4e5f60718",
      "displayName": "拾光·Pixel 8",
      "trustedAt": 1760000000000,
      "lastSeenAt": 1760000000000
    }
  ]
}
```

不加密：文件只包含设备标识、名称和时间，不包含媒体内容或密钥。

### 5.3 读写与容错

- 全进程只创建一个 `TrustedDeviceStore` 实例，由 `ShiGuangApp` 装配；实例内 `synchronized` 串行化读写。
- 写盘复用 `DeleteLogStore` 的原子写方式：先写 `trusted_devices.json.tmp`，再 `renameTo` 目标文件；重命名失败时回退为直接写目标文件。
- 文件不存在、JSON 损坏、字段类型异常：`all()` 返回空列表，不崩溃；通过 `onError` 回调记录日志。
- 空 `deviceId`、`deviceId == "unknown"` 或长度超过 128 字符视为无效：不写入、不匹配。这样异常设备不会共用同一个信任身份；此类设备仍可同步，但每次需要配对码。
- 同一 `deviceId` 重复出现时按最后一条有效记录为准；`trust()` 对已存在设备只更新名称与 `lastSeenAt`，保留原 `trustedAt`。
- `touch()` 只更新已存在条目，不存在或写失败返回 `false`；`remove()` 对不存在的设备视为成功，不写盘。
- 写失败时 `trust()` / `touch()` / `remove()` 返回 `false`；调用方不得把未落盘的信任当作成功。

### 5.4 设备身份

沿用现有 `Settings.Secure.ANDROID_ID` 作为完整设备 ID，并保持非空兜底。由于 `TrustedDeviceStore` 拒绝 `"unknown"`，即使极端情况下拿不到 Android ID，也只会退化为每次配对，不会产生错误信任。

## 6. 协议 v2

### 6.1 版本与错误码

```kotlin
const val P2P_PROTOCOL_VERSION = 2

const val ERR_VERSION = 1
const val ERR_PAIR_CODE = 2
const val ERR_REJECTED = 3
const val ERR_PROTOCOL = 4
```

`ERR_PROTOCOL` 用于握手阶段收到非法/非预期消息；`ERR_VERSION` 用于协议版本不一致或握手超时。

消息类型名与 JSON 字段名保持现有风格。新增字段对旧解码器是未知字段；新解码器对缺失字段使用默认值。

### 6.2 消息变更

| 消息 | 方向 | 变更 |
| --- | --- | --- |
| `Hello` | 发起方 → 被连接方 | 移除 `pairCode`；保留 `protocolVersion`、`deviceName`、`deviceId` |
| `PairCodeRequired` | 被连接方 → 发起方 | 新增；告知发起方本次需要配对码，并携带被连接方身份 |
| `PairCodeProof` | 发起方 → 被连接方 | 新增；提交 6 位配对码 |
| `HelloAck` | 双向 | 新增 `trustGranted: Boolean`，缺省 `false` |
| `Err` | 双向 | 新增错误码 `ERR_REJECTED`、`ERR_PROTOCOL` |

`PairCodeRequired` 字段：

```json
{
  "t": "PairCodeRequired",
  "protocolVersion": 2,
  "deviceName": "拾光·Pixel 8",
  "deviceId": "a1b2c3d4e5f60718"
}
```

`PairCodeProof` 字段：

```json
{
  "t": "PairCodeProof",
  "pairCode": "123456"
}
```

`HelloAck` 新增字段：

```json
{
  "t": "HelloAck",
  "trustGranted": true
}
```

`trustGranted` 只在被连接方发出的第一份 `HelloAck` 中有意义：

- `true`：被连接方已成功把发起方写入信任列表，发起方应保存被连接方；
- `false`：本次没有新建立信任（首次未勾选、已信任会话、或写盘失败）。

发起方随后发送的 `HelloAck` 中该字段固定为 `false`，不参与逻辑。

### 6.3 与 v1 的差异

- v1 的 `Hello` 带 `pairCode`，v2 不再携带。
- v1 没有 `PairCodeRequired` / `PairCodeProof`。
- v2 被连接方在展示确认面板前读取 `Hello`；v1 被连接方在用户接受后才读取。
- 两端版本不一致时，能读到 `Hello` 的一方发送 `Err(ERR_VERSION, "协议版本不一致，请双方升级 App")` 并断开。

## 7. 握手流程

### 7.1 首次配对并勾选信任

```text
A（发起方）                         B（被连接方）
    | TCP connect                        |
    |--- Hello(v2, name, id) ----------->|
    |                                    | 读取 Hello，检查版本
    |                                    | 未信任 -> 展示确认面板 + 勾选框
    |                                    | 用户接受，勾选“信任此设备”
    |<-- PairCodeRequired(name, id) -----|
    | 展示配对码输入页                    | 生成并展示 6 位配对码
    |--- PairCodeProof(code) ----------->|
    |                                    | 校验配对码
    |                                    | trust(A) 成功
    |<-- HelloAck(trustGranted=true) ----|
    | trust(B)                           |
    |--- HelloAck(trustGranted=false) -->|
    |<========== 正常同步 ==============>|
```

关键顺序：

1. B 先完成配对码校验，再写信任；写成功后才能在 `HelloAck` 中返回 `trustGranted=true`。
2. A 只有收到 `trustGranted=true` 才写 B 的信任；写失败只记录日志，不阻断同步。
3. 双方信任写入都是「尽力而为」；任一端写失败，下次会因 B 未信任而自动回退到配对码流程。

### 7.2 首次配对但不勾选信任

```text
A --- Hello ---------------------------> B
B 展示确认面板（勾选框未勾选）
B 用户接受
A <-- PairCodeRequired ---------------- B
A --- PairCodeProof -------------------> B
B 校验通过，但不写信任
A <-- HelloAck(trustGranted=false) ----- B
A 不写信任
正常同步
```

未勾选时双方都不建立信任，下一次仍需要配对码。

### 7.3 已信任设备

```text
A --- Hello ---------------------------> B
B 读取 Hello，查到 A 已信任
B 展示确认面板：“已信任设备，本次无需配对码”
B 用户接受
B touch(A)
A <-- HelloAck(trustGranted=false) ----- B
A 若本地已有 B 则 touch(B)
正常同步
```

- 已信任路径不生成、不展示配对码。
- 被连接方仍需点「接受同步」。
- `touch()` 更新 `lastSeenAt` 和显示名；写失败不阻断同步。
- 反向发起（B 连 A）时，A 查自己的信任列表，同理免码。

### 7.4 信任撤销后的回退

场景：B 移除了对 A 的信任，A 仍以为 B 信任自己。

```text
A --- Hello ---------------------------> B
B 查信任列表：未信任
B 用户接受
A <-- PairCodeRequired ---------------- B
A 清除本地对 B 的信任（若存在）
A 展示配对码输入页
A --- PairCodeProof -------------------> B
B 校验通过
B 若勾选信任 -> trust(A)，HelloAck(trustGranted=true)
B 若未勾选   -> HelloAck(trustGranted=false)
```

- `PairCodeRequired` 是发起方清除陈旧信任的信号。
- 若 A 原本信任 B，UI 可提示「对方已取消信任，需要重新配对」；该提示不阻塞流程。
- 重新勾选信任后，双方重新建立信任。

### 7.5 拒绝、配对码错误、版本不一致

**被连接方拒绝**

```text
B 用户点“拒绝”
B --- Err(ERR_REJECTED, "对方拒绝同步") -> A
B 关闭连接，回到发现页
A 显示“对方拒绝同步”，进入 Failed
```

拒绝不改变任何一端的信任列表。

**配对码错误**

```text
A --- PairCodeProof(错误码) -----------> B
B --- Err(ERR_PAIR_CODE, "配对码错误") -> A
双方关闭连接并失败
```

- 配对码只校验一次，错误即断开，与现有实现一致。
- 配对码错误时不写任何信任。
- 用户可重新发起连接，重新生成配对码。

**协议版本不一致**

- 被连接方在读取 `Hello` 后、展示确认面板前检查版本；不一致立即回 `Err(ERR_VERSION)` 并关闭。
- 发起方在收到 `HelloAck` / `PairCodeRequired` 时再次校验版本。
- 双方错误文案统一为「协议版本不一致，请双方升级 App」。

**超时**

- 被连接方 `accept()` 后读取 `Hello` 的超时：10 秒。新版本发起方连接后立即发送 `Hello`，10 秒足够；旧版本发起方在输入配对码前不发送 `Hello`，会被超时关闭。关闭前尽力发送 `Err(ERR_VERSION, "握手超时，请确认双方已升级到最新版本")`，旧版发起方若随后仍能写入并读到该 `Err`，可以看到升级提示；否则表现为连接失败。这是 v1 流程的固有限制。
- 被连接方等待 `PairCodeProof` 的超时：180 秒；等待用户接受本身没有额外的服务端计时，受发起方 180 秒等待窗口约束。
- 发起方等待对方确认/等待 `HelloAck` 的超时：180 秒。
- 传输阶段沿用现有 30 秒帧间超时。
- 配对码展示文案提示「3 分钟内有效」，与 180 秒等待窗口一致。

## 8. 状态机与页面

### 8.1 F2FPhase

在现有枚举上新增 `AwaitingPeer`，保留 `AwaitingAccept` 作为被连接方确认阶段：

```text
发起方：
Discovering -> Connecting -> AwaitingPeer
                  |              |-- HelloAck -> Syncing
                  |              |-- PairCodeRequired -> Pairing -> AwaitingPeer -> Syncing
                  |              |-- Err -> Failed
                  |              |-- 超时/断开 -> Failed

被连接方：
Discovering -> AwaitingAccept
                  |-- 已信任 + 接受 -> Syncing
                  |-- 未信任 + 接受 -> 展示配对码 -> Syncing
                  |-- 拒绝 -> Discovering
                  |-- 握手版本/协议/超时失败 -> Discovering（页面提示）
                  |-- 配对码错误/断开 -> Failed（可重试）
```

`Connecting` 只表示 TCP 建连；建连成功后立即进入 `AwaitingPeer` 并发送 `Hello`。

### 8.2 页面状态字段

`FaceToFaceUiState` 增加/调整：

- `trustedDevices: List<TrustedDevice>`：发现页信任列表。
- `peerDeviceName: String?`：当前对端名称，UI 展示最多 64 字符。
- `peerDeviceId: String?`：当前对端完整 ID；UI 只展示前 8 位。
- `peerTrusted: Boolean`：被连接方看到的对方是否已信任。
- `trustDevice: Boolean`：被连接方确认面板的勾选状态，默认 `true`。
- `awaitAccepted: Boolean`：被连接方已接受，正在展示配对码。
- `pairCode: String?`：被连接方生成的配对码。
- `pairCodeInput: String`：发起方输入。
- `pairCodeSubmitting: Boolean`：发起方已提交、等待 `HelloAck`，用于 `AwaitingPeer` 展示「正在验证配对码…」。
- `errorMessage: String?`：现有字段，补充拒绝/版本/超时文案。

### 8.3 发现页

在现有「发现的设备」与手动连接之间增加「已信任设备」区块：

- 有信任设备时显示，按 `lastSeenAt` 倒序；
- 每行展示设备名、`#` + 设备 ID 前 8 位、「移除」按钮；
- 移除后立即刷新列表，不弹二次确认（误删可通过重新配对恢复）；
- 无信任设备时不显示该区块。

手动连接入口、本机地址展示、NSD 发现逻辑保持不变。

### 8.4 被连接方确认面板

沿用现有 `AwaitingAccept` 页面内面板，改为根据 `peerTrusted` 展示两种形态。

未信任：

```text
「拾光·Pixel 8」请求同步
设备 ID：a1b2c3d4（前 8 位）
[✓] 信任此设备，下次无需配对码
[接受同步] [拒绝]
```

已信任：

```text
「拾光·Pixel 8」请求同步
设备 ID：a1b2c3d4（前 8 位）
已信任设备 · 本次无需配对码
[接受同步] [拒绝]
```

- 勾选框只在未信任时显示，默认勾选。
- 若对端 `deviceId` 无效（空/`unknown`/超长），不显示勾选框，按未信任处理，并在面板中提示「该设备无法保存信任，本次仍需配对码」。
- 用户点接受后，勾选值被固定；未信任时生成配对码并显示，已信任时直接进入同步。
- 接受后仍停留在 `AwaitingAccept` 展示配对码，直到收到有效 `PairCodeProof` 或失败。

### 8.5 发起方等待页

`AwaitingPeer`：

- 文案「等待对方确认…」；
- 若已知对端名称则展示；
- 可取消/返回，关闭连接并结束本次会话。

### 8.6 发起方配对码页

`Pairing`：

- 文案「输入对方手机上显示的 6 位配对码」；
- 说明「配对码 3 分钟内有效」；
- 输入框只保留数字、最多 6 位；
- 按钮「开始同步」在 6 位时可用；
- 提交后进入 `AwaitingPeer`，显示「正在验证配对码…」；
- 若本次是因为对方撤销信任而进入，追加提示「对方已取消信任，需要重新配对」。

### 8.7 完成与失败页

- 完成页沿用现有摘要。
- 失败页优先展示 `Err.message`；无消息时按错误码兜底：
  - `ERR_REJECTED` → 「对方拒绝同步」；
  - `ERR_VERSION` → 「协议版本不一致，请双方升级 App」；
  - `ERR_PAIR_CODE` → 「配对码错误，请重新连接」；
  - `ERR_PROTOCOL` → 「连接协议异常，请确认双方已升级」；
  - 等待超时 → 「等待对方确认超时」；
  - 连接中断 → 「对方已断开连接」。

## 9. 组件改造

### 9.1 TrustedDeviceStore

新增 `data/p2p/TrustedDeviceStore.kt`：

- `TrustedDevice` 数据类；
- `TrustedDeviceStore` 接口；
- `FileTrustedDeviceStore` 文件实现；
- JSON 编解码独立成 `TrustedDeviceCodec`，便于测试；
- 依赖 `org.json` 与 `java.io.File`，不依赖 Android Context，可直接 JVM 测试。

### 9.2 P2pSyncEngine

`P2pSyncEngine` 构造增加 `TrustedDeviceStore` 依赖，新增/调整以下入口：

```kotlin
data class PairCodeRequest(
    val peer: P2pMessage.PairCodeRequired,
    val wasTrusted: Boolean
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

suspend fun reject(conn: P2pConnection, message: String = "对方拒绝同步")
```

职责划分：

- `P2pConnection` 增加 `HELLO_TIMEOUT_MS = 10_000`；现有 `HANDSHAKE_TIMEOUT_MS = 180_000` 与 `TRANSFER_TIMEOUT_MS = 30_000` 不变。
- `readHello()`：设置 10 秒读超时，读取并解析 `Hello`，校验协议版本；成功后恢复 180 秒握手超时。版本不一致时发送 `Err(ERR_VERSION, "协议版本不一致，请双方升级 App")`；超时时尽力发送 `Err(ERR_VERSION, "握手超时，请确认双方已升级到最新版本")`；收到非 `Hello`/非法消息时尽力发送 `Err(ERR_PROTOCOL, "连接协议异常，请确认双方已升级到最新版本")`；随后抛出协议异常。
- `runInitiator()`：发送 `Hello`；处理 `PairCodeRequired`（清除前计算 `wasTrusted`，清除本地陈旧信任，回调 UI 取配对码，发送 `PairCodeProof`，等待 `HelloAck`）；处理已信任 `HelloAck`；`trustGranted=true` 时 `trust(responder)`，否则若本地已存在则 `touch(responder)`；调用 `onAuthorized` 后进入现有快照交换。
- `runResponder()`：基于 `hello` 与本地信任列表决定路径；已信任则刷新 `touch` 并发送 `HelloAck(trustGranted=false)`；未信任则生成配对码、发送 `PairCodeRequired`、回调 `onPairCode`、等待 `PairCodeProof`，校验通过后按 `trustRequested` 写信任并发 `HelloAck`；调用 `onAuthorized` 后进入现有 serve 循环。
- `reject()`：发送 `Err(ERR_REJECTED)` 并关闭连接，供被连接方用户拒绝时调用。

现有 `runInitiator` 中的快照构建、合并、冲突、拉取、推送、`Done` 逻辑保持不动，只替换握手前置段。

### 9.3 FaceToFaceSyncViewModel

- 使用 `viewModelScope` 在 `accept()` 后调用 `readHello()`，再设置 `AwaitingAccept`；`readHello()` 抛出版本/协议/超时异常时关闭连接、回到 `Discovering` 并展示对应中文提示，继续 accept 循环；
- 用户接受时把勾选值作为 `trustRequested` 交给 `runResponder()`；拒绝时不启动 responder 会话；
- 用户拒绝时调用 `engine.reject()`，回到 `Discovering`；
- 发起方建连成功后立即启动 `runInitiator()`，通过 `requestPairCode` 回调切换到 `Pairing`，用 `PairCodeRequest.wasTrusted` 决定是否展示「对方已取消信任」提示，并 `CompletableDeferred` 等用户提交；旧的 `pendingConn` / 「先输入配对码再开始同步」前置逻辑移除；
- `onPairCode` 更新被连接方的 `pairCode` / `awaitAccepted`；
- `onAuthorized` 把页面切到 `Syncing`，保证进度事件只在正确阶段展示；
- 进入发现页、`retry()`、移除信任后调用 `refreshTrustedDevices()`，在 `Dispatchers.IO` 从共享 store 重新读取列表；
- 现有 `cancel()` / `onCleared()` 继续关闭 socket、取消协程、停止 NSD 与服务端。

### 9.4 FaceToFaceSyncScreen

- 发现页新增信任列表与移除按钮；
- `AwaitingAccept` 根据 `peerTrusted` 展示已信任/未信任两种面板；
- 新增 `AwaitingPeer` 等待页；
- `Pairing` 增加有效期提示与提交中状态；
- 失败文案按错误码映射；
- 其余同步进度、冲突弹窗、完成页沿用现有实现。

### 9.5 ShiGuangApp

- 创建唯一的 `FileTrustedDeviceStore(File(filesDir, "sync/trusted_devices.json"))`；
- 注入 `P2pSyncEngine`；
- 暴露给 `FaceToFaceSyncViewModel.Factory`，确保 UI 与引擎使用同一实例；
- 写盘失败用 `android.util.Log.e` 记录，文案与 `DeleteLogStore` 装配方式一致。

## 10. 错误处理

| 场景 | 处理 |
| --- | --- |
| 信任文件不存在/损坏 | 视为空列表，不崩溃；下次写信任时覆盖 |
| 信任写盘失败 | 同步继续，`trustGranted=false`；下次重新配对 |
| 拒绝同步 | 发送 `ERR_REJECTED`，被连接方回发现页，发起方显示拒绝 |
| 配对码错误 | 发送 `ERR_PAIR_CODE`，双方失败，不写信任 |
| 配对码超时 | 被连接方失败并断开；发起方提交时失败或收到断开 |
| `Hello` 超时/非法 | 尽力发送 `ERR_VERSION` / `ERR_PROTOCOL`，关闭连接，继续 accept，不进入确认页 |
| 协议版本不一致 | 发送 `ERR_VERSION`，提示双方升级 |
| 等待确认超时 | 发起方失败「等待对方确认超时」 |
| 会话中途断开 | 沿用现有失败与重试逻辑，已应用的差量保留 |
| 设备 ID 为空/`unknown`/超长 | 不建立信任，仍可每次配对同步 |

## 11. 兼容性

- v2 与 v1 不互通，这是有意的破坏性升级。
- v2 发起方 → v1 被连接方：v2 立即发送 `Hello`；v1 在用户接受后读取 `Hello`，检测到版本不一致并回 `ERR_VERSION`，双方能看到升级提示。
- v1 发起方 → v2 被连接方：v1 在输入配对码前不发送 `Hello`；v2 被连接方等待 10 秒后尽力发送 `ERR_VERSION` 再关闭。v1 发起方若之后仍能写入并读到该 `Err`，会显示升级提示；否则表现为连接失败。这是 v1 流程的固有限制，本期不做兼容层。
- 发布说明与页面提示应明确「两台设备都需要升级到支持信任设备的版本」。

## 12. 测试与验收

### 12.1 JVM 单元测试

`TrustedDeviceStoreTest`：

- 新增、查询、重复信任、`touch`、移除；
- 跨实例持久化；
- 损坏 JSON 返回空列表；
- 空白/`unknown` 设备 ID 拒绝；
- 同一设备重复写入保留 `trustedAt`；
- 排序稳定。

`P2pProtocolTest`：

- v2 `Hello` 往返（无 `pairCode`）；
- `PairCodeRequired`、`PairCodeProof` 往返；
- `HelloAck.trustGranted` 往返与缺省 `false`；
- `ERR_REJECTED` / `ERR_PROTOCOL` 往返；
- 旧 JSON 缺字段时解码不崩溃。

`P2pSyncEngineTest`：

- 首次配对勾选信任：双方信任 store 均有对方；
- 首次配对不勾选：双方均无信任；
- 已信任会话：不触发配对码回调，`onAuthorized` 正常触发；
- 反向已信任会话：发起方/被连接方角色互换仍免码；
- 撤销信任：被连接方未信任时发 `PairCodeRequired`，回调 `wasTrusted=true`，发起方清除旧信任并重新配对；
- 拒绝：发起方收到 `ERR_REJECTED`，双方不写信任；
- 配对码错误：双方失败，不写信任；
- 版本不一致：发起方失败，被连接方拒绝握手并提示升级；
- 信任写失败：`HelloAck.trustGranted=false`，同步仍完成；
- 现有媒体/宝宝/头像/删除/冲突测试全部保持通过。

### 12.2 构建与单测

测试必须在 ASCII 路径下运行：

```powershell
powershell -NoProfile -Command "subst S: 'C:\AI\giuhub\拾光'"
cd S:\
./gradlew.bat --no-daemon testDebugUnitTest
```

构建：

```powershell
$env:JAVA_HOME="C:\AI\Android\JDK"
$env:ANDROID_HOME="C:\AI\Android\SDK"
./gradlew.bat assembleDebug
```

### 12.3 双机手动验收

1. 首次配对勾选信任：双方信任列表出现对方；反向再次同步无需配对码，但仍出现接受确认。
2. 首次配对不勾选：双方信任列表为空；再次同步仍要求配对码。
3. 已信任设备：确认面板显示「已信任设备 · 本次无需配对码」。
4. 移除信任：对方再次连入时要求配对码；发起方提示已取消信任；重新勾选后恢复免码。
5. 拒绝同步：发起方看到「对方拒绝同步」，无信任写入。
6. 配对码错误：双方失败，无信任写入，可重新发起。
7. 版本不一致：v2 发起方连 v1 被连接方确认升级提示；v1 发起方连 v2 被连接方按兼容性说明表现为超时/连接失败，服务端提示可能版本过旧。
8. 手动 IP 连接（热点场景）同样支持信任与免码。
9. 杀掉 App 重启后信任列表仍在。
10. 手动破坏 `trusted_devices.json` 后启动不崩溃，列表为空，配对仍可用。
11. 回归现有媒体、宝宝信息、头像、删除传播与冲突裁决。

模拟器可用 `adb -s emulator-5554 forward tcp:17520 tcp:17520`，另一台手动连接 `10.0.2.2:17520`；真机优先验证同 Wi-Fi NSD 路径与热点手动连接路径。

## 13. 文档更新

实现时同步更新：

- `AGENTS.md`：架构树补充 `TrustedDeviceStore`；面对面同步条目说明「配对码 + 信任设备白名单，仍逐次确认」；补充协议 v2。
- `docs/design/DESIGN_SYSTEM.md`：面对面同步页面阶段描述补充信任列表、勾选框与 `AwaitingPeer`。
- `docs/prd/PRD.md`：F-21 / AC-26 补充信任设备与免配对码验收。

## 14. 风险与后续

- **deviceId 可伪造**：本期接受；靠逐次人工确认和设备名/ID 展示降低误连风险。
- **撤销不是双向广播**：移除方主动连接对方时，对方仍可能免码；后续可增加撤销消息或信任版本号。
- **旧版本兼容不对称**：v1 发起方连 v2 被连接方通常表现为超时/连接失败（尽力返回升级提示）；发布时强调双端升级。
- **陈旧信任条目**：设备重置/换机后旧 ID 会留在列表，需要用户手动移除；本期不做 TTL。
- **信任写失败自愈**：通过 `trustGranted=false` 与下次配对码回退，不引入额外补偿协议。

后续增强（不在本期）：

- 随机设备令牌 + 挑战应答，替代可伪造的 `deviceId` 白名单；
- 信任关系加密云同步；
- 信任有效期与自动清理；
- 二维码/近场配对；
- 传输层加密。
