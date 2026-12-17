# 07　开发计划与首批任务

[入口](README.md) · [测试编号](08-qa.md) · [架构](02-architecture.md)

## 1. 目标与估算

以一名熟悉 Kotlin、Compose 的开发者全职投入估算，单人日按约 6 小时有效开发计算。任务合计 **46 人日**，另留约 20% 用于输入法、备份和翻页真机差异，按五天工作周规划约 11 周。未含视觉定稿、商店审核、加密方案或多格式迁移。估算是排期起点，T03 后用真实进度更新。

| 里程碑 | 完成任务 | 可演示成果 | 退出标准 |
|---|---|---|---|
| M0 可构建与试验 | T01–03 | 两台目标设备启动，Room 建库和离线三页翻阅试验 | 有版本锁定记录、schema 与真机录屏或帧数据 |
| M1 可以长期写 | T04–08 | 写作、草稿恢复、图文、搜索和回收站 | 关进程后不丢已确认内容，原图移走不影响日记 |
| M2 可以换机 | T09–12 | 从一台设备导出，在空白安装完整恢复 | 有效、损坏、未知版本、磁盘满和中断都验证 |
| M3 可以成书 | T13–16 | 装订、目录、翻页、书签、重排 | 原文永久删除后书籍可用，备份能恢复完整书架 |
| M4 可发布候选 | T17–18 | 完整离线版本和发布记录 | [08](08-qa.md) 发布门槛全部满足 |

M2 先用测试夹具验证书籍结构，M3 对真实生成的书重复端到端恢复。没有备份与恢复通路前，仅用合成数据开发，不将其作为唯一的正式日记存储。

## 2. 任务表

| ID | 工期 | 依赖 | 交付物与完成条件 | 测试 |
|---|---:|---|---|---|
| T01 | 1 | 无 | 创建工程、版本目录和离线 Manifest，API 26/36 均能进入空首页 | A01、A02 |
| T02 | 2 | T01 | 六个 Room Entity、外键、索引、DAO、schema JSON。对照 DDL，运行基线数据 | A03、A04 |
| T03 | 2 | T01 | 3 篇离线样本，真机拖动、回弹和掉帧记录。决定折痕质量和降级策略 | A16、A17 |
| T04 | 2 | T02 | Timeline、Detail、分页与日期模型。新建文本手动保存后重启仍在 | A04、A05 |
| T05 | 4 | T04 | 编辑状态机、草稿箱、提交/放弃/另存、中文输入与恢复 | A06–A09 |
| T06 | 3 | T05 | 系统选图、方向、重编码、摘要去重、有序引用和缩略图 | A10、A11 |
| T07 | 2 | T04 | 日历、标签、心情与手填地点的编辑和筛选、搜索、收藏及返回位置 | A04、A05、A12 |
| T08 | 2 | T05、T06 | 回收站、恢复、永久删除、共享文件回收与断点检查 | A11、A13 |
| T09 | 2 | T02 | 六表 DTO、NDJSON 编解码、清单哈希与临时库验证 | A19、A20 |
| T10 | 3 | T06、T08、T09 | SAF 流式备份、单篇 TXT 交换、空间预检与回读 | A19、A21、A22 |
| T11 | 4 | T10 | 空库恢复、检查模式、取消和异常清理、事务保护 | A20–A23 |
| T12 | 1 | T11 | 第二台空白设备恢复演练，按表、图片和状态核对 | A23 |
| T13 | 3 | T06、T08 | 书架、选篇与排序、章节快照、改书名与删除书 | A13、A14 |
| T14 | 4 | T13 | 分页器、长文、图片页、目录、字号及位置重排 | A15、A18 |
| T15 | 4 | T03、T14 | 实际书页裁剪、背面、光影、翻页速度、手势与降级 | A16、A17 |
| T16 | 2 | T11、T15 | 书签、阅读进度、连续阅读、备份恢复真实书籍 | A18、A23、A24 |
| T17 | 2 | T07、T12、T16 | 设置、隐私说明、无障碍与离线审查，修复高优先级问题 | A01、A02、A24 |
| T18 | 3 | T17 | 迁移、性能与故障回归，签名候选版本、演练回退、记录发版结论 | A03、A17、A21、A25 |

### T05.1 返修与交接

T05.1 是 T04 与 T05 的回归修复，不改变 T06–T18 的编号。进度与证据见 [11 验证记录](11-verification.md)。进入 T06 前保留以下约束。

- 编辑会话在首次有效变更时建行。图片选择器返回前后复用同一草稿 ID，首次写入仍比对打开时的原文版本。
- 只改日期的草稿、正文被清空的草稿、后续纯图片草稿，都必须从草稿箱可见并可放弃。删除时核对 revision。
- T06 完成时须把图片增删和排序纳入变更检测、草稿提交校验和图片引用回收。T07 为心情、地点、标签补齐编辑、清空、草稿恢复、搜索和筛选测试。
- T05 的真实中文输入法与长文光标验收继续跟踪。T07 接入根导航和返回位置，T08 接回收站，T11–12 专用于恢复与换机演练。

### T06 实施与交接

- 已接入系统选图、离线副本、编辑器增删和移动、列表缩略图、详情预览和引用回收。R01、R03 的图片部分与 A10、A11 验证范围见 [11 验证记录](11-verification.md)。数据库沿用 v2。
- T07 在现有底栏接入元数据，保存时保留图片顺序。T08 永久删除和后续删除书籍时，在同一 WriteGate 内提交删除后调用 AssetStore.reclaimLocked，按每批最多 50 个摘要复查。启动时的 recover 负责中断补偿。
- T10–12 的暂存任务使用独立命名。导出前须等待编辑器图片处理完毕，导入、导出与回收共用同一写锁。备份只读取最终副本。

### T07 实施与交接

- R01–R05 已接入日历选日、搜索和筛选、收藏、标签、心情与手填地点。日历选中日下方显示当天列表，点年月可跳到任意合法日期。详情返回应保留来源页、筛选和滚动位置。验证范围见 [11 验证记录](11-verification.md)。
- T08 在详情和「我的」分别接入移入回收站、回收站管理。删除或恢复后刷新时间线、日历计数、当天列表、收藏、搜索与筛选候选。保持版本检查，禁止删除仍有编辑草稿的原文。
- T13 将临时的第四个根标签「收藏」替换为「书架」。保留首页和「我的」的收藏入口，届时将收藏列表切换为独立子页。

### T08 实施与交接

- R05 通过详情移入回收站。从「我的」或空首页进入回收站，可预览、恢复、单篇永久删除或手动清空。没有定期删除。入口见 `feature/trash`、`feature/detail` 和 `RoomDiaryRepository`。数据库沿用 v2，验证见 [11 验证记录](11-verification.md)。
- 永久删除前用 `planPurge` 读取日记 ID、版本和涉及的书籍，清空覆盖未加载的记录。确认后在写锁与事务内重查，内容有变化时停止。删除提交后每批最多复查 50 个图片摘要，再清理无引用副本。中断后由启动恢复任务补偿。
- T09–12 的完整备份须覆盖回收站记录、删除时间、版本和相关图片。T13 接入书架时将「查看相关书籍」的只读列表连接到正式书架，保留返回后复核逻辑。删除书籍也须在提交后复查共享图片。

### T09 实施与交接

- 备份 V1 与 Room v2 保持独立。`data/archive` 实现固定六表编解码、ZIP 读写、临时库和图片校验。四个样包仅打进 AndroidTest。验证结果见 [11 验证记录](11-verification.md)。
- T10 在确认编辑器落盘、没有待处理的图片并完成空间预检后，持应用级 WriteGate 调用 `ArchiveWriter.writeLocked`。提供 `images::original` 和新建目标的输出流工厂，写完释放锁。需另行通过 SAF 回读并执行校验，再更新验证时间。TXT 交换、进度、权限和残缺文件提示归 T10。
- T11 只对有读取上限的私有副本执行检查。临时库及图片仅在 `withStaged` 回调期间有效。预览绑定任务，取消、失败或离开后释放。写入正式库前再次确认空库、无编辑会话和剩余空间。T12 用第二台空白设备演练。

### T10 实施与交接

- R08 已接入「数据与备份」页面：显示本机占用、备份内容范围、最近成功校验时间；通过 SAF 导出完整 ZIP，写完立即回读并执行完整校验，校验成功才记录 `lastVerifiedMs`。支持取消、空间预检和失败提示；导出失败、取消或校验失败时只清理本次新建的目标，不删除既有文件。验证范围见 [11 验证记录](11-verification.md)。
- 编辑器维护协调：备份开始时暂停新编辑器会话，先请求所有已打开编辑器完成当前输入与落盘；存在无法结束的组合输入、图片处理或草稿失败时中止导出。导出和写出阶段持应用级 WriteGate；回读校验阶段释放维护锁。编辑器显示维护覆盖层，结束后恢复自动保存。
- TXT 交换在数据管理页导入为新草稿（UTF-8、可选单 BOM、LF 统一、256 KiB / 50,000 字限制），文件名可转合法标题时预填，重复导入生成独立草稿；详情页可导出正文（UTF-8 无 BOM、LF，空正文禁用）。TXT 不承担完整恢复责任。T10 不实现写回正式库的恢复流程，留给 T11。
- 新增 `data/backup`、`feature/data` 和 `ArchiveProgress`，无新增权限，Room 仍为 v2。默认备份文件名为 `Diary-yyyyMMdd-HHmmss.zip`，单篇导出名为 `Entry-yyyyMMdd-HHmmss.txt`。

### T12 实施与交接

- 2026-12-17 用两部独立模拟器（设备 A 为 API 31、设备 B 为 API 26）完成第二台空白设备恢复演练：A 通过系统文件选择器恢复样包后导出完整备份，B 空库选择同一 ZIP 恢复。六张业务表逐行一致，图片 SHA-256 一致；B 第二次选择相同 ZIP 被非空保护拦截且数据未变化。
- 书籍、章节快照与 BOOKMARK/PROGRESS 锚点已随包恢复并在两端一致；当前尚无正式书架界面，T13 接入书架后需补“打开书并读取锚点/章节”的界面复验。详细记录见 [11 验证记录](11-verification.md) 的 T12 章节。

### T13 实施与交接

- 2026-12-17 完成书架、选篇排序、章节快照与书籍管理：根标签「收藏」改为「书架」，「收藏」保留为首页与「我的」的独立子页；回收站删除确认弹窗的「查看相关书籍」改为导航到正式书架的相关书页，并在弹窗打开期间按来源重新生成删除计划。新书在 WriteGate 与单事务内生成独立 `CHAPTER` 快照（新 ID、`source_id` 记原文），复制标签与图片引用，任一来源版本变化、入回收站、变草稿或图片缺失都会导致整本不写入并回滚；删书只移除书与章，不触动原文，共享图片在最后一个引用消失后才回收。
- 交接 T14：阅读页按 `BookChapterSummary` 顺序渲染，从 `CHAPTER` 文档读取快照正文，不得回写章节或改动 `ordinal`；「上次读到第 N 章」目前只读 `PROGRESS` 锚点，写入与恢复定位见 [05 阅读器](05-reader.md)。T12 恢复出的书在正式书架中打开、核对目录与 BOOKMARK/PROGRESS 锚点的界面复验，以及 365 篇满额成书、大书架列表的性能测试尚未完成，列为后续验证项；详细记录见 [11 验证记录](11-verification.md) 的 T13 章节。

### T14 实施与交接

- 2026-12-17 完成正式阅读器：`feature/reader`（`ReaderScreen`/`ReaderViewModel`）、`data/reader`（`DataStoreReaderPreferences`/`ReaderFontScale`）、`domain/ReadingProgressRules.kt`、`feature/reader/ReaderPagination.kt` 与 `feature/reader/ReaderChapterLayout.kt`；`DiaryRepository` 新增 `readingChapter(bookId, ordinal)` 与 `saveProgress(bookId, progress)`，`DocumentDao` 增加按书和顺序读取章节快照，`AnchorDao` 支持写入锚点。阅读页按 `BookChapterSummary` 顺序从独立 `CHAPTER` 快照渲染，不改章节、不改 `ordinal`、不回写原文；封面、目录、末页由阅读器渲染。
- 分页与锚点：用 `TextMeasurer` 与 `TextLayoutResult` 按可用宽高、密度和字号实际排版，`block=0` 正文偏移 UTF-16 边界；图片按 `position` 逐张独占页（`block=position+1`、`offset16=0`），失效图片保留同尺寸占位；标题与日期占首屏标题区，空间不足把正文推到下一页。翻页与目录跳转落定后串行写 `PROGRESS`（封面与末页不写，保留上次正文位置），写失败用 Snackbar 提示但不阻断阅读；目录显示各章日期与标题，不显示虚构页码。字号三档（小 0.9 / 标准 1.0 / 大 1.15）持久化于 DataStore，不随系统字体缩放；换字号保存原锚点并按内容坐标重新定位。
- 交接 T15：本任务用点按左右 30% 与「上一页/下一页」按钮翻页，未实现 `05-reader.md` 的拖动翻页、折痕/裁剪平移引擎、速度判定、降级与纸感绘制，也未接入 T03 的 `FOLD`/`FLAT` 手势模型；T15 在同一套 `PageSlice`/锚点与仓库接口上替换翻页交互。T14 未做连续滚动降级、屏幕阅读器连续阅读模式、邻页与最近三章缓存。T16 负责 `BOOKMARK` 写入（同页取消、异页替换）、连续阅读与备份恢复真实书籍的端到端复验；T13 留下的「上次读到第 N 章」读取已在 T14 用 `PROGRESS` 锚点断言覆盖，但 T12 恢复出的书在正式书架中打开并核对目录与锚点的界面复验仍未重做。

### T15 实施与交接

- 2026-12-17 完成正式翻页：`ReaderScreen` 接入 T03 的 `TurnRules`/`TurnGestureTracker`/`TurnPlaybackState`，拖动、回弹、取消、边界阻尼、反向速度与连点锁定按 [05 阅读器](05-reader.md) 手势表；新增 `ReaderTurnModel`（虚拟槽位 0=上一章末页/封面、1..N=本章页、N+1=下一章首页/末页）与 `ReaderPageDraw`（`FOLD` 折线镜像、折痕 12–28 dp 窄带阴影与高光、背面纸色透字、`FLAT` 裁剪平移、纸纹与页面堆叠边）；标题、正文、图片页、封面与末页都可作为翻转目标视觉。`ReaderViewModel` 增加最近三章内容缓存与前后章预取，`ReaderChapterLayout` 增加最近三章布局缓存；图片只在已确认页、相邻候选页与首尾槽位需要时加载，拖动期间不解码、不查库、不重排。系统动画缩放为 0 时直接切页；连续 3 帧超过 20 ms 降级为 `FLAT`；`ON_STOP` 取消手势与动画且不写进度；翻页落定才写 `PROGRESS`，跨章落定走原有章节加载与进度规则，封面与末页不写。首屏标题溢出时，未建立拖动锁前点在标题区域仍先展开完整标题。新增 `TurnFrameBudget` 与 `ReaderTurnModelTest`，`ReaderUiTest` 增补拖动回弹、取消/纵向/多指、第一章右拖回封面与跨章拖动 4 项。
- 交接 T16：连续滚动降级（可用高度不足一行）、屏幕阅读器连续阅读模式与 `BOOKMARK` 写入（同页取消、异页替换）尚未实现；`FOLD`/`FLAT` 的手感、折痕视觉、60 Hz 性能门槛（P95 ≤20 ms、>50 ms <1%）与 A16/A17 真机验收未做；API 36 全量 114 项未取得完整通过结果（全量运行两次均在约 93–95 项时模拟器进程退出，定向 14 项通过），详细记录见 [11 验证记录](11-verification.md) 的 T15 章节。

### T16 实施与交接

- 2026-12-17 完成书签、连续阅读与恢复真实书籍端到端验证：`AnchorDao` 增加按书与类型删除，`DiaryRepository`/`RoomDiaryRepository` 增加 `saveBookmark`/`clearBookmark` 并在 `BookDetail` 读取 `BOOKMARK`；每本书只保留一个 `BOOKMARK` 锚点，与 `PROGRESS` 独立，按内容坐标落到正文页或图片页。阅读器工具栏新增书签按钮：当前页与书签同页时取消，异页时弹出替换确认；写入失败只在界面提示、不改状态；字号变化与重新打开书后按锚点判定书签所在页。
- 新增 `ReaderContinuousRules` 与 `ReaderContinuousChapter`：可用高度不足一行或 TalkBack 开启时进入连续阅读，使用 `SelectionContainer` 支持选择复制，滚动停稳后按行首写 `PROGRESS`，按锚点恢复滚动位置；屏幕阅读器连续模式底部按钮改为上一章/下一章；连续模式下图片整章加载，正文用 `sp` 参与系统字号缩放；工具栏与底部操作按钮补足 48 dp 触控目标；首屏标题溢出在连续模式也可点开全文。新增 `ReaderContinuousRulesTest` 4 项、`ReaderRepositoryTest` 书签 1 项、`ReaderUiTest` 书签/连续阅读 4 项与 `ReaderRestoreUiTest` 1 项；恢复测试从 `valid-v1.zip` 恢复真实书籍并在正式书架打开，核对目录、`PROGRESS` 与 `BOOKMARK`。
- 交接 T17：T16 只在 API 26/36 模拟器与合成数据验证，未做真机 TalkBack 朗读/大字体/旋转、真实中文输入法；书签在章节被删除或重建后的越界行为（当前按无书签处理）需复核；API 36 全量 120 项未取得完整通过结果（模拟器进程中途退出，定向 16 项通过），详见 [11 验证记录](11-verification.md) 的 T16 章节。

### T17 实施与交接

- 2026-12-17 完成设置、隐私说明与离线/无障碍审查：`ReaderPreferences` 扩展为字号三档、翻页速度三档（慢 1.25× / 标准 1.0× / 快 0.75×）与减少动画开关（默认跟随系统动画缩放，开启后强制直接切页，并与系统「移除动画」取或）；新增 `turnSpeed`/`reduceMotion`/`preferencesReset` 流，偏好文件损坏时经 `ReplaceFileCorruptionHandler` 恢复默认并置一次性提示。阅读器的点按落定、拖动落定与甩页时长接入速度倍率与减少动画设置。新增「阅读设置」页（单选、开关、恢复提示，控件触控目标不小于 48 dp）与「隐私说明」页（未加密明文备份、卸载删除本机数据、权限边界、系统备份关闭、无网络、共享图片与书中副本风险），入口在「我的」页，路由为 `reader_settings`、`privacy`。
- 新增 `ReaderTurnSpeedTest` 2 项（PREFERENCE 归一化、速度选项与 `TurnRules` tempo 对齐）、`ReaderPreferencesTest` 2 项（默认值读写回环、损坏文件重置并提示）、`SettingsUiTest` 3 项（设置默认与持久化、触控目标、恢复提示、隐私页文案与返回）。
- 离线/隐私审查（Release）：合并清单除自动生成的 `dev.localdiary.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` 外无 INTERNET/存储/相机等权限；`allowBackup="false"`，`backup_rules.xml` 与 `data_extraction_rules.xml` 对 root/file/database/sharedpref/external 全排除（cloud-backup 与 device-transfer）；`usesCleartextTraffic="false"`；无网络、分析、崩溃上报或图片加载类第三方依赖；`FLAG_SECURE` 已开启，主代码无 `Log.*`。
- 验证：JVM 86/86；API 26 全量 127/127 通过；API 36 定向 16 项分两批通过（首次合并运行因模拟器进程退出中断，之后重跑）；lint 0 错误 8 警告（均为既有告警）；离线 Debug/Release 构建与单元测试通过；`docs/tools/check.py` PASS 5/5。
- 交接 T18：T17 只在 API 26/36 模拟器与合成数据验证，未做真机 TalkBack 朗读、系统字号 2.0、横屏/旋转、真实中文输入法与飞行模式离线真机验证；A17 性能门槛、A16 手感与 T13–T16 遗留真机项仍未完成；API 36 全量 127 项未取得完整通过结果。T18 需负责 v2→v3 迁移与 V1/V2 备份回归、性能/故障回归、签名候选版本与回退演练、记录发版结论（A03、A17、A21、A25）。需要时请提醒用户做真机验证，详见 [11 验证记录](11-verification.md) 的 T17 章节。

### T18 实施与交接

- 2026-12-17 完成迁移失败出口与正式签名候选版本：新增 `core/DatabaseGate.kt`（`Checking`/`Ready`/`Failed` 状态，防并发竞态，`CancellationException` 透传）与 `feature/startup/StartupScreens.kt`；`MainActivity` 在 `database.openHelper.writableDatabase`（IO 线程）成功后才挂载主导航，失败页保留说明、错误详情与不小于 48 dp 的重试/退出按钮，不删除、不降级、不 `fallbackToDestructiveMigration`；库打开成功后 `AppContainer.startRecoveryOnce()` 才执行一次性恢复清理。
- 发布配置：`applicationId` 改为 `com.lsir10110.diarys`，`namespace` 与源码/测试包名仍为 `dev.localdiary.app`；`build.gradle.kts` 从本地 `.work/release/keystore.properties`（被 Git 忽略）读取 keystore 配置，release 构建启用 v2 签名；`versionCode=1`、`versionName=1.0.0`。本地签名 APK 为 `.work/Diarys-v1.0.0-release.apk`，只用于本地真机测试，不建 GitHub Release、不上 AAB、不上架。
- 测试：新增 `DatabaseGateTest` 3 项（成功、失败后重试成功、取消不计为失败）、`StartupScreensTest` 2 项（失败页说明/详情/48 dp 按钮与回调、检查页品牌）、`MigrationTest` 3 项（v2→v3 数据保留与 `offset16`/`caption` 列、v1→v3 草稿重键保留 book/chapter 链接、自定义 2→3 迁移中途失败回滚且原库仍为 v2 可重试）。
- 验证：JVM 89/89；API 26 全量 132/132 通过（`t18_connected_api26.log`，含 T01–T17 既有 127 项回归与 T18 新增 5 项）；API 36 定向 5/5（`t18_targeted_api36.log`），API 36 全量 132 项未运行；lint 0 错误 8 警告（均为既有告警）；离线 Debug/Release 构建通过；`docs/tools/check.py` PASS 5/5。签名 APK：package `com.lsir10110.diarys`，v2 签名验证通过，RSA 4096 自签证书（证书 SHA-256 `ce80b957d5678e69e2bd699f86c5b2aa51db83fe494f4c818a87968b1f4b0d3b`，APK SHA-256 `D6B8F8A964433566B53240C9725821C5B1FBF2769E6AA1440DE1926D09ABC405`），在 API 26 与 API 36 模拟器安装并启动到首页无崩溃（API 36 启动时遇到模拟器 System UI ANR 弹窗，关闭后本应用正常显示）。
- 交接后续：真机验收由用户执行（A03 迁移、A17 60Hz 性能门槛、A21 故障演练、A25 升级与回退、V1/V2 备份恢复、`FLAG_SECURE`、无网络/无权限、中文输入法、TalkBack、大字体、旋转）；A16 手感与 T13–T17 遗留真机项仍待验证；API 36 全量 132 项未跑；签名密钥需由用户本地保管，丢失后无法发布同包升级；既有 `UnusedResources photos_hint` 警告留待后续清理；后续版本必须递增 `versionCode`。详见 [11 验证记录](11-verification.md) 的 T18 章节。

## 3. 第一个工作日

**上午交付一个能运行的空工程。** 按 [02](02-architecture.md) 初始化，合并依赖目录和备份规则。配置 debug 应用 ID 后缀。建 DiaryApp、AppContainer、MainActivity、DiaryNavHost。首页仅显示空库引导，所有操作留在本地。确认项目可在 API 26、36 启动，不需要登录或用户授权。

```powershell
# 在现有工作区根目录
python .\docs\tools\check.py
# 创建 Android 项目后，在 android-app 目录
.\gradlew.bat --version
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
# 模拟器或调试设备就绪后
.\gradlew.bat :app:connectedDebugAndroidTest
# 完成一次依赖下载后，验证离线构建缓存
.\gradlew.bat --offline :app:assembleDebug
```

**下午完成工程检查并起草第一个数据测试。** 检查 Release 合并清单，运行时没有网络和媒体权限。确认测试 runner 可用。编写测试“同一天同一分钟写两篇，按 ID 稳定排序；编辑前保存的草稿不会出现在列表”。将数据库实现留给 T02，避免一次提交中混入 UI 视觉工作。

若 SDK 或构建工具未配齐，先运行 Python 自检、读表结构、核对样包、写纯 Kotlin 校验和手势测试。Gradle 首次依赖下载与应用离线运行分开验收。

## 4. 提交建议

每个任务至少提交实现、针对验收用例的测试、必要的数据库 schema 和相应文档改动。禁止提交真实日记、真实备份、构建缓存、本机路径、签名文件及密码。建议任务分支只跨一个业务动作，先写能失败的测试，再做实现。每周只用合成数据完整演示“写一篇 → 关进程 → 恢复 → 选篇 → 制作书籍 → 导出 → 空库恢复”中已实现的部分。

**Git 提交约定**　提交信息以任务编号开头。远端为 GitHub 仓库 `Lsir10110/Diarys`，使用 SSH 地址 `git@github.com:Lsir10110/Diarys.git`，认证密钥和口令不入库。每个 T 任务验证完成后独立提交，自动推送至 GitHub，并核对远端分支和本地提交号。推送超时或失败时保留本地提交并报告同步状态，不强制覆盖远端。

**任务卡格式**　编号、对应 R 和 A、输入数据、期望输出、失败路径、前置任务、代码入口、验证命令、验证设备、实际结果、未解决风险。资产、归档和迁移相关变更必须写明异常时已有日记是否还能打开。
