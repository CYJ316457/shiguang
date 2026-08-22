package com.shiguang.baby.ui.p2p

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.data.p2p.DeviceNames
import com.shiguang.baby.data.p2p.LocalAddresses
import com.shiguang.baby.data.p2p.NsdDiscoverer
import com.shiguang.baby.data.p2p.P2pClient
import com.shiguang.baby.data.p2p.P2pConnection
import com.shiguang.baby.data.p2p.P2pDevice
import com.shiguang.baby.data.p2p.P2pProgress
import com.shiguang.baby.data.p2p.P2pServer
import com.shiguang.baby.data.p2p.P2pSyncEngine
import com.shiguang.baby.data.p2p.P2pSyncSummary
import com.shiguang.baby.domain.sync.SyncConflict
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class F2FPhase {
    Discovering,        // 广播+扫描+手动入口
    Connecting,         // 已点击设备/输入地址，建立 TCP
    AwaitingAccept,     // 被连接方：确认弹窗 + 显示配对码
    Pairing,            // 发起方：输入配对码
    Syncing,
    Done,
    Failed
}

data class FaceToFaceUiState(
    val phase: F2FPhase = F2FPhase.Discovering,
    val devices: List<P2pDevice> = emptyList(),
    val localAddress: String = "",
    val serverPort: Int = 0,
    val myDeviceName: String = "",
    val manualHost: String = "",
    val manualPort: String = "",
    val awaitAccepted: Boolean = false,      // 被连接方：用户已接受，显示配对码等待对方输入
    val pairCode: String? = null,            // 被连接方：接受后生成显示
    val pairCodeInput: String = "",          // 发起方输入
    val progress: P2pProgress = P2pProgress.Idle,
    val conflicts: List<SyncConflict> = emptyList(),
    val summary: P2pSyncSummary? = null,
    val errorMessage: String? = null
)

class FaceToFaceSyncViewModel(
    app: Application,
    private val engine: P2pSyncEngine
) : AndroidViewModel(app) {

    private val nsd = NsdDiscoverer(app)
    private val server = P2pServer()
    private val deviceId = android.provider.Settings.Secure.getString(
        app.contentResolver, android.provider.Settings.Secure.ANDROID_ID
    ) ?: "unknown"
    private val myDeviceName = DeviceNames.generate(Build.MODEL ?: "Android")

    private val _uiState = MutableStateFlow(FaceToFaceUiState(myDeviceName = myDeviceName))
    val uiState: StateFlow<FaceToFaceUiState> = _uiState.asStateFlow()

    private var listenJob: Job? = null
    private var acceptJob: Job? = null
    private var syncJob: Job? = null
    private var pendingConn: P2pConnection? = null // 发起方：已建立、待输入配对码的连接
    private var activeConn: P2pConnection? = null  // 当前同步会话使用的连接（responder accept 到的 / initiator 建立的）

    // 被连接方：用户「接受/拒绝」的应答通道
    private var acceptance: CompletableDeferred<Boolean>? = null
    // 发起方：逐项冲突裁决结果的提交通道
    private var conflictResolution: CompletableDeferred<MutableMap<String, String>>? = null
    private val conflictChoices = mutableMapOf<String, String>()

    init {
        startListening()
        // 引擎进度实时映射到界面；仅在同步阶段传播，避免上一会话的终态进度串扰新会话
        viewModelScope.launch {
            engine.progress.collect { p ->
                _uiState.update { s -> if (s.phase == F2FPhase.Syncing) s.copy(progress = p) else s }
            }
        }
        viewModelScope.launch {
            nsd.registrationError.collect { err ->
                if (!err.isNullOrBlank()) _uiState.update { it.copy(errorMessage = err) }
            }
        }
    }

    /** 启动服务端监听 + NSD 广播与发现；监听就绪后才启动 accept 循环。 */
    private fun startListening() {
        listenJob = viewModelScope.launch {
            val port = withContext(Dispatchers.IO) {
                runCatching { server.start(P2pServer.DEFAULT_PORT) }.getOrDefault(-1)
            }
            if (port > 0) {
                nsd.startRegister(myDeviceName, port, deviceId)
                val ip = withContext(Dispatchers.IO) { LocalAddresses.get().firstOrNull().orEmpty() }
                _uiState.update {
                    it.copy(serverPort = port, localAddress = if (ip.isBlank()) "" else "$ip:$port")
                }
                startAcceptLoop() // 必须在监听建立后启动，否则 accept 会因未监听立即抛错退出
            } else {
                _uiState.update {
                    it.copy(errorMessage = "本机服务启动失败，仍可连接对方但不可被发现")
                }
            }
            nsd.discover(deviceId).collect { devices ->
                _uiState.update { it.copy(devices = devices) }
            }
        }
    }

    // 服务端 accept 循环：每 accept 到一个连接 -> AwaitingAccept；接受后内联跑完 responder 会话，
    // 会话期间不再 accept（单连接独占，双机互点时后到方连接失败可重试）
    private fun startAcceptLoop() {
        acceptJob = viewModelScope.launch {
            while (isActive) {
                val conn = try {
                    server.accept()
                } catch (_: Exception) {
                    break // 服务端已 stop（取消/重试）或 IO 异常
                }
                activeConn = conn
                _uiState.update {
                    it.copy(phase = F2FPhase.AwaitingAccept, awaitAccepted = false, pairCode = null, errorMessage = null)
                }
                val deferred = CompletableDeferred<Boolean>()
                acceptance = deferred
                val accepted = try {
                    deferred.await() // 挂起直到用户点「接受/拒绝」
                } catch (_: Exception) {
                    runCatching { conn.close() }
                    break
                }
                acceptance = null
                if (!accepted) {
                    runCatching { conn.close() }
                    activeConn = null
                    _uiState.update { it.copy(phase = F2FPhase.Discovering) }
                    continue
                }
                // 接受后才生成配对码（肩窥窗口最小化）；保持 AwaitingAccept 让配对码持续可见，
                // 待对方配对验证通过（onPaired）再切入 Syncing
                val code = generatePairCode()
                _uiState.update { it.copy(awaitAccepted = true, pairCode = code) }
                val result = engine.runResponder(conn, code, myDeviceName, deviceId) {
                    _uiState.update {
                        it.copy(phase = F2FPhase.Syncing, progress = P2pProgress.Idle, errorMessage = null)
                    }
                }
                applyEngineResult(result, conn)
            }
        }
    }

    fun respondAcceptance(accepted: Boolean) {
        acceptance?.complete(accepted)
        acceptance = null
    }

    /** 发起方：点击发现的设备。 */
    fun connectDevice(device: P2pDevice) = connectTo(device.host, device.port)

    /** 发起方：手动输入地址连接。 */
    fun connectManual() {
        val host = _uiState.value.manualHost.trim()
        val port = _uiState.value.manualPort.trim().toIntOrNull() ?: return
        connectTo(host, port)
    }

    private fun connectTo(host: String, port: Int) {
        if (host.isBlank() || port <= 0) return
        // 除初始发现与失败态外的任何相位都意味着已有连接/会话在途，禁止再发起
        if (_uiState.value.phase !in listOf(F2FPhase.Discovering, F2FPhase.Failed)) return
        viewModelScope.launch {
            _uiState.update { it.copy(phase = F2FPhase.Connecting, errorMessage = null) }
            val conn = try {
                P2pClient.connect(host, port)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        phase = F2FPhase.Discovering,
                        errorMessage = "连接失败：${e.message ?: "无法连接"}"
                    )
                }
                return@launch
            }
            pendingConn?.let { runCatching { it.close() } } // 覆盖前关旧连接，防泄漏
            pendingConn = conn
            _uiState.update { it.copy(phase = F2FPhase.Pairing) }
        }
    }

    fun updateManualHost(v: String) = _uiState.update { it.copy(manualHost = v) }
    fun updateManualPort(v: String) = _uiState.update { it.copy(manualPort = v) }

    fun updatePairCodeInput(v: String) = _uiState.update {
        it.copy(pairCodeInput = v.filter { c -> c.isDigit() }.take(6))
    }

    /** 发起方：输入配对码后开始同步。 */
    fun startInitiatorSync() {
        val conn = pendingConn ?: return
        if (_uiState.value.phase != F2FPhase.Pairing) return // 会话守卫：双机互点时先到先得
        val code = _uiState.value.pairCodeInput
        if (code.length != 6) {
            _uiState.update { it.copy(errorMessage = "请输入 6 位配对码") }
            return
        }
        activeConn = conn
        pendingConn = null
        syncJob = viewModelScope.launch {
            _uiState.update {
                it.copy(phase = F2FPhase.Syncing, progress = P2pProgress.Idle, errorMessage = null)
            }
            val result = engine.runInitiator(conn, code, myDeviceName, deviceId) { conflicts ->
                conflictChoices.clear()
                _uiState.update { it.copy(conflicts = conflicts) }
                val deferred = CompletableDeferred<MutableMap<String, String>>()
                conflictResolution = deferred
                val choices = deferred.await() // 挂起直到 UI 逐项裁决完毕
                conflictResolution = null
                choices
            }
            applyEngineResult(result, conn)
        }
    }

    /** 冲突裁决（发起方 UI 调用；keep 为 P2pProtocol.KEEP_LOCAL / KEEP_PEER）。 */
    fun resolveConflict(uuid: String, keep: String) {
        conflictChoices[uuid] = keep
        _uiState.update { s -> s.copy(conflicts = s.conflicts.filterNot { it.uuid == uuid }) }
        if (_uiState.value.conflicts.isEmpty()) {
            conflictResolution?.complete(conflictChoices)
        }
    }

    fun cancel() {
        syncJob?.cancel()
        acceptJob?.cancel()
        listenJob?.cancel()
        runCatching { pendingConn?.close() }
        runCatching { activeConn?.close() }
        pendingConn = null
        activeConn = null
        acceptance = null
        conflictResolution = null
        nsd.stopRegister()
        nsd.stopDiscover()
        server.stop() // 关闭 ServerSocket 以解除 accept() 阻塞
        _uiState.update { it.copy(phase = F2FPhase.Failed, errorMessage = "已取消") }
    }

    fun retry() {
        syncJob?.cancel()
        acceptJob?.cancel()
        listenJob?.cancel()
        runCatching { pendingConn?.close() }
        runCatching { activeConn?.close() }
        pendingConn = null
        activeConn = null
        acceptance = null
        conflictResolution = null
        conflictChoices.clear()
        nsd.stopRegister()
        nsd.stopDiscover()
        server.stop()
        _uiState.value = FaceToFaceUiState(myDeviceName = myDeviceName)
        startListening()
    }

    private fun applyEngineResult(result: P2pProgress, conn: P2pConnection?) {
        _uiState.update { state ->
            when (result) {
                is P2pProgress.Done -> state.copy(
                    phase = F2FPhase.Done,
                    summary = result.summary,
                    progress = result,
                    conflicts = emptyList()
                )
                is P2pProgress.Failed -> state.copy(
                    phase = F2FPhase.Failed,
                    errorMessage = result.message,
                    progress = result,
                    conflicts = emptyList()
                )
                else -> state
            }
        }
        // 只清属于本会话的连接，避免误清新会话已占用的引用
        if (pendingConn === conn) pendingConn = null
        if (activeConn === conn) activeConn = null
    }

    private fun generatePairCode(): String {
        val sb = StringBuilder()
        repeat(6) { sb.append((0..9).random()) }
        return sb.toString()
    }

    override fun onCleared() {
        nsd.stopRegister()
        nsd.stopDiscover()
        server.stop()
        runCatching { pendingConn?.close() }
        runCatching { activeConn?.close() }
        super.onCleared()
    }

    class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val app = ShiGuangApp.instance
            return FaceToFaceSyncViewModel(app, app.p2pSyncEngine) as T
        }
    }
}
