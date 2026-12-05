# 下雪背景实施记录

在首页 `PullToRefreshBox` 内用 `SnowfallBox` 包裹时间轴。媒体卡按 UUID 接雪，日分组按日期接雪。自由落雪在背景绘制，雪帽绘制在 Card 圆角裁切外侧，随卡片一起滚动和缩放。

- [x] 从 ASCII 盘符 `S:` 运行基线 `testDebugUnitTest`。
- [x] 在 `ui/components/snow` 实现纯 Kotlin 落雪和顶部高度场，验证首个落点、上限、重采样和遮挡。
- [x] 实现 Compose 容器、圆角雪帽绘制、子组件登记与离屏缓存，在首页时间轴启用。
- [x] 从 `S:` 执行 `testDebugUnitTest assembleDebug`：31 个测试套件、206 项测试全部通过，无跳过。积雪模型 7 项，离屏缓存 2 项。
- [x] 构建 `1.0.46` 调试包（versionCode 47）。
- [x] 在独立 API 35 模拟器安装最终包，确认版本 `1.0.46 / 47`；浅色、深色均能看到分组卡与单图卡顶部积雪，积满后不碰月龄标签。
- [x] 验证单指滚动和点击照片进入全屏预览；检查运行日志，无 `AndroidRuntime` 崩溃。
- [x] 将 `animator_duration_scale` 设为 0，两张间隔 1 秒的截图 SHA-256 相同，动态雪停止、页面内容保留。
- [x] `apksigner verify --verbose` 验证调试包签名通过。

## 设备证据

- [浅色积雪](../verification/snow-final-light.png)
- [深色积雪](../verification/snow-final-dark.png)
- [滚动后的新卡片](../verification/snow-final-scroll.png)
- [点击照片后的预览](../verification/snow-final-preview.png)
- [关闭动画，截图 A](../verification/snow-final-paused-a.png) / [截图 B](../verification/snow-final-paused-b.png)

两张暂停截图 SHA-256 均为 `BEA7195535B448FB846F8980E984DD3583276852D271D7E5C104068B617E3F06`。

设备数据为隔离模拟器内的测试数据。未对中端真机额外帧耗时做测量，P95 增量不超过 2ms 仍为设计目标；分屏、双指缩放和列表位置动画尚需后续专项设备验收。
