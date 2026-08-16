# 面对面同步设计（两台手机局域网直连）

## 目标

两台手机在局域网内（同一 Wi-Fi，或一台开热点另一台连接）不经过任何云端、不需要百度账号，直接互相同步全部数据：媒体文件（照片/视频/音频）、备注、宝宝信息、头像，并让「删除」在两台设备间真正生效。同步由用户在两台手机上手动发起，过程可见、可取消。

## 背景与现状

- 项目已有百度网盘云同步（OAuth + 双向合并 + 冲突二选一），本功能是第二条通道，与云端通道共存，共享同一套合并语义。
- 数据层已为同步备好：两表均有 `uuid`（唯一身份）、`createdAt/updatedAt`、`contentHash`（MD5）、`syncDirty`；Repository 有 `upsertFromSync()`、`getByUuid()`、`computeContentHash()`。
- 现有缺口（本设计一并解决）：删除不同步（无墓碑机制，删掉的条目会被再次同步回来）；头像文件不同步。
- 项目无 Nearby/蓝牙/NSD/Socket 相关代码，本功能全新实现。

## 范围

### 做

- 设置页新增「面对面同步」入口，新页面承载发现、配对、同步、冲突处理全流程。
- NSD 自动发现同一局域网内的对方设备；热点等组播受限场景提供手动输入 `IP:端口` 兜底。
- 双向差量同步：新增/修改的媒体与元数据、宝宝信息、头像；删除双向生效。
- 冲突沿用现有语义：元数据 LWW 自动合并；媒体内容双方都改、宝宝出生日期不同 → 会话内二选一。
- 删除日志机制，并由百度网盘通道同步消费（补齐云端通道删除不同步的缺口）。
- 传输进度、取消、失败恢复。

### 不做（本期范围外）

- 自动后台同步（检测到对方在线自动同步）。
- 蓝牙、二维码扫码配对。
- 百度网盘通道的头像同步（仅本通道传头像）。
- 超过 2 台设备的并发仲裁（两两顺序同步天然支持多设备）。
- 断点续传（同步幂等，中断后重新发起即可继续差量）。

## 总体架构

新增 `data/p2p/` 与 `ui/p2p/` 两个包，依赖注入沿用 `ShiGuangApp.onCreate()` 手动装配。

| 组件 | 职责 |
| --- | --- |
| `NsdDiscoverer` | 封装 `NsdManager`：注册 `_shiguang._tcp.` 服务广播自己；发现并解析对端，以 `Flow<List<P2pDevice>>` 输出在线设备 |
| `P2pServer` | 持有 `ServerSocket`（随机端口，端口随 NSD 注册），接受单个连接，收发帧 |
| `P2pClient` | 发起 Socket 连接（NSD 解析出的地址或手动输入地址），收发帧 |
| `FrameCodec` | 帧编解码：`4 字节长度 + 1 字节类型 + payload`；类型分 JSON 文本帧与二进制块帧 |
| `P2pProtocol` | 消息类型定义与 JSON 编解码（org.json），含协议版本常量 |
| `P2pSyncEngine` | 同步编排：握手 → 交换索引与删除日志 → 合并 → 互传文件 → 应用 → 完成 |
| `DeleteLogStore` | 删除日志持久化与 TTL 管理 |
| `FaceToFaceSyncScreen` + `FaceToFaceSyncViewModel` | 页面状态机与 UI |

复用现有资产：

- 合并算法复用 `SyncMerger` 的规则（按 uuid 对齐、LWW 元数据、contentHash 冲突）。
- 索引与宝宝信息复用 `SyncPackageCodec` 的 JSON 格式（`SyncMediaEntry`、`SyncBaby`）。
- 远端数据落地复用 `MediaRepository.upsertFromSync()`、`BabyRepository.upsertFromSync()`。
- 下载文件命名复用 `MediaFileHelper` 的 `SYNC_<uuid>.<ext>` 规则。
- 同步结果复用 `SyncResultNotifier` / 首页同步状态 UI。

## 发现与配对

两台手机均打开「面对面同步」页，页面同时启动广播（NSD 注册）与扫描（NSD 发现），设备列表显示对方（设备名 `拾光·<Build.MODEL>`）。页面底部始终显示本机 `IP:端口`（枚举 `NetworkInterface` 取局域网 IPv4），供热点等 NSD 失效场景下对方手动输入。

1. 发起方在列表点击对方设备名（或选择「手动连接」输入 `IP:端口`），建立 TCP 连接，自己即客户端，对方即服务端。
2. 服务端弹确认框：「<发起方设备名> 请求同步」，确认后生成并显示 6 位数字配对码（60 秒有效）。
3. 发起方输入配对码，随握手帧发送；服务端校验，错误 3 次断开连接。
4. 双端确认 + 配对码校验，防止误连与局域网内无关设备接入。

同步语义上双方对等：连接有客户端/服务端之分，数据交换始终双向。

## 传输协议

单条 TCP 连接上的请求-响应式帧交换。帧头：`int32 payload 长度 + int8 类型`，payload 上限 1MB（二进制块 ≤512KB），超长帧视为协议错误断开。

消息类型（JSON 帧除注明外均为文本）：

| 消息 | 方向 | 内容 |
| --- | --- | --- |
| `HELLO` | 双向 | 协议版本、设备名、deviceId、配对码 |
| `HELLO_ACK` | 双向 | 本机 `baby.json` + `media_index.json` + 删除日志 + 头像元信息 + 本机剩余存储空间 |
| `FILE_REQUEST` | 请求→提供方 | uuid 列表（媒体或 `baby-avatar`） |
| `FILE_META` | 提供方→请求方 | 单文件元信息（uuid、mime、size、contentHash） |
| `FILE_CHUNK` | 提供方→请求方 | 二进制块帧（≤512KB） |
| `FILE_END` | 提供方→请求方 | 单文件结束，触发校验 |
| `CONFLICT_CHOICE` | 双向 | 冲突项裁决结果（保留本机/保留对方），触发对应方向传输；裁决为"对方版本胜出"时，接收方同时清除自己删除日志中对应条目 |
| `DONE` | 双向 | 全部交换完成 |
| `CANCEL` | 双向 | 用户取消或不可恢复错误 |
| `ERROR` | 双向 | 错误码 + 中文描述 |

五个阶段：

1. **握手**：客户端发 `HELLO`，服务端校验配对码与协议版本；版本不匹配互发 `ERROR` 后断开（提示对方升级 App）。
2. **交换**：互发 `HELLO_ACK`（索引 + 删除日志 + 头像元信息）。
3. **合并**：各自在本地跑合并（见下节），得到四个清单：待拉取、待推送、待删除、冲突。
4. **传输**：两个方向交错进行，由 `P2pSyncEngine` 统一调度（先拉取后推送，再按 `CONFLICT_CHOICE` 补传）；文件落盘到临时文件 `SYNC_<uuid>.tmp`，`FILE_END` 后校验 contentHash，通过才移入正式目录并入库。
5. **完成**：互发 `DONE`，双方各自发 `SyncResultEvent`，首页状态 UI 复用展示。

## 合并算法与删除同步

### 合并（复用现有规则）

把对方索引视作"远端索引"，逐 uuid 对齐：

- 仅本机有 → 推送；仅对方有 → 拉取。
- 双方都有：`contentHash` 相同 → 元数据 LWW（`updatedAt` 新者胜，含 note、takenAt）；hash 不同 → 媒体内容冲突，进冲突清单。
- 宝宝信息：`birthDate` 不同 → 冲突；其余字段 LWW。
- 头像：作为固定 uuid `baby-avatar` 的特殊条目参与，hash 不同以 `updatedAt` 新者胜（图片无元数据编辑场景，不设人工冲突）。

### 删除日志

- 存储：`filesDir/sync/delete_log.json`，内容 `Map<uuid, deletedAtMillis>`。`MediaRepository.deleteById/deleteByIds` 内部统一追加（防遗漏）。宝宝信息单行、不涉及。
- **局域网通道**：`HELLO_ACK` 交换日志。应用规则：uuid 在对方删除日志中——本地条目不存在或无未同步修改（非 dirty）→ 删除本地；本地有未同步修改（dirty）→ 保留本地胜出，并告知对方清除该条目。
- **百度通道适配（小幅）**：`SyncCoordinator` 合并时，本地删除日志中的 uuid 若远端仍存在 → 删除远端文件、从 `media_index.json` 剔除并重发 manifest；远端也已不存在 → 清除该日志条目。**已知限制**：百度通道不传播墓碑——纯百度多设备场景下，未执行删除的设备会在下次同步时把条目重新上传（复活）；与局域网通道配合使用时删除持久（局域网同步让对方也应用删除并记录日志）。完整墓碑传播（删除日志上传网盘、各设备合并消费）列为后续增强。
- 清理时机：该 uuid 在所有参与过的通道均已确认不存在后清除；30 天 TTL 兜底清理。

## 冲突处理

- 元数据冲突（备注、拍摄时间等）：LWW 自动合并，不提示。
- 媒体内容冲突、宝宝出生日期冲突：**必须在本会话内解决**（会话断开后拿不到对方数据，这是与百度通道"事后处理"的关键差异）。同步到冲突阶段暂停，逐项弹窗二选一（「保留本机」/「保留对方」，文案沿用现有冲突弹窗），随 `CONFLICT_CHOICE` 帧告知对方并当场完成对应方向的文件传输。
- 用户对单个冲突长时间不选择：保持等待，页面常亮提示；任一方退出页面即发 `CANCEL`。

## 页面状态机（FaceToFaceSyncViewModel）

```
Discovering（广播+扫描，设备列表 / 手动连接入口）
  → Connecting（点击设备或输入地址后）
  → AwaitingAccept（服务端确认 + 显示配对码 / 客户端等待对方确认）
  → Pairing（客户端输入配对码）
  → Syncing（阶段：Exchanging → Merging → Transferring(进度) → Applying → Finishing）
  → ConflictResolving（会话内二选一，可多次）⇄ Syncing
  → Done（结果摘要：上传 N、下载 N、删除 N、冲突 N）| Failed（中文原因 + 重试）
任意态 → Cancelled（用户取消，回 Discovering）
```

设置页入口位于「百度网盘同步」按钮下方，样式一致；页面同步期间持有 `FLAG_KEEP_SCREEN_ON`。

## 错误处理

- 连接失败/超时（10 秒）/中途断开：双方回到 `Discovering`，提示重试。已完成并 apply 的差量保留——同步幂等，下次继续。
- 哈希校验失败：重传该文件一次，再失败记为错误项并继续其余文件，结果摘要中列明。
- 磁盘不足：传输前汇总待传输总量与两端剩余空间（通过 `HELLO_ACK` 携带对方剩余空间），任一端不足则提示并中止。
- 任何一帧解析失败或超长：视为协议错误，发 `ERROR` 并断开。
- 系统杀进程/页面销毁：socket 关闭即对端断开，双方自动走失败路径。

## 安全

- 威胁模型：同一局域网内的无关设备。防御：双端人工确认 + 6 位配对码（60 秒有效、限 3 次）+ 服务端只接受单连接。
- 传输为明文 TCP（帧协议非 HTTP，不受全局 `usesCleartextTraffic=false` 约束）。不做传输层加密，宝宝照片的局域网内抓包风险可接受；如后续需要，可在握手阶段协商对称密钥，列为增强项。

## 权限与依赖

- 零新增第三方依赖：NSD 与 Socket 均为平台 API，JSON 用 org.json。
- 零新增权限：`NsdManager` 注册/发现不需要运行时权限；现有 `INTERNET` 已覆盖 Socket。
- `AndroidManifest.xml` 无改动。

## 验证

- JVM 单元测试：`FrameCodec` 编解码往返与超长帧拒绝；合并算法含删除规则（对方删除 + 本地干净 / 对方删除 + 本地 dirty）；`DeleteLogStore` 追加、确认清除、TTL；配对码校验（错误计数、过期）。
- 若既有 Kotlin/AGP 测试运行时类路径问题再次出现，至少执行测试源集编译与 `assembleDebug`。
- 模拟器实测（两台 AVD）：`adb -s emulator-5554 forward tcp:<port> tcp:<port>` 后，另一台以手动连接模式连 `10.0.2.2:<port>` 打通数据链路；验证新增、修改、删除、冲突四条路径与取消/断开恢复。
- 真机实测：两台手机同一 Wi-Fi 走 NSD 全流程；一台开热点走手动连接流程。
