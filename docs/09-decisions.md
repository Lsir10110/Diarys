# 09　决策记录与官方资料

[入口](README.md) · 初版制定于 2026-12-15。这个文件说明哪些是产品决定，哪些是平台事实。资料只供开发查阅，安装后的应用无需访问这些地址。

## 1. 有取舍的决策

| 编号 | 建议基线 | 收益与代价 | 何时重新讨论 |
|---|---|---|---|
| D01 | 运行时零网络权限，系统选择器手动交换 | 飞行模式可用，设备丢失不能从服务端恢复 | 明确需要跨设备同步时重新定义冲突和隐私模型 |
| D02 | minSdk 26、单模块、手动构造注入 | 初期维护简单，老于 Android 8.0 的设备暂不支持 | 目标手机低于 26，或编译与多人协作需要拆模块 |
| D03 | Room 管 SQLite，图片为不可变私有文件 | 事务可靠、图片可去重，需要处理文件与库间中断 | 引入视频、动图或要求保留无损原片 |
| D04 | 输入时独立草稿，完成才改原文 | 放弃编辑安全，需维护并发版号和草稿入口 | 需要版本历史、实时协作或富文本时设计新模型 |
| D05 | 一本书是快照 | 书能独立于原文长期存在，删除日记后仍有书中副本 | 用户需要跟随原文更新或删除所有关联副本 |
| D06 | 备份 v1 为未加密 ZIP，恢复只入空库 | 格式易验证，拿到文件即可阅读，已有资料不能合并 | 若隐私威胁包括他人获取导出文件，应在发布前优先调整加密范围 |
| D07 | V1 无额外数据库加密和独立应用锁 | 避免在没确定恢复方式时因密钥丢失导致全库不可读。设备被解锁后内容可能被查看 | 使用者需要隐私保险箱时，先定义口令、忘记口令、换机、附件与缩略图保护，再落技术方案 |
| D08 | 回收站手动永久删除，长文按实际字形分页 | 避免自动过期和换屏丢位置，容量需提醒，分页需真机测试 | 引入保留周期、分卷、整书打印或电子出版格式 |
| D09 | 先做一种装帧和真实翻页 | 较早验证本产品最不确定的交互。暂不承诺同时落地三套 UI | 通过 T03，再选主风格、纸纹与资源许可方案 |
| D10 | 首版采用参考稿 01「山信」的布局、色板、字体层级与品牌区布局，品牌文字为「素记」；先做浅色主题与系统字体 | 视觉方向提前定稿，避免三套皮肤拖慢功能开发；系统字体细节随设备变化，暂不支持换肤与深色模式 | 需要换肤、深色或像素级字体一致时；T03 仍负责翻页手感验证 |
| D11 | 应用名称与首页品牌字统一为「素记」；首页不使用参考稿的朱砂印「记」 | 桌面、系统与应用内品牌一致；减少两个名称并存的歧义 | 需要品牌副标、印章元素或换肤时，再单独设计 |
| D12 | 翻页默认使用折线反射（FOLD）；帧预算不足时降级为裁剪平移（FLAT），系统禁用/减少动画时直接切页 | 保留折痕观感；真机 120 Hz 下 FOLD P95 10.78 ms、FLAT 9.27 ms，两者均满足门槛；代价是折痕绘制更复杂，且需要后续自动判定 | T15 接入正式分页、图片缓存或扩展低端设备时重新评估 |
| D13 | T04 先提供手动保存的最小编辑器，直接写正式 ENTRY；草稿、防抖、中文组合输入状态机与恢复按 T05 叠加 | 快速验证时间线、详情、分页、日期模型与「保存后重启仍在」；代价是返回前需确认放弃且无草稿恢复，T05 替换输入层 | T05 开始时 |
| D14 | T05 用 `TextFieldState` 与 composition 观察实现 600 ms 防抖、3 s 最长写入间隔的独立草稿；草稿按 `draft_id` 单写队列，完成或另存时才提交为正式 ENTRY；原文冲突按 `base_revision` 守卫并提示另存新篇 | 进程被杀后恢复到最后成功落盘的版本，原文不会被旧草稿覆盖；代价是维护会话、迟到回调与失败回滚逻辑 | 引入版本历史、实时协作或富文本时重新设计 |
| D15 | T06 使用系统选图，API 26–27 用 AndroidX ExifInterface 1.4.2 读取 JPEG 方向，API 28 起使用 ImageDecoder | API 26 平台读取固定 EXIF 样本时方向为 0。改用 AndroidX 后，八种方向的四角颜色与宽高在两台模拟器均正确。应用离线运行，Room 保持 v2 | 新增输入格式或更换图片解码器时复测 A10、A11 |
| D16 | T10 完整备份只从新建的 SAF 目标写起，写完立即回读校验；最近校验时间单独持久化，不保存外部文件路径。TXT 导入总是新建独立草稿，导出仅正文；恢复写回正式库留给 T11 | 失败时只清理本次新建文件，永远不会误删既有备份；验证状态不含失效路径，TXT 误操作不覆盖原文；代价是每次恢复都需重新选择文件 | 引入自动备份位置、加密备份或跨设备同步时重新评估 |
| D17 | T11 完整恢复只写回空库：校验并预览确认后，先同卷移动图片，再用单事务复制六张正式表；事务或提交前失败删除本次新建图片文件，已有数据时返回 NOT_EMPTY，提交开始后不可取消 | 已有资料绝不覆盖或合并，失败不会留下半成品；代价是恢复不能增量合并，必须从空库开始 | 引入加密备份、增量合并、跨设备差异恢复时重新评估 |

D11 由用户于 2026-12-16 确认：应用名与首页品牌字统一为「素记」，首页不再显示朱砂印「记」。

D09 原约定“通过 T03，再选主风格”，已由用户于 2026-12-16 提前以 D10 落实；T03 的翻页可行性验证不变。视觉规则见 [10 视觉风格基线](10-style.md)，T01 验证记录见 [11 验证记录](11-verification.md)。

D12 依据用户 Xiaomi 2407FRK8EC（Android 16，120 Hz）Release 测试包数据于 2026-12-16 确定：FOLD/FLAT 各连续翻页 100 次，>50 ms 帧均为 0%。证据与采集注意见 [11 验证记录](11-verification.md) 的 T03 章节。

D13 于 2026-12-16 为 T04 确定：T04 的创建/编辑仅保留标题、正文、日期、时间四个输入与手动保存，校验、revision 守卫和日期模型按 [01](01-scope.md)、[04](04-editor.md) 实现；草稿、防抖、中文组合输入与恢复不在 T04 范围，按 T05 接入。实际验证范围见 [11 验证记录](11-verification.md) 的 T04 章节。

D14 于 2026-12-16 为 T05 确定：输入唯一可编辑源是 `TextFieldState`，组合输入期间暂缓自动保存，提交后立即落盘；自动保存按 600 ms 停写与 3 s 最长间隔取先到，放弃只删除当前草稿，完成与另存新篇在事务中改写原文并保留标签/图片。真实中文拼音组合、语音输入法替换与 IME 撤销在无中文输入法的模拟器上未自动验证，列为未执行，验证范围见 [11 验证记录](11-verification.md) 的 T05 章节。


D16 于 2026-12-17 为 T10 确定：备份导出使用 CreateDocument 产生的新目标，失败和取消只删除本次目标；写出成功后通过 SAF 回读并执行完整校验，成功才更新最近校验时间，不持久化文件 Uri。TXT 交换只导入新草稿或导出正文，不覆盖已有日记。验证范围见 [11 验证记录](11-verification.md) 的 T10 章节。

D17 于 2026-12-17 为 T11 确定：恢复使用现有归档校验器先把内容解到独立临时库，展示摘要并经用户确认后才改动正式库；正式提交在维护锁和写锁内完成，先同卷移动图片，再在单事务中复制六表，失败回滚并删除本次新建文件。非空本机数据一律返回 NOT_EMPTY，不能用恢复覆盖或合并；设置偏好不在备份内。验证范围见 [11 验证记录](11-verification.md) 的 T11 章节。

D18 于 2026-12-17 为 T11.1 确定：导出回读必须把本次写出的 `ManifestV1` 与回读校验得到的清单完整比对，不一致按校验失败处理；TXT 空内容判定把空白字符与剩余 `U+FEFF` 一并视为空；草稿箱预览先 `ltrim` 再截断 96 个 UTF-16 单元；恢复剩余空间只计尚未占用的数据库/日志增长，容量预警覆盖记录文件 80% 阈值并以计数扫描得到记录字节。验证范围见 [11 验证记录](11-verification.md) 的 T11.1 章节。

D19 于 2026-12-17 为 T13 确定：第四个根标签由「收藏」改为「书架」，「收藏」保留为首页与「我的」进入的独立子页；书架按 `created_ms`、`id` 倒序列书，书籍详情只读展示封面、篇数/图片数、成书时间、目录与取自 `PROGRESS` 锚点的「上次读到第 N 章」，本任务不写锚点。选篇只列活动正式日记，按日期、分钟、id 升序稳定游标分页（每页 60），可按日期范围与标签筛选；默认按该顺序收录，可在已选中上移/下移重排；书名 trim 后 1–40 字且不含换行/制表符，封面仅 `CLOTH`、`CLOTH_GREEN`、`CLOTH_RED`，至少 1 篇、最多 365 篇、不可重复。成书在 WriteGate 与单事务内完成：先核对每篇来源仍为未删除的 ENTRY、非草稿且 `revision` 与选择时一致，并在注入 `AssetStore` 时核对原图存在、可读、长度与 SHA-256 摘要；再按选定顺序写入独立 `CHAPTER` 快照（新 ID、`source_id` 记原 ID、`ordinal` 从 0 连续，正文与日期/时间/时区/地点/心情原样复制，收藏清零、`revision` 为 1），复制标签与图片引用；复制数量以重新查询的实际结果核对，不采用 `INSERT … SELECT` 的返回值，提交前再复核章节数与顺序，任一失败整体回滚。改名只更新书名；删书在事务内删除书籍行（级联删除章节及其标签、图片关联与锚点），提交后复查并回收不再被引用的图片与资产，原日记不受影响；原文已永久删除时界面警示可能失去最后副本。数据库仍为 v2，无新增依赖与权限。验证范围见 [11 验证记录](11-verification.md) 的 T13 章节。

D20 于 2026-12-17 为 T14 确定：阅读器从独立 `CHAPTER` 快照读取正文，用 `TextMeasurer`/`TextLayoutResult` 实际排版并按 UTF-16 内容坐标生成 `PageSlice`；`block=0` 为正文偏移，图片逐张独占一页且 `block=position+1`、`offset16=0`，失效图片保留同尺寸占位；标题与日期占首屏标题区。翻页与目录跳转落定后写 `PROGRESS`，封面与末页保留上次正文位置；恢复时按章节与包含锚点的页定位（锚点恰在页边界取后页，正文尾端取最后一个包含该段文字的页）。字号三档存于 DataStore，不随系统字体缩放。`BOOKMARK` 写入与连续阅读归 T16，拖动翻页/折痕渲染归 T15。验证范围见 [11 验证记录](11-verification.md) 的 T14 章节。

D21 于 2026-12-17 为 T15 确定：正式阅读器接入 T03 的 `TurnRules`/`TurnGestureTracker`/`TurnPlaybackState`，用虚拟翻页槽位（0=上一章末页/封面，1..N=本章页，N+1=下一章首页/末页）承接跨章拖动；拖动、回弹、取消与连点只改动画进度，动画落定才改已确认页并写 `PROGRESS`，封面与末页不写。`ReaderViewModel` 缓存最近三章内容并预取前后章，`ReaderChapterLayout` 的 `ChapterLayoutCache` 缓存最近三章布局；图片只在已确认页、相邻候选页与首尾槽位需要时加载一次，拖动期间不解码、不查库、不重排。翻页默认 `FOLD`（折痕附近 12–28 dp 分 8 条渐变窄带，背面镜像并铺纸色，纸纹用可平铺的 `ImageShader` 低透明度叠加），连续 3 帧超过 20 ms 时降级 `FLAT`，系统动画缩放为 0 时直接切页；`ON_STOP` 取消在途手势与动画且不写进度。连续滚动降级、屏幕阅读器连续模式与 `BOOKMARK` 归 T16。验证范围见 [11 验证记录](11-verification.md) 的 T15 章节。

D22 于 2026-12-17 为 T16 确定：每本书最多一个 `BOOKMARK` 锚点，与 `PROGRESS` 独立，按内容坐标（章、block、offset16）定位，正文页与图片页都可落书签；当前页已有书签时点击取消，异页点击先确认替换；保存失败不改本地状态并提示，下次重试。可用高度不足一行或 TalkBack 开启时进入连续阅读，使用 `SelectionContainer` 支持选择复制，滚动停稳后写 `PROGRESS`，屏幕阅读器连续模式底部切章按钮为上一章/下一章，连续模式按锚点恢复滚动位置；系统字号通过 `sp` 参与正文排版；工具栏与底部操作按钮触控目标不小于 48 dp。验证范围见 [11 验证记录](11-verification.md) 的 T16 章节。

D23 于 2026-12-17 为 T17 确定：阅读偏好集中在一个 DataStore 文件，包括字号三档（0.9 / 1.0 / 1.15）、翻页速度三档（慢 1.25× / 标准 1.0× / 快 0.75×）与减少动画开关；速度倍率作用于点按落定、拖动落定与甩页时长，减少动画为系统「移除动画」与用户开关取或，开启后直接切页、不播放翻页动画。偏好文件损坏时由 `ReplaceFileCorruptionHandler` 恢复默认值并置一次性恢复提示，不阻止进入阅读；提示由用户在「阅读设置」页关闭。隐私说明只在本地展示文案，不联网、不收集数据、不放外链，入口位于「我的」页。验证范围见 [11 验证记录](11-verification.md) 的 T17 章节。

D24 于 2026-12-17 为 T18 确定：正式 `applicationId` 为 `com.lsir10110.diarys`，`namespace`、源码与测试包名仍为 `dev.localdiary.app`（debug 仍加 `.debug`）；发布签名使用本地生成的 4096 位 RSA 密钥 `.work/release/diarys-release.jks`（alias `diarys`，密码在 `.work/release/keystore.properties`，只在本地签名配置读取，不提交、不入库；密钥丢失则后续版本无法以同包升级）。首版 `versionCode=1`、`versionName=1.0.0`，只生成本地签名 APK 并打 `v1.0.0` 标签，不建 GitHub Release、不上 AAB、不上应用商店。数据库打开与迁移统一经启动页 `DatabaseGate` 执行：迁移失败不删除、不降级清空原库，界面提供「重试」与「退出」；`AppContainer` 在库可写后才做一次性恢复清理。验证范围见 [11 验证记录](11-verification.md) 的 T18 章节。

## 2. 变更必须联动的文件

- 增加一种媒体、元数据或新文档种类，更新 01 输入约束、03 实体及迁移、04 编辑、05 快照、06 格式和旧包读取、08 回归以及 SQL、脚本、样包。
- 修改分页算法递增 layoutVersion，清空可再生布局缓存。语义锚点定义有变化时提供迁移。单纯换行或字号变动无需重写正文。
- 新增联网能力、外部 SDK、云端备份或系统权限前，记录数据流向、离线降级、用户控制、Manifest 变化与验收。现有需求不需要这些能力。
- 格式编号一经发布，旧解析器和对应样包留存。增加新版写入器时建立 version → DTO → 当前模型转换，不直接把任意备份行当作当前 Room 表插入。
- 记录变更建议用“日期、动机、决定、影响的用户数据、迁移计划、验证用例、负责人”。未经过真机或构建验证的参数明确标为候选。

## 3. 资料索引

下面是官方文档定位，版本目录固定的是候选组合。平台文档中的最新示例可能随时间变化。构建验证要使用本项目锁定版本。

| 主题 | 官方资料 | 用途 |
|---|---|---|
| 架构 | [Android 推荐架构](https://developer.android.com/topic/architecture/recommendations) · [DataStore](https://developer.android.com/topic/libraries/architecture/datastore) | UI 状态、仓库和小型偏好 |
| 构建 | [AGP 8.13 兼容表](https://developer.android.com/build/releases/agp-8-13-0-release-notes) · [KSP 2.3.4](https://github.com/google/ksp/releases/tag/2.3.4) | JDK、Gradle、SDK 与代码生成插件 |
| Compose | [BOM 机制](https://developer.android.com/develop/ui/compose/bom) · [2025.12.00 基线](https://developer.android.com/blog/posts/whats-new-in-the-jetpack-compose-december-release) | BOM 管理范围，Compose 插件与 Kotlin 同版 |
| AndroidX | [Activity](https://developer.android.com/jetpack/androidx/releases/activity) · [Lifecycle](https://developer.android.com/jetpack/androidx/releases/lifecycle) · [Navigation](https://developer.android.com/jetpack/androidx/releases/navigation) | 非 BOM 组件单独锁定 |
| Room | [版本与 KSP](https://developer.android.com/jetpack/androidx/releases/room) · [迁移测试](https://developer.android.com/reference/kotlin/androidx/room/testing/MigrationTestHelper) | 实体、schema 和迁移验证 |
| SQLite | [外键规则与父键索引](https://www.sqlite.org/foreignkeys.html) | 级联、限制和复合外键 |
| 输入与排版 | [状态文本输入](https://developer.android.com/develop/ui/compose/text/user-input) · [TextMeasurer](https://developer.android.com/reference/kotlin/androidx/compose/ui/text/TextMeasurer) · [TextLayoutResult](https://developer.android.com/reference/kotlin/androidx/compose/ui/text/TextLayoutResult) | 中文组合输入、行末偏移和重排 |
| 文件 | [系统照片选择器](https://developer.android.com/training/data-storage/shared/photo-picker) · [共享文档](https://developer.android.com/training/data-storage/shared/documents-files) | 导入副本、创建外部文件和 Uri 生命周期 |
| 隐私 | [系统备份规则及设备迁移差异](https://developer.android.com/identity/data/autobackup) · [最少权限](https://developer.android.com/privacy-and-security/minimize-permission-requests) | 备份域、不同系统版本与权限边界 |

## 4. 本次交付的验证范围

数据库与备份参考材料仍由 Python 自检覆盖五组 PASS。T01（2026-12-16）至 T05（2026-12-16）已完成 Android 工程首次构建、依赖锁定、无网络权限的 Release 清单检查、Room schema/DAO 基线测试、翻页原型与真机 100 次翻页记录，时间线/详情/手动保存编辑器、分页与日期模型，以及独立草稿、防抖落盘、草稿箱、恢复、放弃/另存与版本冲突处理；命令、结果、未覆盖项与 T03 降级策略依据见 [11 验证记录](11-verification.md)。T06 图片处理与中断恢复已在模拟器验证。真实中文 IME、正式分页与设备级恢复仍需后续验证。
