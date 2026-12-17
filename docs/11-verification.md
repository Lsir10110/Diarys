# 11 任务验证记录

[入口](README.md) · [任务表](07-plan.md) · [验收用例](08-qa.md) · [视觉基线](10-style.md)

本文件记录实际执行过的验证，不把静态检查、脚本通过或计划写成设备通过。记录格式沿用 [08](08-qa.md)：构建 | 设备及 API | 用例 | 前置数据 | 操作 | 实际结果 | 证据编号 | 通过/失败/未执行 | 负责人 | 日期。未执行的项目明确写“未执行”。

## T01　工程、版本目录与离线 Manifest

- **日期**：2026-12-16（Asia/Shanghai）
- **状态**：T01 交付条件（工程可构建、版本锁定、Release 清单无网络和广泛存储权限、API 26 与 API 36 均能进入空首页）通过。
- **相关文档**：[02 技术选型与架构](02-architecture.md)、[07 开发计划](07-plan.md)、[08 验收用例](08-qa.md)、[10 视觉风格基线](10-style.md)
- **视觉基线**：用户已选定参考稿 01「山信」；首页品牌字为「素记」，令牌、断点和与参考稿的差异见 [10](10-style.md)。T01 首页只做空库引导。

### 环境

| 项目 | 实际值 |
|---|---|
| 构建主机 | Windows，PowerShell；JDK 17.0.20.1 |
| 构建工具 | Gradle Wrapper 8.13；AGP 8.13.2；Kotlin 2.3.0；KSP 2.3.4；JVM 目标 17 |
| 依赖基线 | Compose BOM 2025.12.00；Room 2.8.4；Navigation 2.9.6；DataStore 1.2.0；kotlinx-serialization-json 1.9.0 |
| Android 配置 | `compileSdk = 36`，`targetSdk = 36`，`minSdk = 26` |
| 设备 | 模拟器 `diary_api26`（Android 8.0.0，API 26）与 `diary_api36`（Android 16，API 36）；Pixel 5 规格，1080×2340；无窗口、软件 GPU |
| 依赖来源 | 工程 `settings.gradle.kts` 保留文档指定的官方仓库；首次下载在本机通过一个不在工程内的镜像 init 脚本加速。**因此本机离线构建必须带同一个 init 脚本**，原因见下文。 |

### 构建与检查

以下命令在 `android-app/` 目录执行；本机验证时均附加 `--init-script <本机镜像脚本>`（下称“镜像 init 脚本”）。

| 检查 | 命令 / 变体 | 实际结果 | 结论 |
|---|---|---|---|
| Wrapper | `.\gradlew.bat --version` | Gradle 8.13，JVM 17.0.20.1；Gradle 分发包 SHA-256 已锁定 | 通过 |
| Debug 构建 | `:app:assembleDebug` | `BUILD SUCCESSFUL`；`app/build/outputs/apk/debug/app-debug.apk` 13,717,849 字节 | 通过 |
| Release 构建 | `:app:assembleRelease` | `BUILD SUCCESSFUL`；`app/build/outputs/apk/release/app-release-unsigned.apk` 9,577,879 字节；`lintVitalRelease` 执行通过 | 通过 |
| 最终复验（应用名与首页品牌统一为「素记」后） | 先执行 `:app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug`（2m25s，43 个任务执行），再执行 `:app:connectedDebugAndroidTest`（1m7s，6 个任务执行） | 两条命令均 `BUILD SUCCESSFUL`；JVM 单测 1/1、API 26 与 API 36 仪器测试各 1/1；Lint 0 errors、8 warnings | 通过 |
| JVM 单测 | `:app:testDebugUnitTest` | `ClockProviderTest.todayUsesTheProvidersZone`：1 个测试，0 失败，0 错误 | 通过 |
| Lint | `:app:lintDebug` | 0 errors，8 warnings；明细见下 | 通过（无错误） |
| 仪器测试 | `:app:connectedDebugAndroidTest` | `EmptyHomeTest.emptyHomeShowsEmptyGuide`（断言首页「素记」品牌字与两个空库按钮均可见）在 API 26 和 API 36 各 1 个测试，均 0 失败、0 错误 | 通过 |
| 离线构建 | `.\gradlew.bat --no-daemon --console=plain --offline :app:assembleDebug`（**不带**镜像 init） | 失败：`:app:kspDebugKotlin` 报 `Could not download symbol-processing-aa-embeddable-2.3.4.jar ... No cached version available for offline mode` | 本机环境限制 |
| 离线构建（本机缓存可用） | 同上并附加镜像 init 脚本 | `BUILD SUCCESSFUL`，全部任务 `UP-TO-DATE` | 通过（带本机镜像配置） |

#### Lint 的 8 条 warning

1. 6 条 `NewerVersionAvailable`：Kotlin 2.5.0、coroutines 1.11.0、serialization 1.13.0 等有更新版本。为保持 [02](02-architecture.md) 与 [09](09-decisions.md) 的版本锁定，不自动升级；升级需走决策记录和完整回归。
2. 1 条 `ObsoleteSdkInt`：`res/mipmap-anydpi-v26/` 的 `-v26` 在 `minSdk = 26` 下是冗余限定；保留自适应图标的常规放置方式。合并到 `mipmap-anydpi` 前需要 clean 后重新确认资源链接，当前未改。
3. 1 条 `UnusedResources`：`res/drawable-nodpi/paper_grain.jpg` 尚未被代码引用；按 [10](10-style.md) 预留给书籍/阅读器纸纹，不删除。

#### 离线构建失败的原因

Gradle 的依赖缓存按仓库 URL 关联。本项目通过镜像 init 脚本从镜像仓库下载了依赖，而工程自身的 `settings.gradle.kts` 指向官方仓库，所以不带 init 脚本的 `--offline` 找不到 KSP 的 detached configuration 缓存——这不是产品或源码缺陷，也不能拿“仅通过脚本”代替真实构建。带同一 init 脚本离线构建成功。换机器或 CI 上仍需要先联网完成一次构建，再按同样的仓库配置验证 `--offline`；不要把本机镜像脚本或本机路径提交到工程。

### 设备与运行时验证

| 项目 | 设备及 API | 操作 | 实际结果 | 结论 |
|---|---|---|---|---|
| 首次进入空首页（API 36） | `diary_api36`，Android 16 | 安装 debug APK（`applicationId = dev.localdiary.app.debug`），冷启动 `MainActivity` | `Status: ok`，`topResumedActivity` 为 `MainActivity`；显示「素记」品牌、日期、空库引导与两个按钮；无崩溃 | 通过 |
| 首次进入空首页（API 26） | `diary_api26`，Android 8.0.0 | 安装 debug APK，冷启动 `MainActivity` | `Status: ok`，显示同样的「素记」品牌与空库引导；无崩溃 | 通过 |
| 飞行模式启动 | `diary_api36`，Android 16 | 打开飞行模式后安装并冷启动 | 进入空首页，`topResumedActivity` 为 `MainActivity`；无网络权限、无请求或登录提示 | 通过 |
| 空库按钮反馈 | `diary_api36`，Android 16 | 点击「写第一篇」和「从备份恢复」 | 两者均在同一页面底部显示「该功能将在后续任务中提供」Snackbar；无跳转、无崩溃 | 通过 |
| API 26/36 UI 断言 | 两台模拟器 | Compose `EmptyHomeTest` | 「素记」品牌字、「写第一篇」和「从备份恢复」均可见；各 1 个测试通过 | 通过 |

**证据编号（本机临时文件，不随项目提交）**：
- `V-T01-01`：`EMPTY_HOME_API36` 最终版截图（`t01_home_suji_api36.png`）
- `V-T01-02`：`EMPTY_HOME_API26` 最终版截图（`t01_home_suji_api26.png`）
- `V-T01-03`：点击「写第一篇」后的 Snackbar 最终版截图（`t01_snackbar_suji_api36.png`）
- `V-T01-04`：点击「从备份恢复」后的 Snackbar 最终版截图（`t01_snackbar_restore_suji_api36.png`）
- `V-T01-05`：飞行模式下进入空首页最终版截图（`t01_airplane_suji_api36.png`）
- 构建、测试原始记录：本机临时日志（不入库），以及 `android-app/app/build/reports/`、`android-app/app/build/outputs/androidTest-results/` 等模块构建目录中的报告。

这些截图来自 demo 调试包，日期显示模拟器系统当天（2026-12-15）；生产代码通过 `ClockProvider` 获取当天，不硬编码示例日期。`aapt dump badging app-debug.apk` 输出 `application-label:'素记'`。

### Release 合并清单检查

检查对象：`android-app/app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml`（Release 变体构建产物）。

| 检查项 | 实际结果 |
|---|---|
| applicationId / 版本 | `dev.localdiary.app`；versionCode 1 / versionName 1.0.0 |
| SDK | minSdk 26，targetSdk 36 |
| Android 权限 | 无 INTERNET、无 READ/WRITE_EXTERNAL_STORAGE、无 READ_MEDIA_*、无相机/定位/联系人等运行时权限。清单只有 AndroidX 的内部签名权限 `dev.localdiary.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（有对应的 `<uses-permission>`），不会向用户申请。 |
| 系统备份 | `android:allowBackup="false"`；同时保留 `fullBackupContent="@xml/backup_rules"` 与 `dataExtractionRules="@xml/data_extraction_rules"`；`usesCleartextTraffic="false"` |
| 导出 Activity | 仅 `MainActivity`（launcher，`exported="true"`）；没有 Compose Tooling 的 `PreviewActivity` |
| 导出 Receiver | `androidx.profileinstaller.ProfileInstallReceiver` 为 `exported="true"`，但受系统签名权限 `android.permission.DUMP` 保护；来自 AndroidX 库，无业务风险 |
| 其他组件 | `InitializationProvider`、Room `MultiInstanceInvalidationService` 均 `exported="false"` |
| 调试包差异 | debug 变体（`.debug` 后缀、`debuggable=true`）另含 Compose Tooling 的 `PreviewActivity`；Release 清单无此项。 |

相关文件：[Manifest 源码](../android-app/app/src/main/AndroidManifest.xml)、[备份规则](../android-app/app/src/main/res/xml/backup_rules.xml)、[数据提取规则](../android-app/app/src/main/res/xml/data_extraction_rules.xml)。

### T01 对 A01、A02 的覆盖情况

这两条是全应用用例，当前阶段还没有编辑器、搜索、书籍、阅读器或备份导出，不能把 T01 的局部证据当作整条用例通过。

| 用例 | 状态 | 已覆盖 | 未覆盖 |
|---|---|---|---|
| A01（飞行模式全新安装，写、搜、成书、阅读，导出并在另一空库恢复） | **未执行整体** | 安装后无登录、无运行时权限询问、可在飞行模式进入空首页；Release 清单无网络权限 | 写日记、搜索、成书、阅读、导出与恢复尚无实现 |
| A02（Release 清单、备份规则、最近任务与日志、切后台返回） | **部分执行** | Release 合并清单、备份与明文流量配置已检查；当前 main 源码没有 `Log`/`println` 调用 | 敏感页面最近任务预览保护（当前还没有敏感页面，后续在编辑器/阅读器等页面加保护）；切后台再返回未单独记录 |

### 未覆盖、已知问题与待确认

1. **应用名与品牌字（已解决）**：应用名与首页品牌字均已于 2026-12-16 由用户确定为「素记」；首页已移除参考稿 01 的朱砂印「记」。
2. **视觉范围**：首版只实现参考稿 01「山信」（A）的浅色主题；没有深色、换肤或主题切换。参考稿的字体由系统 Serif/Sans 近似，未内置 Noto Serif SC/楷体，字形与换行会随设备变化。若要像素级还原，需要评估字体授权、包体和分页影响。
3. **启动耗时**：调试包、软件 GPU 模拟器上的冷启动约 1.5–5.2 秒，仅证明可启动，不是性能数据；启动性能门槛要按 [08](08-qa.md) 在真机非调试包上测。
4. **真机、旋转与字号**：只在 API 26/36 模拟器验证空首页；60 Hz 真机、320/360/412 dp、旋转、系统字号 1.0/1.3/2.0、TalkBack 均未执行，属于后续任务/发布前检查。
5. **Room 实际代码生成**：工程已配置 Room 插件和 `schemaDirectory`，但 T01 没有 Entity/DAO，Room 处理器没有生成 schema；`copyRoomSchemas` 为 `NO-SOURCE`。真正的 schema、迁移与代码生成验证在 T02。
6. **首个数据测试**：[07](07-plan.md) 第一天下午提到的“同日同分钟两篇按 ID 排序、草稿不进列表”测试尚未起草，因为没有实体和仓库接口；它随 T02 的 Entity/DAO/仓库一起落地，避免把未定型的接口写死在 T01。
7. **发布签名**：Release APK 为未签名构建产物，仅用于合并清单和编译检查；签名配置、versionCode 策略与正式 applicationId 确认属于后续发布任务。
8. **离线缓存**：本机通过镜像 init 脚本构建，工程未改为镜像仓库；更换环境后需重新完成一次在线依赖拉取。
9. **调试入口**：debug 包含 `PreviewActivity` 与 `.debug` 后缀，这是 Android Studio/Compose 调试配置；QA 时只检查 Release 清单，不要把 debug 清单当作发布结论。
10. **Git 仓库**：工作区已初始化 Git（`main` 分支），远端为 `git@github.com:Lsir10110/Diarys.git`；T01 做一次独立提交。`.work/`、`android-app/local.properties` 与构建目录均未入库。

## T02　Room 实体、外键、索引、DAO 与基线数据

- **日期**：2026-12-16（Asia/Shanghai）
- **状态**：T02 交付条件通过：六个 Room Entity、外键、索引、DAO、schema JSON 与基线数据测试完成；A03、A04 的数据库层已覆盖，UI 层留待后续任务。
- **相关文档**：[02 技术选型与架构](02-architecture.md)、[03 数据库设计](03-database.md)、[07 开发计划](07-plan.md)、[08 验收用例](08-qa.md)

### 实现范围

- `data/db/DiaryDb.kt`：Room 数据库版本 1，注册六个实体与六个 DAO，`exportSchema = true`；`AppContainer` 创建进程级 `DiaryDb`，数据库文件名为 `diary.db`。
- 六个 Entity：`BookEntity`、`DocumentEntity`、`DocumentTagEntity`、`AssetEntity`、`DocumentImageEntity`、`AnchorEntity`；表列、自引用与书外键、CASCADE/RESTRICT、复合主键、唯一索引和普通索引均按 [03](03-database.md) 与 [schema-v1.sql](sql/schema-v1.sql) 声明。
- DAO 覆盖 [queries.sql](sql/queries.sql) 的 `timeline`、`month`、`search`、`trash`、`restore`、`purge`、`chapter`、`applyDraft`，以及六表的基础读写、标签/图片快照复制和孤儿资产查询。
- 已提交 Room 生成的 `android-app/app/schemas/dev.localdiary.app.data.db.DiaryDb/1.json`（identityHash `1d2ae28e63ac8ed027694824c0185e3c`）；androidTest 通过测试 APK 的 assets 读取 `docs/sql/schema-v1.sql` 与 `docs/sql/audit.sql` 作为基线。

### 构建与测试

| 检查 | 命令 / 变体 | 实际结果 | 结论 |
|---|---|---|---|
| Schema 对照 | `:app:connectedDebugAndroidTest` 中的 `DiarySchemaBaselineTest` | 以 `schema-v1.sql` 建参考库，逐表比对 `table_info`、`foreign_key_list`、`index_list`、`index_info`，忽略 Room 内部表与 SQLite 自动索引；`audit.sql` 零行、`foreign_key_check` 零行、`integrity_check = ok` | 通过 |
| 导出 schema JSON | `DiarySchemaBaselineTest.exportedSchemaJsonDescribesAllSixTables` | 测试 APK assets 中的 `1.json` 包含六表及关键索引名，`formatVersion` 与 `version` 正确 | 通过 |
| 基线数据重开与审计 | `DiarySchemaBaselineTest.baselineDataSurvivesReopenAndPassesAudits` | 写入六表有效基线数据、关闭重开后各 DAO 查询正确，审计与完整性检查通过 | 通过 |
| DAO 基线测试 | `DiaryDaoBaselineTest` 的 7 个测试 | 同分钟稳定排序与草稿隔离；65 篇同日期同分钟分三批（30/30/5）无重复缺漏，月历仅计 65 篇正式记录；字面量搜索、筛选与 `skip`；回收/恢复/永久删除的版本守卫与草稿保护；`applyDraft` 版本守卫；章节快照复制标签和图片并在源日记永久删除后保留、书籍级联与资产引用约束；六表主键/唯一索引/复合外键约束 | 通过 |
| 设备执行 | `:app:connectedDebugAndroidTest`，模拟器 `diary_api26`（Android 8.0.0）、`diary_api31`（Android 12）、`diary_api36`（Android 16） | 每台 11 个测试（T02 数据库测试 10 个 + 既有 `EmptyHomeTest` 1 个），均 0 failures、0 errors；`BUILD SUCCESSFUL in 2m 12s` | 通过 |
| Debug / Release 构建 | `:app:assembleDebug :app:assembleRelease` | `BUILD SUCCESSFUL in 2m 1s`；debug APK 13,776,407 字节，release 未签名 APK 9,610,647 字节 | 通过 |
| JVM 单测 | `:app:testDebugUnitTest` | `ClockProviderTest` 1 个测试，0 失败、0 错误 | 通过 |
| Lint | `:app:lintDebug` | 0 errors，8 warnings（与 T01 相同的 `NewerVersionAvailable` 6 条、`ObsoleteSdkInt` 1 条、`UnusedResources` 1 条） | 通过（无错误） |
| 文档检查 | `python docs/tools/check.py` | 5/5 通过 | 通过 |

**证据编号（本机临时文件，不随项目提交）**：
- `V-T02-01`：三台模拟器 `connectedDebugAndroidTest` 原始日志 `gradle-connected-t02-all.log`（临时目录）
- `V-T02-02`：`android-app/app/build/outputs/androidTest-results/connected/debug/` 下的三份 JUnit XML（`diary_api26`、`diary_api31`、`diary_api36`）
- `V-T02-03`：Room 导出 schema `android-app/app/schemas/dev.localdiary.app.data.db.DiaryDb/1.json`（入库）
- 构建、单测与 lint 报告位于 `android-app/app/build/reports/`。

### A03、A04 覆盖情况

| 用例 | 状态 | 已覆盖 | 未覆盖 |
|---|---|---|---|
| A03（新建磁盘库、导出 schema、核对六表/主外键/索引；后续 `MigrationTestHelper`） | **数据库层通过** | Room 磁盘库由 DAO 测试实际创建并重开；导出 schema 已提交；与 `schema-v1.sql` 参考库比对六表、外键和索引；`audit.sql`、`foreign_key_check`、`integrity_check` 均零问题 | V1 没有历史迁移；`MigrationTestHelper` 与升级迁移留待首次结构变更 |
| A04（同日同分钟 65 篇、翻三批、编辑较早一篇、草稿/章节/回收记录） | **数据库层通过** | 65 篇同日期同分钟数据分 30/30/5 三批，稳定排序无重复缺漏，月历仅计 65 篇正式记录；草稿不进入时间线；章节快照与回收记录已测试 | 依赖的 UI 列表、编辑与日期模型在 T04 及后续任务验证 |

### 未执行与说明

1. 真机验证未执行；T02 仅涉及数据库与测试，没有新增界面。
2. V1 不包含迁移，未执行 `MigrationTestHelper`；首次结构变更时补充。

## T03　翻页手感试验、帧数据与降级策略

- **日期**：2026-12-16（Asia/Shanghai）
- **状态**：T03 交付条件通过：3 篇离线样本、折线反射试验台、手势规则单测，以及 Xiaomi 2407FRK8EC 真机 Release 测试包的 FOLD/FLAT 各 100 次翻页记录完成；A16、A17 的原型范围通过。正式阅读器接入、生产级分页与图片缓存留待 T14/T15。
- **相关文档**：[05 阅读器](05-reader.md)、[07 开发计划](07-plan.md)、[08 验收用例](08-qa.md)、[09 决策记录](09-decisions.md)

### 实现范围

- 新增 `android-app/app/src/main/java/dev/localdiary/app/feature/reader/` 试验台：`TurnRules.kt`（阈值与手势状态机）、`TurnPlaybackState.kt`（落页/回弹/取消与页码）、`TurnLabDraw.kt`（折线与平移绘制）、`TurnLabMetrics.kt`（帧与堆采集）、`LabPagination.kt`（离线分页）、`ReaderSamples.kt`（short/long/image 三类样本）、`TurnLabScreen.kt`（试验界面）。
- 首页空库引导新增「翻页试验（T03）」入口，路由为 `Routes.TURN_LAB`；返回后回到首页。入口只在空库时显示，是 T03 试验入口，不属于正式阅读功能。
- 样本共 20 页：封面、短篇、多页长文（含表情符号）与纯图片页；只读取本地 drawable 与内存文本，不访问数据库或网络。
- 手势按 [05](05-reader.md) §4：touch slop 后横向位移超过纵向 1.2 倍才锁定方向；`p = clamp(净位移 / (0.82W), 0, 1)`；最后 100 ms 速度低于 -700 dp/s 时回弹优先；提交条件为 `p ≥ 0.38` 或 `p ≥ 0.06 且 v ≥ 850 dp/s`；正常落定 420 ms × √剩余距离并限制在 120–460 ms，轻快/舒缓分别乘 0.75/1.25；首尾边界阻尼且不循环；多指接管、系统取消、尺寸变化与切后台恢复已确认页；左/右 30% 点击翻页，中间点击切换工具栏。方向锁住后一次手势最多一页。
- 绘制先验证折线反射：正向折线中心在 `x = W × (1−p)`，倾角随触点高度变化并限制在 ±16°；裁剪当前页，折痕外绘制镜像背面与透字、下层投影和背面高光带。无法达到帧预算时使用 `FLAT` 裁剪平移，操作与锚点保持一致。试验台默认 `FOLD`，可手动切换 `FLAT`。
- 基准流程：预热 3 次后连续翻页 100 次（分页末自动回到首页）；使用 `Window.OnFrameMetricsAvailableListener` 采集帧耗时，输出 P50/P90/P95/P99/max、超过 50 ms 的帧数/比例，以及 Java 堆、Native 堆、PSS、ART 分配、GC 次数和对象数；支持复制、系统分享与保存 JSON 到应用私有 `files/t03/` 目录。

### 构建与测试

| 检查 | 命令 / 变体 | 实际结果 | 结论 |
|---|---|---|---|
| JVM 单测 | `:app:testDebugUnitTest` | `ClockProviderTest` 1 个 + `TurnRulesTest` 10 个，共 11 个，0 失败、0 错误；覆盖方向锁、进度归一化、提交/回弹/取消矩阵、落定时长、点击分区、速度窗口、多指取消、边界阻尼 | 通过 |
| Debug / Release 构建 | `:app:assembleDebug :app:assembleRelease` | `BUILD SUCCESSFUL`；最终 debug APK 13,878,967 字节，release 未签名 APK 9,676,183 字节 | 通过 |
| T03 测试包 | `apksigner` 用本机 Android debug keystore 对 release APK 签名 | `.work/Diarys-T03-test-release.apk`，9,696,178 字节，SHA-256 `F3BEA918CA43294AD981761DE9357A192C53A3BC39A6372252C3AEA65B18A520`；仅供真机测试，非正式发布签名 | 通过（测试用途） |
| Lint | `:app:lintDebug` | 0 errors，8 warnings（6 条 `NewerVersionAvailable`、1 条 `ObsoleteSdkInt`、1 条 `UnusedResources`），与 T02 相同 | 通过（无错误） |
| 文档检查 | `python docs/tools/check.py` | 5/5 通过 | 通过 |
| 模拟器冒烟 | API 26 / 31 / 36 模拟器安装 debug APK；API 36 另装 release 测试包；最终 lint 清理后的测试包在 API 31 重装 | 打开 T03 试验台显示 20 页；三台点击翻页均到 `2 / 20`；API 31/36 另验证拖动、折线反射与多页样本；无 `FATAL EXCEPTION` | 通过 |

**证据编号（本机临时文件，不随项目提交）**：
- `V-T03-01`：模拟器调试包截图（`t03_lab.png`、`t03_tap2.png`、`t03_drag2.png`）
- `V-T03-02`：三台模拟器冒烟截图（`t03_emulator-5554.png`、`t03_emulator-5556.png`、`t03_emulator-5558.png`）
- `V-T03-03`：模拟器调试包基准截图与 JSON（`t03_bench.png`、`t03_bench_api31.png`、`t03_benchmark_api36.json`）
- `V-T03-04`：Release 测试包与构建日志（`.work/Diarys-T03-test-release.apk`、`t03-release-build.log`）
- `V-T03-05`：真机 FOLD 数据（`turn-benchmark-20261216-151559.json`，用户回传）
- `V-T03-06`：真机 FLAT 数据（`turn-benchmark-20261216-152812.json`，用户回传）
- `V-T03-07`：用户真机手动确认记录（A16 手势清单、切后台 10 次、折痕观感，2026-12-16 对话）
- `V-T03-08`：模拟器 Release 模式截图与 JSON（`t03_release_lab2.png`、`t03_release_bench.png`、`t03_release_flat.png`、`t03_release_flat.json`）
- 构建、单测与 lint 报告位于 `android-app/app/build/reports/`。

### 真机性能记录

设备：Xiaomi 2407FRK8EC，Android 16（API 36），120 Hz，Release 测试包（`debuggable=false`），app 1.0.0，20 页样本；固定 100 次翻页，预热 3 次。

| 模式 | 采样时长 | 帧回调数 | P50 (ms) | P90 (ms) | P95 (ms) | P99 (ms) | max (ms) | >50 ms 帧 | 结论 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---|
| FOLD | 44.500 s | 10240 | 8.89 | 10.17 | 10.78 | 12.13 | 36.73 | 0（0%） | 通过 |
| FLAT | 44.485 s | 10240 | 7.64 | 8.80 | 9.27 | 10.58 | 21.91 | 0（0%） | 通过 |

| 模式 | Java 堆 | Native 堆 | PSS | ART 累计分配 Δ | GC 次数 Δ | 对象数 Δ |
|---|---|---:|---:|---:|---:|---:|
| FOLD | 18,425,088 → 5,611,176 字节（Δ −12.22 MiB） | 52,422,560 → 49,453,872（Δ −2.83 MiB） | 185,101 → 174,818 KB | +50.69 MiB | +3 | +14,391 |
| FLAT | 13,584,088 → 8,661,696 字节（Δ −4.69 MiB） | 59,585,552 → 58,113,328（Δ −1.40 MiB） | 155,076 → 157,111 KB | +40.84 MiB | +2 | +6,986 |

记录设备给出的是 120 Hz，高于验收表中的 60 Hz 基准；两种模式都满足 P95 ≤ 20 ms 且超过 50 ms 帧 < 1%。FOLD 的 P95 比 FLAT 高 1.51 ms，仍远低于门槛。用户确认切后台 10 次无异常、手势手动清单无异常、折痕观感可接受。

> 采集注意：两份真机 JSON 的 `frameMs` 都几乎成对重复（10240 次回调，而 44.5 s × 120 Hz ≈ 5340 帧），这是设备/系统成对回调的表现；成对重复不改变百分位与 >50 ms 比例。后续 T15 用系统轨迹或 `FrameTimingMetric` 复核；本次不要求用户重测。

### 折痕质量与降级策略

- **默认保留折线反射（FOLD）**：真机 120 Hz 下 P95 10.78 ms、P99 12.13 ms、无 >50 ms 帧，折痕观感由用户确认为可接受，因此不在原型阶段为性能牺牲折痕。
- **降低档位为裁剪平移（FLAT）**：P95 9.27 ms，比 FOLD 低 1.51 ms；保留相同翻页操作、点击区域和页码锚点，不改变阅读能力。T15 接入正式分页、图片解码和邻页缓存后，若目标机型无法满足帧预算或用户选择减少动画，切换 FLAT；系统禁用动画时直接切页。试验台当前提供手动模式切换用于复测，自动降级与无障碍连续阅读在 T15 落地。

### A16、A17 覆盖情况

| 用例 | 状态 | 已覆盖 | 未覆盖 / 后续 |
|---|---|---|---|
| A16（逐项手势矩阵） | **原型范围通过（含用户真机手动确认）** | 用户在 Xiaomi 2407FRK8EC 上确认手动清单无异常；单元测试覆盖方向锁、回弹/取消、边界阻尼、点击分区、速度窗口、多指；模拟器验证点击、拖动、折线裁切与翻页 | 未逐项留存录屏/自动化真机手势；正式阅读器的滚动/工具栏/进度条语义、反向拖回与快速连击回归在 T15 补测 |
| A17（100 次翻页、切后台 10 次、帧/堆/分配） | **原型范围通过** | 用户真机 Release 包完成 FOLD/FLAT 各 100 次翻页；P95 10.78/9.27 ms，>50 ms 0%；堆与 PSS 无逐页增长；用户确认切后台 10 次无异常、无 ANR/OOM；模拟器三版本冒烟 | 设备为 120 Hz（严于 60 Hz 基准）；帧回调成对重复需在 T15 用系统轨迹复核；未使用 Macrobenchmark；低端设备与真实大书规模未测 |

### 未执行与说明

1. 真机手势矩阵（A16）和切后台 10 次（A17）由用户手动确认，没有独立录屏或逐项日志；本记录不把它们表述为自动化通过。
2. T03 未新增 `connectedDebugAndroidTest` 或 Compose UI 测试；自动化覆盖限于 10 个 `TurnRulesTest` JVM 单测，模拟器采用安装后人工/adb 冒烟。
3. 真机性能数据来自 15:04 构建并签名的测试包；之后源码只做了两处 lint 清理（`LocalResources` 读取与参数顺序），不改变行为。最终源码重新构建、单测与 lint 通过。
4. 试验入口只应在 T03 使用；T15 接入正式阅读器时应移除或隐藏该入口，并在正式发布前复核 [08](08-qa.md) 的生产入口检查项。
5. 120 Hz 真机结果不能替代 T15 的正式分页/图片缓存/系统轨迹性能验证；正式阅读器仍需补测低端机、长书、多图与切后台恢复。

## T04 时间线、详情与手动保存编辑（2026-12-16）

范围：T04 实现标题（可空，≤80 字符）、正文（≤50000 字符）、日期/时间编辑与保存，时间线按「年 月手记」分组并分页、详情页与编辑页、未保存返回确认、保存后重启持久化；草稿/防抖/恢复按 D13 留待 T05，图片、删除、搜索等留待后续任务。

### JVM 单元测试（20/20）

| 测试类 | 用例数 | 覆盖 |
|---|---:|---|
| `ClockProviderTest` | 1 | 可注入时间源 |
| `TurnRulesTest` | 10 | 翻页阈值、速度、方向锁、边界、tap zone（T03 回归） |
| `DiaryDatesTest` | 4 | `LocalDate`/`LocalTime`/`LocalDateTime` 解析与非法输入拒绝 |
| `EntryRulesTest` | 5 | 标题可空与 80 字上限、正文 1..50000、首尾空白去除、全角空格 |
| 合计 | 20 | `:app:testDebugUnitTest` BUILD SUCCESSFUL |

### 仪器测试（16 tests，三台模拟器）

| 设备 | Android | 结果 |
|---|---|---|
| emulator-5554（`sdk_gphone64_x86_64`） | 16 (API 36) | 16 tests, 0 failures |
| emulator-5558（`diary_api31`） | 12 (API 31) | 16 tests, 0 failures |
| emulator-5556（`diary_api26`） | 8.0.0 (API 26) | 16 tests, 0 failures |

用例：`EmptyHomeTest`（1）、`DiarySchemaBaselineTest`（3）、`DiaryDaoBaselineTest`（7，T02 基线回归）、`RoomDiaryRepositoryTest`（5：创建/更新 revision 守卫、删除清空、分页、查询、边界）。`EmptyHomeTest` 在启动 Activity 前删除测试用 `diary.db`，保证手工测试数据不污染空态断言。

### 手动验证（API 36 模拟器，debug 包）

- 清空应用数据 → 空首页 → 写第一篇 → 标题 `T04Test`、正文 `HelloDiary` → 保存 → 详情；返回列表；`force-stop` 后重启，条目仍在（`.work/t04_home.png`、`t04_editor.png`、`t04_filled.png`、`t04_detail.png`、`t04_list.png`、`t04_relaunch.png`）。
- 详情 → 编辑 → 日期由 `2026-12-16` 改为 `2028-02-29`、时间由 `16:06` 改为 `08:05` → 保存 → 详情标题栏显示 `2 月 29 日`、列表显示 `2028 年 2 月手记` 与 `29`、时间 `08:05`；`force-stop` 重启后仍保持（`.work/t04_edit2.png`、`t04_detail2.png`、`t04_relaunch2.png`）。
- 发现并修复：列表日期列原 35dp 且带 10dp end padding，两位数日期被裁成一位；移除 end padding 后恢复正常。

### 边界与未覆盖

- T04 覆盖了 A04/A05 的 T04 范围：可空标题、首尾空白、全角空格、80/50000 上限、空正文拦截、保存/返回确认、日期时间调整、跨月跨年闰日（2028-02-29）与重启持久化；保存使用 `revision` CAS，编辑与删除竞态不会被覆盖。
- 未覆盖（按计划留给后续任务，不得用本记录代替）：T05 自动草稿/防抖/草稿恢复；T05 待补的长正文真实滚动与软键盘 Insets/光标；T06 图片；T08 回收站；T07 搜索；未接系统返回键手势之外的悬浮窗控件与无障碍语义完整验证；未在真机执行 T04（T03 真机数据不替代 T04）。
- 手动验证仅在本机模拟器、测试标题/正文、debug 构建，不能替代正式候选版本的设备矩阵与真实用户数据测试。

### 构建与静态检查

- `:app:lintDebug`：0 errors，8 warnings（均为 T01 既有项：6 × `NewerVersionAvailable`、`ObsoleteSdkInt`、`UnusedResources` paper_grain.jpg）；T04 新增的 `ModifierParameter` 与未使用字符串警告已清零。
- `:app:assembleDebug`：14,221,214 字节；`:app:assembleRelease`（未签名）：9,778,899 字节；`:app:testDebugUnitTest` 通过。
- 最终签名顺序清理后重跑 `:app:connectedDebugAndroidTest`：三台模拟器各 16 tests、0 failures，BUILD SUCCESSFUL（日志 `.work/gradle-connected-t04-all-final.log`）。
- docs 自检由 `python docs/tools/check.py` 输出 5/5 PASS。

## T05 草稿状态机、草稿箱与提交恢复（2026-12-16）

范围：独立 DRAFT 会话、`TextFieldState` 单一编辑源、600 ms 停写防抖与 3 s 最长写入间隔、组合输入暂缓落盘、草稿箱、保留草稿/放弃修改/继续写、完成提交、原文版本冲突另存新篇、写失败回滚、旋转与杀进程恢复。对应 A06–A09；图片、长正文滚动、回收站与搜索留待后续任务。

### JVM 单元测试（23/23）

| 测试类 | 用例数 | 覆盖 |
|---|---:|---|
| `ClockProviderTest` | 1 | 可注入时间源（T04 回归） |
| `TurnRulesTest` | 10 | 翻页规则（T03 回归） |
| `DiaryDatesTest` | 4 | 日期/时间解析与拒绝（T04 回归） |
| `EntryRulesTest` | 5 | 标题/正文校验与预览（T04 回归） |
| `DraftRulesTest` | 3 | 空文本与换行归一、超限/非法字符/元数据校验、码点计数 |
| 合计 | 23 | `:app:testDebugUnitTest` BUILD SUCCESSFUL，0 failures / 0 errors |

### 仪器测试（27 tests，三台模拟器）

| 设备 | Android | 结果 |
|---|---|---|
| emulator-5554（`sdk_gphone64_x86_64`） | 16 (API 36) | 27 tests, 0 failures |
| emulator-5556（`sdk_gphone64_x86_64`） | 12 (API 31) | 27 tests, 0 failures |
| emulator-5558（`Android SDK built for x86_64`） | 8.0.0 (API 26) | 27 tests, 0 failures |

用例构成：`EmptyHomeTest`（1）、`DiarySchemaBaselineTest`（3）、`DiaryDaoBaselineTest`（7）、`RoomDiaryRepositoryTest`（5）、`DraftRepositoryTest`（6）、`EditorInputTest`（3）、`EditorFlowTest`（2），合计 27。

- `DraftRepositoryTest`：打开旧文复制标签/图片且完成前不改原文；过期 `base_revision` 保留双版本并另存新篇；放弃只删草稿且幂等；校验/版号拒绝与迟到 flush 不复活草稿；首次 flush 创建草稿且草稿箱只列非空草稿；SQLite trigger 模拟写失败时 flush 与 commit 均回滚、原文与草稿不变。
- `EditorInputTest`：标题 80/81 整体拒绝且不截断、不移动光标；正文保留 emoji、空行并把 CRLF 归一为 LF，50,000/50,001 UTF-16 单元整体拒绝并显示说明；空的新草稿点完成显示“标题和正文至少填写一项”，输入后才可完成。
- `EditorFlowTest`：新建草稿自动保存后连点完成只生成一篇条目、清空草稿且 `onSaved` 仅一次；外部更新原文后完成弹出冲突对话框，切“另存新篇”后原文保持外部修改、新条目使用草稿内容。

### 手动验证（API 36 模拟器，debug 包）

- **A06 新建草稿恢复**：写第一篇 → 输入标题 `NewDraftAutoSave`、正文 `Line1` / `Line2` → 自动保存后状态“草稿已保存 12-16 17:11” → `force-stop` → 重启 → 草稿箱显示 → 打开恢复（“已恢复草稿 · 保存于…”)→ 完成生成详情，正文保留两段（`.work/t05_home.png`、`t05_editor.png`、`t05_autosave.png`、`t05_drafts.png`、`t05_restored.png`、`t05_completed.png`、`t05_status_saved.png`）。
- **A06/A07 旧文草稿与放弃**：详情 → 编辑 → 在已有草稿上把正文末尾改为 `Line2Edited` → `force-stop` → 草稿箱恢复 → 再输入 `X` 后返回弹“保留草稿?”（继续写/放弃修改/保留草稿）→ 选择放弃修改，草稿箱清空，原文仍为 `Line1` / `Line2`，之后完成旧文编辑只更新该原文（`.work/t05_edit_existing.png`、`t05_drafts2.png`、`t05_restored_existing.png`、`t05_back_nochange.png`、`t05_exit_dialog.png`、`t05_discarded.png`、`t05_original_intact.png`、`t05_existing_completed.png`）。
- **旋转**：新建草稿输入 `RotationTest` 后由竖屏切到横屏（2340×1080），标题仍在、编辑器可用；验证后恢复竖屏（`.work/t05_rotate_before.png`、`t05_rotate_after.png`）。
- **失败与冲突**：A09 的 flush/commit 失败回滚、过期 base_revision 与另存新篇、空内容拒绝由上述仪器测试覆盖；未在本轮手动注入真实磁盘写满（测试用 SQLite trigger 模拟）。
- **状态提示修正**：自动保存成功后原状态文字仍显示“有更改，稍后自动保存”；改为依据 `pending` 状态显示后，等待落盘即显示“草稿已保存”时间。

### 边界与未覆盖

- T05 已覆盖 A06–A09 的模拟器与自动化范围：独立草稿、杀进程恢复到最后成功落盘版本、自动保存与完成屏障、旧文 base_revision 冲突、放弃仅删草稿、失败回滚、旋转保留文字。
- **未执行**：真实中文拼音组合输入、语音输入法替换、IME 撤销/重做、中文软键盘光标与候选栏行为（模拟器只有 LatinIME，无中文输入法）；A08 的 emoji、空行、CRLF→LF、粘贴超限整次拒绝由 `EditorInputTest` 覆盖，但不能替代真实 IME 测试。需在有中文输入法的设备/模拟器上补测后再更新对应放行结论。
- A07 的完成瞬间旋转仅由“横屏保留文本”手动验证，未在点击完成的同一时刻自动旋转；杀进程发生在自动保存之后，未验证组合中文本丢失后的表现（按设计恢复到最后成功落盘版本）。
- 未覆盖 T05 待补的长正文真实滚动与软键盘 Insets、T06 图片选择与重编码、T08 回收站、T07 搜索、系统返回手势之外的悬浮窗控件与无障碍语义完整验证；不得以本记录代替后续任务或正式候选版本真机矩阵。
- 手动验证仅在 API 36 模拟器、debug 包、测试标题/正文上执行；三台模拟器仅验证 `connectedDebugAndroidTest` 与安装冒烟，未在真机运行 T05。

### 构建与静态检查

- `:app:lintDebug`：0 errors，8 warnings（均为 T01 既有项：6 × `NewerVersionAvailable`、`ObsoleteSdkInt`、`UnusedResources` paper_grain.jpg）；T05 新增的 `ModifierParameter` 与未使用字符串警告已清零。
- `:app:assembleDebug`：14,355,274 字节；`:app:assembleRelease`（未签名）：9,852,831 字节；`:app:testDebugUnitTest` 通过。
- 最终源码 `:app:connectedDebugAndroidTest`：三台模拟器各 27 tests、0 failures，BUILD SUCCESSFUL（日志 `.work/t05_connected_final.log`）。
- docs 自检由 `python docs/tools/check.py` 输出 5/5 PASS。

## T05.1 编辑可靠性与山信布局返修（2026-12-16）

基线为 T05 提交 `7688957`。本节是对 T04、T05 原验收记录的补充。测试只使用合成数据。

### 变更及验证结果

| 检查 | 结果 | 证据和边界 |
|---|---|---|
| 构建 | 通过 | Gradle 8.13 离线运行 assembleDebug、assembleRelease、assembleDebugAndroidTest、testDebugUnitTest 和 lintDebug。Release 未签名。Lint 0 错误、8 警告，含 6 项版本提示、资源目录及预留纸纹。 |
| JVM | 31/31 | 新增 EditorAndTimelineTest 的 8 项虚拟时间测试。不依赖真实等待。 |
| Android | API 26 与 API 36 各 34/34 | 独立 x86_64 模拟器，使用 adb 指定对应序列号安装应用与仪器测试包，运行 AndroidJUnitRunner。API 36 首次打包早于 2.json 生成，重新构建并确认两端结构资源用例通过。 |
| 桌面契约 | 5/5 | `python docs/tools/check.py`。另以当前 DAO 提交 SQL 做合成数据核对，正式记录为标准 UUID，原审计通过。 |
| 上轮独立复现 | 5/5 | 原有对照和 4 项失败用例重跑通过。项目内新增用例还会检查分页最终取齐 65 条，不能只靠 endReached=false 通过。 |
| A02 | 部分 | Release 合并清单关闭系统备份与明文流量，无网络和广泛存储权限。正式构建开启 FLAG_SECURE，翻页试验入口与路由仅在 Debug 注册。未做签名 Release 的最近任务截图与弹层实测。 |
| A03 | 通过本次迁移场景 | 含 UUID 冲突、原文和编辑草稿、书章来源、图片、标签、阅读锚点的旧版磁盘库通过 Room 1→2 升级和外键检查。保留两个版本的 schema。 |
| A04 | 通过本次分页场景 | 已有 60 条时刷新并请求更多，旧游标被拒绝，重取后 65 条顺序不变。无标题且以 110 个换行开头的正文正确生成摘要。 |
| A06 | 通过本次恢复场景 | 自动保存后改回初值，写入期间改回初值，回写失败后重试，退出弹窗停留后继续写，连续输入 15 秒均已覆盖。API 36 将写作页退至后台，用 am kill 回收调试进程，再从最近任务选择原任务。进程号变化，正文和保存时间保持一致。新任务从首页进入，已写入内容可由草稿箱恢复。 |
| A07 | 通过本次竞态场景 | JVM 将首写延迟 1.5 秒，继续修改并两次完成。仪器测试通过可控写入阻塞，在完成期间重建 Activity，再恢复写入。两者都仅提交一篇最终正文。Activity 重建与真机旋转动画仍有差别。 |
| A08 | 部分 | InputConnection 组合 shan → shanxin，提交「山信」后替换选区为「山间来信」，正文和落盘内容一致。另测 emoji、换行、非法日期取消、50,000 单元与超限拒绝。模拟器只有 LatinIME，未验证真实中文候选栏、语音输入、撤销重做、长文键盘光标体验。 |
| A09 | 部分 | 旧文从打开到首次落盘之间被改写时按旧基准触发冲突，另存新篇不改原文。模拟事务失败回滚，未填满真实设备存储。 |

### 复跑

从 android-app 目录执行。仪器测试会重置调试库，请使用空白测试模拟器。运行前先确认只连接了指定测试设备。

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

后续归属见 [07 任务表](07-plan.md)。本轮未扩展到 T06 选图、T07 根导航或 T13–16 正式成书。开发文档中的 V1 备份格式与本机 Room 的版本号独立。

## T06　离线配图与共享文件回收

2026-12-16，基于 T05.1 的 9d3e156，Codex 执行。使用隔离的 Android 8.0（API 26）和 Android 16（API 36）x86_64 模拟器，只有程序生成的图片及文字。Room v2 和备份格式 V1 不变。功能入口为编辑器底栏的图片按钮，轻点正文后方的配图可预览、移动和移除。

| 证据 | 覆盖范围 | 实际结果 |
|---|---|---|
| T06-B01 | 离线构建 | Debug、Release、AndroidTest 构建成功。Lint 0 个错误、8 个警告。合并后的 Release 清单无网络和媒体读取权限，禁用系统备份与明文流量。 |
| T06-B02 | 回归 | JVM 35/35，AndroidJUnitRunner 两台各 43/43，Python 数据契约 5/5。 |
| T06-A10-1 | 系统选图与重启 | API 26 打开文档选择器后取消，空白页没有保存提示。再选一张、删除相册原件并强停重启，从草稿箱恢复图片并完成。另测移除唯一配图，空白日记不能完成。API 36 照片选择器按指定顺序多选两张，预览将首图后移并完成，删除相册原件后强停重启，时间线缩略图和详情两张图的次序与调整后一致。 |
| T06-A10-2 | ImageLifecycleTest | 连续导入九张，拒绝第十张、重复摘要、错误格式、截断文件、动画标记及超过 25 MiB 的流。覆盖透明 PNG、静态 WebP、长边采样、八种 JPEG EXIF 方向与镜像、去除作者信息、缩略图和纯图片提交。拒绝覆盖同名损坏文件，缺图时完成和另存均会被阻止，移除缺图后仍可保存文字。 |
| T06-A10-3 | EditorAndTimelineTest | 选图之前等待文字保存，取消不重复写入。失败后不能完成，支持重试或跳过并按顺序继续。延迟写入、重复、移动、移除失败、仅图片变化后退出均通过。 |
| T06-A11-1 | ImageRecoveryTest | 两台均在独立磁盘库复测四个中断位置。API 36 另逐次实际强停测试进程，再用新进程打开同一数据库并恢复。四次均通过，原有正文始终可读。 |
| T06-A11-2 | ImageLifecycleTest | 草稿、回收站和书章共享同一文件。移除草稿、永久删除原文后书章仍可读，最后一处关联移除后回收 asset、图片及缓存。对照使用 DAO 和测试夹具，回收站、书架交互分别留给 T08、T13。 |

### 复跑与中断位置

在 android-app 目录运行以下命令。只使用空白测试模拟器，EmptyHomeTest 会重建调试数据库。首次解析依赖需要获取 AndroidX ExifInterface 1.4.2，之后可离线构建。

~~~powershell
.\gradlew.bat --offline :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
.\gradlew.bat --offline :app:connectedDebugAndroidTest
~~~

普通测试通过抛出受控异常和重新开库模拟中断。另做进程级测试时，安装两个 Debug 包，在独立模拟器用 AndroidJUnitRunner 选择 dev.localdiary.app.data.files.ImageRecoveryTest。首次传入参数 pauseImageAt，读取调试应用 no_backup/image-recovery-test/ready 中的检查点，确认相同后在 60 秒内强停调试应用。随后用 verifyImageAt 传入相同检查点，断言恢复结果。每轮使用独立的 image-recovery-test.db 和测试目录。

| 检查点 | 中断时机 | 恢复结果 |
|---|---|---|
| moved | 已移动最终文件，尚未写入资产行 | 无引用文件及暂存文件回收 |
| inserting | 已写资产行，事务尚未写文档关联 | 未提交事务回滚，无孤儿行和残留图片 |
| removing | 已执行删除关联，事务未提交 | 关联恢复，原图摘要一致，可解码 |
| unlinked | 删除关联已提交，尚未开始物理清理 | 孤儿行、图片和暂存文件均回收 |

### 剩余风险

未在实体手机、厂商云相册离线模式、真实低存储或突然断电下验证。极限像素、输出超过 16 MiB 的缩小重试及不同厂商损坏图片解码行为仍需补充设备样本。只有已经写入草稿的图片可在进程终止后恢复，未处理的选择需要重选。T06 未提供整库备份、换机和恢复界面。

## T07 日历、元数据、搜索、收藏与返回位置

2026-12-16，基于 T06 的 dd610e7。使用全新隔离的 API 26、36 x86_64 模拟器和合成数据。沿用 Room v2，未新增依赖。Release 合并清单保持关闭系统备份，无网络、定位或广泛媒体读取权限。

### 复现及结果

在项目根目录执行 `python docs/tools/check.py`，数据契约 5/5 通过。进入 android-app 后执行下列命令。Windows 上出现过旧构建进程占用 classes.jar，停止旧 Gradle 守护进程后重新构建通过。

~~~powershell
.\gradlew.bat --offline --max-workers=2 "-Pkotlin.compiler.execution.strategy=in-process" :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
~~~

Debug、AndroidTest、Release 构建通过。JVM 39/39。Lint 0 错误、8 条既有警告、1 条提示。仅在空白测试设备安装 Debug 及 AndroidTest 包，分别指定序列号运行 `adb -s <serial> shell am instrument -w dev.localdiary.app.debug.test/androidx.test.runner.AndroidJUnitRunner`。EmptyHomeTest 会清空调试库。API 26 和 API 36 分别通过 48/48。API 26 另实际操作写作、收藏、返回首页、切换日历及搜索并检查截图。

| 场景 | 验证结果 |
|---|---|
| A04 分页与返回 | 同日同分钟 65 篇，三页顺序一致，草稿、章节、回收记录不进入日期列表与计数。刷新保留此前加载范围。搜索第二页编辑标题后回到原条目，关键词保留。 |
| A05 日历 | 跨 2027、2028 年切月，选择空白的 2028-02-29，填入标题、心情、地点、标签后完成，返回当天计数为 1。切换根标签保留选中日。注入上海与檀香山时区的测试时钟，原日期计数不变。另测 0001 年 1 月、9999 年 12 月。 |
| A12 搜索 | 验证标题、正文、地点、标签，含渡口、100%、下划线、ASCII 大小写。界面叠加收藏、心情、精确标签、地点，取消收藏后退出详情，零结果与清空正常。JVM 模拟慢旧查询晚于新查询返回，旧结果未覆盖新条件。 |
| 草稿和收藏 | 单独修改、清空、立即退出、恢复、重复井号、NFC、标签排序及长度边界。收藏只前推匹配的草稿基准，旧冲突未绕过。用触发器阻止基准更新时，收藏与版本一起回滚。 |

### 搜索耗时与未验证项

DraftRepositoryTest 在内存 Room 库写入 1 万篇短文，按无命中词扫描，预热 3 次后采样 30 次，计时不含输入防抖。API 26 的中位数 60 ms、P95 67 ms，API 36 的中位数 57 ms、P95 137 ms。这是模拟器 Debug 测量。未执行实体机 Release 磁盘库性能验收、真实系统切换时区或中文输入法组合测试。搜索条件由当前页面的 ViewModel 持有，进程被终止后需重新输入。窄屏、大字号及 TalkBack 留待 A24 专项验证。

## T08 回收站、恢复及永久删除

2026-12-16，基于 T07 的 cc37ac0，使用两台隔离的 x86_64 模拟器和合成数据。沿用 Room v2，无新增依赖。Release 合并清单中 allowBackup 为 false，无网络、定位或广泛媒体读取权限。

### 复现和结果

沿用 T07 的离线 Gradle 命令、安装和测试方式。Debug、AndroidTest、Release 构建通过，JVM 39/39，Lint 0 错误、8 条警告、1 条提示。在仓库根目录运行 `python docs/tools/check.py`，5/5 通过。API 26、36 各通过 56/56。API 36 首次运行时模拟器进程意外退出，原因未确定。重启后从头跑完全部测试，按完整轮次计数。

| 验收场景 | 证据 |
|---|---|
| R05、A13 草稿和恢复 | TrashRepositoryTest 验证有编辑草稿时原文和草稿都保留。处理草稿后移入，时间线、月历、搜索、收藏和候选项隐藏。恢复后核对完整字段、标签、配图、ID 与版本。 |
| 永久删除与清空 | 单篇旧确认在书名变化、恢复后再移入时失效。新增回收记录时，旧清空确认失效。65 篇跨页清空，注入删除错误验证全部回滚，重试后保留活动日记和草稿。 |
| A13 书籍和图片 | ImageLifecycleTest 用两本书引用同一张实存 JPEG。永久删除原文后验证章节配图可解码、锚点仍在。测试库依次删除两本书，最后一个引用消失后才清理图片和缓存。另测 52 张图跨批回收，草稿共用的一张保留。注入 asset 删除错误，已提交操作仍成功，重启补偿回收。 |
| 界面 | TrashFlowTest 从空首页恢复最后一篇、只读预览、核对书名与章号、取消最终确认、再次确认永久删除。从「我的」清空并验证带草稿原文可进入处理流程。API 26 另实际新建、移入、强停后预览，在最终确认按钮未按下时再次强停，重启后仍可恢复，再重启首页可见。 |

### A11 进程中断

沿用 T06 的独立测试库和 `pauseImageAt`、`verifyImageAt` 流程。常规套件覆盖原有四处和新增两处。API 26 和 API 36 均对下列两处分别执行强停并重新运行验证。

- `purging` 在 DELETE 后、事务提交前中断。重新打开后回收记录、图片关联和文件仍在，图片可解码。
- `purged` 在提交后、清理文件前中断。重新打开后原文和关联已删除，启动恢复移除孤立图片记录和文件。

未做实体机断电测试。书籍由测试库创建和删除，当前「查看相关书籍」仅展示只读列表和章节位置。T13 交付正式书架时需再走一次成书、跳转和删书的界面流程。

## T09 备份 V1 编解码与临时库验证

2026-12-17，基于 T08 的 61072ed。无新增依赖，Room 仍为 v2。使用全新 API 26 和 API 36 x86_64 模拟器与合成数据。沿用 T07 的离线 Gradle 构建和指定设备安装测试流程。运行全套测试前须确认是空白测试设备，EmptyHomeTest 会清空调试数据库。

### 复现与结果

在仓库根目录运行 `python docs/tools/check.py`，通过 5/5。在 android-app 目录执行下列命令。

~~~powershell
.\gradlew.bat --offline --max-workers=2 "-Pkotlin.compiler.execution.strategy=in-process" :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
# 按实际测试设备替换序列号，安装同一轮两个 Debug 包后单独复现备份检查
adb -s emulator-5580 shell am instrument -w -e class dev.localdiary.app.data.archive.ArchiveValidatorTest dev.localdiary.app.debug.test/androidx.test.runner.AndroidJUnitRunner
~~~

Debug、AndroidTest、Release 构建通过。JVM 44/44，含 5 项新增编解码测试。Lint 0 错误、8 条既有警告、1 条提示。API 26 和 API 36 全套各通过 63/63，含 7 项新增备份测试。API 36 首轮通过备份测试后，在 ReviewFlowTest 期间模拟器进程退出，原因未确定。关闭 API 26 后独立重跑 API 36，以完整轮次计数。Release 合并清单无网络、定位、广泛媒体权限，allowBackup 为 false。检查三个 APK 的归档目录，样包只进入 AndroidTest。

| 场景 | 结果 |
|---|---|
| A19 有效样包与本地重打包 | 从 valid-v1.zip 读入独立磁盘临时库，得到 2 篇活动、1 篇回收站、2 个草稿、1 章、1 本书、1 张图片和 2 个锚点。沿用样包导出时间，校对清单、3794 字节记录和图片。用 ArchiveWriter 生成新 ZIP 后重新校验，逐项比对解压后的原始字节。改动等长图片后写出失败。 |
| A19 分页 | 空库生成零字节记录。70 篇长文和 140 个标签跨批导出，包含 SQLite BINARY 与 UTF-16 顺序不同的字符。重新导入另一临时库再导出，清单与记录相同。 |
| A20 不可接受的内容 | 拒绝 future、hash、broken-ref 三个样包。另测同名条目、额外文件、缺图、非普通文件、目录截断、超大清单、超长行、错误编码、重复键、未知字段、类型错误和错序。即使更新散列，非法日期、错误草稿目标、图片位置缺口、章序不连续、越界或切开 emoji 的锚点仍被拒绝。已永久删除的来源和待解决的草稿版本冲突允许通过。 |
| 临时文件生命周期 | 检查取消时释放临时库与图片。模拟启动残留目录并运行清理，保留活动任务与其他目录。验证失败后单独的对照库、图片引用及对照文件保持原状。 |

本轮只验证归档层。没有接入系统文件选择器或写回正式库。未跑实体机、容量上限全尺寸文件、真实进程中断、磁盘满或异机恢复。T10–12 继续覆盖这些流程。

## T10 数据管理、完整备份导出/校验与 TXT 交换

2026-12-17，基于 T09 的 18381a0。使用隔离的 API 26 和 API 36 x86_64 模拟器与合成数据。无新增运行时权限，Room 仍为 v2，新增 DataStore 偏好只保存最近一次成功校验时间。第一次构建时本机 Gradle 缓存缺少 `androidx.exifinterface:exifinterface:1.4.2`，联网解析后完成构建；之后可在 `android-app` 目录按下列命令复现。

### 复现与结果

在仓库根目录执行 `python docs/tools/check.py`，数据契约 5/5 通过（Windows 无系统 Python 时使用之前记录的内置解释器也可以）。进入 android-app 后执行：

~~~powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
.\gradlew.bat :app:connectedDebugAndroidTest
~~~

Debug、AndroidTest、Release 构建通过。JVM 52/52，Lint 0 错误、8 条既有警告（依赖版本提示 6、`mipmap-anydpi-v26` 1、既有 `paper_grain` 1）。API 26 和 API 36 全套各通过 74/74，其中 T10 新增 Android 测试 11 项（BackupManagerTest 6、TxtManagerTest 5）及 JVM TextExchangeTest 8 项。测试前确认空白设备；EmptyHomeTest 会清空调试库。API 36 首轮带窗口模拟器在 ReviewFlowTest 期间进程退出，改用无窗口参数从头完整运行；API 26 启用同一测试轮次也通过 74/74。

| 场景 | 结果 |
|---|---|
| A19 完整备份导出与回读校验 | BackupManagerTest 覆盖新建目标写出、重新打开校验、`lastVerifiedMs` 更新、空目标、校验失败保留目标。API 36 手动通过系统文件选择器把 439 B 空库备份保存到 Downloads（默认名 `Diary-20261217-102240.zip`），页面显示“备份已导出并完成回读校验”，并显示使用中/回收站/草稿/图片计数。 |
| A21 取消、空间和失败清理 | BackupManagerTest 验证编辑会话未落盘时返回 `EDITOR_PENDING`、目标被删除、维护状态结束并通知编辑器恢复；空间预检失败映射为 `SPACE` 并删除本次新目标；取消写出后无残缺文件；维护期间新编辑器会话被拒绝。导出维护锁覆盖记录与媒体写出，回读校验前释放。 |
| A22 TXT 导入导出 | TxtManagerTest 覆盖 UTF-8 BOM、CRLF 规范化、非法编码/空文件/超过 256 KiB/超过 50,000 字拒绝且不写库、文件名转合法标题或留空、同名两次生成两份独立草稿、只含正文导出 LF/UTF-8 无 BOM、空正文返回 Empty、失败删除本次目标。API 36 手动将 26 B 的 `t10_import.txt` 导入为标题 `t10_import`、正文两行的草稿并完成成篇；详情页导出 `Entry-20261217-102925.txt`，实际 22 B，内容为 `山中笔记\n第二行`。 |
| 数据管理界面 | API 36 手动进入“数据与备份”：显示日记数据库 156 kB、图片 0 张、备份范围说明和未校验提示；导出完整备份后显示成功摘要；用“校验备份文件”重新选择同一 ZIP 显示“校验通过：使用中 0 篇 · 回收站 0 篇 · 草稿 0 篇 · 图片 0 张”。导出/校验期间显示进度对话框和取消入口；详情页显示“导出正文”，编辑器在维护期间显示覆盖层（实现见 EditorScreen，未单独做手工并发验收）。 |

证据路径（均在工作区忽略目录 `.work/`）：`t10_data.png`、`t10_export_done.png`、`t10_check.png`、`t10_import_editor.png`、`t10_txt_export.png`、`t10_connected_all2.log`、`t10_connected_api26.log`、`t10_connected_api36_final.log`、`t10_build_final.log`。这些路径只作本机复现证据，不随仓库提交。

### 未验证项

本轮验证的是模拟器、合成数据和系统 Downloads 选择器；未执行实体机、2 GiB/3 GiB 容量上限全尺寸文件、真实磁盘写满、导出期间进程强杀、云端 SAF 提供方错误、恢复写回正式库（T11）和跨设备恢复（T12）。`TxtManagerTest` 与数据管理界面使用 Fake/模拟数据；编辑器维护覆盖层尚未用真实编辑器会话并发手工复测。自动测试中的“取消”是协程取消，不等同于真实进程杀掉后的恢复验证。

## T11 空库恢复与失败回滚

2026-12-17，基于 T10 的 ba12e09。使用 API 26、API 31 与 API 36 x86_64 模拟器及合成数据，无新增依赖，Room 仍为 v2。沿用 T09/T10 的离线 Gradle 与指定设备安装测试方式；运行全套前须确认空白测试设备（EmptyHomeTest 会清空调试库）。

### 复现与结果

在仓库根目录运行 `python docs/tools/check.py`，通过 5/5。在 android-app 目录执行下列命令。

~~~powershell
.\gradlew.bat --offline :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
.\gradlew.bat --offline :app:connectedDebugAndroidTest
# 只跑恢复相关测试（按实际设备序列号替换）
.\gradlew.bat --offline :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.localdiary.app.data.backup.RestoreManagerTest,dev.localdiary.app.feature.data.DataManagementRestoreScreenTest
~~~

Debug、AndroidTest、Release 构建通过，JVM 52/52（本轮未新增 JVM 用例），Lint 0 错误、8 条既有警告、1 条提示。API 26、API 31 全套各通过 87/87（T10 74 项 + RestoreManagerTest 10 项 + DataManagementRestoreScreenTest 3 项）。API 36 定向恢复测试 13/13 通过；API 36 全套在 71/87 后于 ReviewFlowTest 期间模拟器进程退出，重启（含 `-wipe-data`、无窗口参数）重试仍未完成，未计为通过。API 26/31 的 87/87 取得于给 ReviewFlowTest 增加输入等待之前；此后该测试文件只重新编译，未重跑全量。T09/T10 已记录 API 36 在 ReviewFlowTest 期间模拟器进程退出的同类环境问题。

| 场景 | 结果 |
|---|---|
| A19、A23 空库恢复与计数 | RestoreManagerTest 在隔离磁盘库恢复有效样包后逐表核对六表记录、草稿、回收站、书籍、锚点和图片文件，`RestorePreview.summary` 返回使用中 2 篇、回收站 1 篇、草稿 2 篇、图片 1 张、书籍 1 本；第二次向非空库恢复返回 NOT_EMPTY 且目标库和文件不变。API 36 手动清空调试数据后通过系统 DocumentsUI 选择 valid-v1.zip，确认弹窗显示备份时间 2026-12-15 20:00 与相同计数（4.7 kB），确认后返回首页，时间线出现“同一分钟的另一个日记。”与“江边散步”，封面与书籍数据可读。 |
| A21 失败与回滚 | RestoreManagerTest 覆盖空间不足、图片散列/解码失败、目标图片同名不同内容、图片移动失败、数据库事务失败（图片移动后注入 onBeforeDatabaseSwap）等：图片移动失败会删除本次已移动文件并保留原有有效图片；数据库失败后回滚、删除本次新建图片，原库仍可打开，维护状态释放。提交成功后的失败不再删除已提交图片（`committed` 标记）。 |
| 恢复界面 | DataManagementRestoreScreenTest 3 项验证预览确认/取消路径、恢复中不可取消且显示保持前台提示、非空目标显示 `data_error_not_empty`。API 36 手动走通“数据与备份→从备份恢复→选择 ZIP→确认恢复→首页”；恢复成功 Snackbar 计数提示已由 NavHost→DiaryRoots→TimelineScreen 接线，但截图时提示已消失，未留存画面证据。 |

证据路径（均在工作区忽略目录 `.work/`）：`t11_targeted_tests.log`、`t11_restore_test.log`、`t11_connected_all.log`、`t11_connected_api36.log`、`t11_build_lint.log`、`t11_review_test.log`；截图 `t11_data_open.png`、`t11_picker.png`、`t11_preview.png`、`t11_restored_home.png`。这些路径只作本机复现证据，不随仓库提交。

### 未验证项

本轮只验证模拟器、合成数据和系统 Downloads 选择器；未执行实体机、2 GiB/3 GiB 容量上限全尺寸文件、真实磁盘写满、恢复过程中强杀进程、云端/第三方 SAF 提供方、恢复成功计数 Snackbar 的画面证据、跨设备恢复（T12）。API 36 全套受 ReviewFlowTest 期间模拟器退出影响，仍未完成完整轮次；该失败的测试侧等待修改尚未在 API 26/31 复跑验证。
## T12 第二台空白设备恢复演练

2026-12-17，基于 T11 的 fcc361f。两台独立的 x86_64 模拟器使用同一 Debug APK：设备 A 为 API 31（`diary_api31`，Android 12，emulator-5556），设备 B 为 API 26（`diary_api26`，Android 8.0，emulator-5558）。两台均以 `-wipe-data` 启动并清空应用数据；不依赖网络。设备 A 先用 T11 的系统文件选择器恢复样包 `valid-v1.zip` 以形成六表非空数据，再从系统 CreateDocument 导出完整备份；导出 ZIP 经主机中转复制到设备 B 的 Downloads，设备 B 在空库状态通过系统选择器恢复。该套流程验证真实写出的备份包跨设备传输与恢复，但数据来源是合成样包，不是手工新写的日记。

### 复现与结果

设备 A 数据管理页显示日记数据库 247 kB、图片 1 张 / 198 B；导出文件为 `Diary-20261217-131657.zip`，大小 1632 B，SHA-256 为 `d0201379eb7afb8cae82e4a2f7650ddf3a03ae893101b59883ea26b6ade5285a`，导出后页面显示上次校验通过 2026-12-17 13:17。设备 B 恢复前为空白首页；选择该 ZIP 后预览弹窗显示备份时间 2026-12-17 13:17、使用中 2 篇、回收站 1 篇、草稿 2 篇、图片 1 张、书籍 1 本、文件大小 1.6 kB；确认后返回首页，显示“同一分钟的另一个日记。”与“江边散步”及配图。恢复后设备 B 显示“尚未成功校验过备份”，与设备 A 的最近校验时间不同，确认设置偏好未随备份迁移。

两侧强制停止后通过 `run-as` 导出数据库、WAL、SHM 与原始图片，用 Python sqlite3 逐表逐行比较：`book` 1 行、`document` 6 行（ENTRY 3、DRAFT 2、CHAPTER 1）、`document_tag` 2 行、`asset` 1 行、`document_image` 2 行、`anchor` 2 行；六张业务表及 `room_master_table`、`android_metadata` 均逐行相等，图片 SHA-256 均为 `8894202f5df9c5a6eef2c94078fae31add092d7e04a6153032f0b43b80a3c411`。核对的书为“十二月”，章节快照为“江边散步”，锚点为 BOOKMARK（block=1）与 PROGRESS（block=0, offset16=5）。之后在设备 B 再次选择同一 ZIP，页面显示“未恢复，现有数据已保留……本机已有日记数据，不能覆盖或合并；现有数据已保留。”再次导出设备 B 数据库后六表仍与设备 A 逐行相等。

| 场景 | 结果 |
|---|---|
| A23 第一次恢复 | 设备 B 空库恢复成功；首页可见 2 篇活动日记、图片缩略图；六表逐字段一致，图片逐字节一致；草稿、回收站、书籍、标签、图片关系和锚点计数与内容一致。 |
| A23 第二次恢复拦截 | 设备 B 已非空后选择相同 ZIP，返回非空保护提示，未覆盖或合并；再次核对数据未变化。 |
| 书籍与锚点 | 书籍行、章节快照正文、标签、图片关联、BOOKMARK 与 PROGRESS 锚点均随备份恢复并在两台设备一致。当前 T12 版本尚无正式书架界面（T13 交付），因此“重新打开书/阅读章节”的界面验收留待 T13/T16 复验，本轮只做数据层核对。 |

证据路径（工作区忽略目录 `.work/`）：`t12_a_export.zip`、`t12_a/`、`t12_b/`、`t12_compare.py`、`t12_compare.log`，以及截图 `t12_a_home.png`、`t12_a_data.png`、`t12_a_preview.png`、`t12_a_seeded.png`、`t12_a_create.png`、`t12_a_exported.png`、`t12_b_home.png`、`t12_b_picker4.png`、`t12_b_preview.png`、`t12_b_restored.png`、`t12_b_blocked.png`、`t12_b_blocked2.png`。这些路径只作本机复现证据，不随仓库提交。

### 未验证项

本轮使用同一主机上的两台模拟器与主机中转文件，不是实体设备之间的真实传输；验证了 API 31 到 API 26 的跨版本恢复。未执行实体机、实体机之间不经过主机的文件传递、云端 SAF 提供方、API 36、超大备份、真实磁盘写满、恢复过程中强杀进程。备份源数据由样包恢复而来，不是设备 A 手工全新写入。书籍阅读界面的锚点跳转与章节显示需等 T13 书架和 T16 真实书籍恢复后再验。

## T11.1 边界测试返修

2026-12-17，基于 T12 的 `a4e0a55`，处理用户提交的 T11 边界测试报告。报告证据位于仓库外 `D:\Diarys\T11-qa-evidence\`：`T11BoundaryTest.kt`、`API26.xml`、`API31.xml`，报告记录新增 8 项边界测试在 API 26/API 31 各 5 通过 3 失败。本轮将 `T11BoundaryTest.kt` 纳入 `android-app/app/src/androidTest/java/dev/localdiary/app/data/backup/`，并新增 1 项恢复空间边界测试与 1 项 JVM 容量预警规则测试；未改数据库 schema、未新增依赖。

### 复现与修复

| 缺陷 | 根因与修复 | 回归证据 |
|---|---|---|
| BUG-01 旧备份可被当作本次导出成功 | 导出路径现在保留 `ArchiveWriter.writeLocked` 返回的 `ManifestV1`，回读结果必须与本次清单完整相等，否则返回 `VERIFY_FAILED` 且不更新 `lastVerifiedMs`；独立 `checkBackup` 仍可校验旧包自身。 | `T11BoundaryTest.rejectOldReadbackWithSameCounts`（旧包导出时间 `1800000000000`，最近校验保持该值）；原 `BackupManagerTest` 6 项继续通过。 |
| BUG-02 双 BOM 空 TXT 可导入 | `TextExchange.parseImport` 的空内容判定将空白字符与剩余 `U+FEFF` 都视为空，正文内部的 FEFF 保留。 | `T11BoundaryTest.rejectDoubleBomOnly`；`TextExchangeTest.parseImportRejectsBlankAndBomOnlyFiles` 新增双 BOM 与内部 FEFF 断言。 |
| BUG-03 前导换行草稿预览为空 | `DocumentDao.drafts()` 的 96 单元预览先按 timeline/search 的同一空白清单位执行 `ltrim` 再 `substr`。 | `T11BoundaryTest.previewSkipsLeadingBlankLines`（96 个换行后显示「正文首行」）。 |
| 恢复空间估算重复计入已占空间 | 恢复预览与提交阶段只预留尚未占用的 `recordsBytes*6 + 64MiB`；源包、暂存库和暂存图片已存在，图片提交为同卷原子移动，不复制媒体。 | 新增 `T11BoundaryTest.restoreReservesOnlyRemainingDiskGrowth`（可用空间恰好等于剩余增长时恢复成功）。 |
| 容量预警漏 256 MiB 记录文件阈值 | `usage()` 用计数输出流扫描记录字节；`isBackupNearLimit` 统一检查图片数 80%、总占用 80%、ZIP 80% 与记录文件 80%，扫描 LIMIT 失败视为接近上限，非 LIMIT 异常不误报。 | 新增 `BackupLimitRulesTest.nearLimitCoversEveryArchiveLimitAtEightyPercent`（JVM）。 |

### 构建与测试

~~~powershell
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
.\gradlew.bat --offline :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
# 定向备份相关测试（API 26 + API 31）
.\gradlew.bat --offline :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.localdiary.app.data.backup.T11BoundaryTest,dev.localdiary.app.data.backup.RestoreManagerTest,dev.localdiary.app.data.backup.BackupManagerTest
.\gradlew.bat --offline :app:connectedDebugAndroidTest
~~~

- JVM 53/53 通过（T11 的 52 项 + `BackupLimitRulesTest` 1 项；`TextExchangeTest` 仍为 8 项方法，但增加了双 BOM/内部 FEFF 断言）。`T11BoundaryTest` 现为 9 项，`RestoreManagerTest` 10 项，`BackupManagerTest` 6 项；定向备份测试在 API 26（emulator-5558）与 API 31（emulator-5556）各 25/25 通过。
- 全量 instrumentation 共 96 项（原 87 + 纳入 QA 8 + 本轮空间测试 1）：API 26 在双设备并行运行时 96/96 通过；API 31 同次 95/96，唯一失败是 `ReviewFlowTest.leapDayPrefillMetadataFavoriteAndReturnToSelectedDay` 在 `ReviewFlowTest.kt:102` 等待「旅行」超时。随后隔离 API 26、仅保留 API 31 重跑全套，API 31 96/96 通过。该 `ReviewFlowTest` 等待属于既有 UI 测试稳定性问题（T11 文档已记录 API 36 同类现象及其等待修改），与本轮备份逻辑无关；本轮未修改该测试或扩大 T11.1 范围，保留为已知测试脆弱点。
- Debug、AndroidTest、Debug/Release 构建通过；Lint 0 错误、8 条既有警告、1 条提示（与 T11 相同）。证据日志（工作区忽略目录）：`t11_1_targeted.log`、`t11_1_full.log`、`t11_1_full_api31.log`、`t11_1_review.log`、`t11_1_review_single.log`、`t11_1_build_lint.log`。

### 未验证项与观察项

本返修未新增代码真实数据，不涉及真机、中文输入法或 SAF 提供方的新验证；QA 报告中“真实磁盘写满/断电强杀、近 2 GiB 大包、数万篇/大量图片性能、第三方云盘提供方”等未验证项继续保留。`usage()` 的完整记录字节扫描在超大库（数万篇/接近 256 MiB 记录上限）上的耗时和 UI 响应尚未做容量/性能测试，列为后续容量测试观察项。

## T13 书架、选篇排序、章节快照与书籍管理

2026-12-17，基于 T11.1 的 `47656d9`（其父为 T12 的 `a4e0a55`）。使用 API 31（`diary_api31`，Android 12，emulator-5556）与 API 26（`diary_api26`，Android 8.0，emulator-5558）x86_64 模拟器及合成数据；未新增依赖与权限，Room 仍为 v2，未改 DDL。新增 `domain/BookRules.kt`、`domain/model/BookModels.kt`、`data/db/dao/BookProjections.kt` 与 `feature/book/`（`BookCover`、`ShelfScreen/ViewModel`、`BookDetailScreen/ViewModel`、`BookCreateScreen/ViewModel`），扩展 `BookDao`、`DocumentDao`、`DiaryRepository`、`RoomDiaryRepository`、`Routes`、`DiaryNavHost`、`DiaryRoots`、`DetailScreen`、`TrashScreen/ViewModel`、`SearchScreen` 与 `strings.xml`，并新增 `BookRulesTest`（JVM）、`BookRepositoryTest`、`BookUiTest`（instrumentation）。

### 实现范围

- 根导航：第四个根标签由「收藏」改为「书架」；「收藏」改为首页与「我的」进入的独立子页 `FavoritesRoute`。书架按 `created_ms`、`id` 倒序显示书名、封面、篇数与图片数，并提供「制作新书」、空书架与失败重试状态。
- 书籍详情：展示封面、书名、篇数/图片数、成书时间与目录（章节为独立 `CHAPTER` 快照，摘要先 `ltrim` 再截取 96 个 UTF-16 单元）；「上次读到第 N 章」只读取 `PROGRESS` 锚点的 `ordinal + 1`，本任务不写锚点。支持改名（trim 后 1–40 字、不含换行/制表符）与删除确认（明确提示原文已永久删除时可能失去最后副本）。
- 制作新书：入口为书架「制作新书」与日记详情「收入新书」（预填该篇）；选篇只列活动正式 ENTRY（排除回收站与草稿），按日期、分钟、id 升序稳定游标分页（每页 60），支持日期范围、标签筛选与「加载更多」；已选默认按同一顺序排列，可上移/下移、移除或清空，最多 365 篇。书名、封面（`CLOTH`、`CLOTH_GREEN`、`CLOTH_RED`，默认 `CLOTH`）与篇数在界面和仓库两层校验。
- 成书事务：持 WriteGate 进入单个 Room 事务；先核对每篇来源为未删除的 ENTRY、非草稿且 `revision` 与选择时一致，并在注入 `AssetStore` 时核对资产行、原图存在可读、字节数与 SHA-256 摘要；按列表顺序写入 `book` 与独立 `CHAPTER`（新 ID、`source_id` 为原 ID、`ordinal` 从 0 连续，复制标题/正文/日期/分钟/时区/心情/地点，收藏清零、`revision=1`），再复制标签与图片引用；复制后用重新查询得到的标签/图片行数与来源计数核对（不再把 `INSERT … SELECT` 的返回值当行数），提交前复核章节数、ordinal 连续且 `source_id` 非空。来源变化返回 `EntriesChanged` 并移除变化项，图片缺失返回 `ImageMissing`，均不写入并整本回滚。
- 改名与删书：`renameBook` 只更新 `book.title`；`deleteBook` 在事务内删除书籍行（外键级联章节及其标签、图片关联与锚点），提交后按章节的图片摘要调用 `reclaim` 复查共享图片：仍被原日记或其他书章引用的图片保留，删到最后一处才回收 asset 与原图。原日记的正文、版本、标签、图片与收藏不受影响。
- 回收站联动：删除确认弹窗的「查看相关书籍」由内嵌只读列表改为导航到正式书架的相关书页（`Routes.bookRelated`）；弹窗打开期间回到前台会按 `sourceId` 重新生成删除计划，版本集合变化时关闭弹窗、刷新列表并提示「内容已变化，请重新确认要删除的日记。」。`TrashFlowTest` 的返回按钮改为按图标内容描述定位。

### 构建与测试

~~~powershell
.\gradlew.bat --offline --console=plain :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
.\gradlew.bat --offline :app:connectedDebugAndroidTest
# 只跑 T13 相关测试（API 31）
.\gradlew.bat --offline :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=dev.localdiary.app.data.repo.BookRepositoryTest,dev.localdiary.app.feature.book.BookUiTest,dev.localdiary.app.feature.TrashFlowTest"
~~~

- JVM 56/56 通过（T11.1 的 53 项 + `BookRulesTest` 3 项）。`BookRulesTest` 覆盖 1/365 篇接受、0/366 篇拒绝、重复篇目、空/纯空白/超长/含换行书名、非法封面、trim 与封面常量。
- 全量 instrumentation 104 项（T11.1 的 96 项 + `BookRepositoryTest` 6 项 + `BookUiTest` 2 项）：API 31 104/104 通过（`t13_connected_api31.log`）；API 26 104/104 通过（`t13_connected_api26.log`，结果 XML 为 `tests=104 failures=0 errors=0 skipped=0`）。T13 定向（`BookRepositoryTest`、`BookUiTest`、`TrashFlowTest`）在 API 31 10/10 通过。
- `--offline` 的 `testDebugUnitTest lintDebug assembleDebug assembleRelease` 通过（`t13_offline_build_final.log`）；Lint 0 错误、8 条既有警告、1 条提示（与 T11.1 相同）。
- 全量测试后做了不改变运行逻辑的清理：删除因弹窗改为导航而不再使用的 `trash_shelf` 字符串（消除本轮新增的唯一一条 `UnusedResources` 警告）、拆分两条误与既有字符串并到同一行的资源、去除 `TrashFlowTest.kt` 的意外 UTF-8 BOM。清理后重新通过离线 JVM 单测/Lint/Debug/Release 构建，并在 API 31 重跑定向 instrumentation 10/10 通过（`t13_targeted_post_cleanup_api31.log`）；全量 104 项结果取得于该资源清理之前，未在清理后重跑 API 26 全量。

| 场景 | 结果 |
|---|---|
| A13、A14 成书与调序 | `BookUiTest.shelfCreatesOrderedBookRenamesAndDeletesWithoutTouchingEntries`：空书架 → 「制作第一本书」→ 书名「山路」、青布封面 → 选择「第一篇」(12-16) 与「第二篇」(12-15) → 下移「第二篇」后生成 → 详情显示第 1 章「第一篇」、第 2 章「第二篇」→ 改名「远行」并确认 → 删除书后回到空书架 → 切回「日记」两篇原文仍在且 `books()` 为空。`BookRepositoryTest.createBookCopiesOrderedSnapshotsTagsAndImagesWithoutTouchingEntries` 校验按选择顺序生成 `ordinal` 0/1 的 `CHAPTER`、`source_id` 与正文快照、收藏清零、标签集合、图片摘要，以及原文正文、收藏与 `revision` 不变。 |
| A14 来源变化、草稿、回收站与图片缺失 | `createBookRejectsChangedDeletedAndDraftSourcesWithoutWriting`：revision 过期、已入回收站、草稿三类来源均返回 `EntriesChanged` 且不产生书籍；`createBookRejectsMissingImageWhenStoreIsPresent`：注入 `AssetStore` 而原图缺失时返回 `ImageMissing(listOf("e1"))` 且不写入。 |
| 选篇候选分页与筛选 | `bookCandidatesPaginateInStableOrderAndRespectFiltersAfterCursor`：同日同分钟按 id 稳定分页（a,b → c,d），游标不重不漏；排除已入回收站与草稿；标签筛选、日期范围与游标组合后仍只返回后续匹配项。 |
| A13 共享图片回收 | `deletingOneCopyKeepsSharedImageAndDeletingLastCopyReclaimsIt`：原文与书章共享同一图片，原文入回收站并永久删除后书章仍可读、原图保留；删除书后 `asset` 行与原图文件被回收。 |
| 改名、缺失书与删除边界 | `renameAndDeleteBookLeaveSourceEntriesAndSharedImagesIntact`：改名 trim 为「远行」、纯空白书名返回 `InvalidTitle`、未知书返回 `NotFound`；删书后 `book()` 为 null、章节文档已删除、原文与图片仍在；再次删除返回 `NotFound`。 |
| 详情「收入新书」与回收站「查看相关书籍」 | `BookUiTest.detailIncomeButtonPrefillsPicker`：详情页「收入新书」进入制作页并自动选中当前日记；`TrashFlowTest` 走通确认弹窗「查看相关书籍」→ 正式书架相关书页显示「第 1 章」→ 返回弹窗继续删除。 |

证据日志（工作区忽略目录 `.work/`）：`t13_connected_api31.log`、`t13_connected_api26.log`、`t13_build_lint.log`、`t13_build_lint_final.log`、`t13_offline_build_final.log`、`t13_targeted_post_cleanup_api31.log`。这些路径只作本机复现证据，不随仓库提交。

### 未验证项

- 只验证 API 26/31 模拟器与合成数据，未跑 API 36 或实体机；真实中文输入法输入书名、系统字体缩放与无障碍朗读（上移/下移按钮）未手测。
- 未做满额规模测试：365 篇成书、长正文、多图、数百本书架列表、数千条候选连续加载的耗时与内存；`createBook` 逐图计算 SHA-256 校验原图在大书上的代价未测。
- 图片存在性与摘要校验只在注入 `AssetStore` 的仓库测试中覆盖；`BookUiTest` 走内存库、无文件存储路径。
- 书籍详情「上次读到第 N 章」只实现读取，本轮未构造 `PROGRESS` 锚点断言该文案；T12 已恢复备份中的书在正式书架中打开、核对目录与 BOOKMARK/PROGRESS 锚点的端到端界面复验尚未重做。阅读、翻页、目录跳转与锚点写入归 T14/T16。
- 改名/删书失败回滚、并发写竞争与 `reclaim` 中途失败未做 T13 故障注入测试；删书时原文已永久删除的「最后副本」警示只验证文案展示与确认流程，未覆盖数据层分支判断（删书本身不区分）。

## T14 阅读器、内容坐标分页与阅读进度

2026-12-17，基于 T13 的 `ffff32e`。使用 API 26（`diary_api26`，Android 8.0，emulator-5554）与 API 36（`diary_api36`，Android 16，emulator-5556）x86_64 模拟器及合成数据；未新增依赖与权限，Room 仍为 v2，未改 DDL。新增 `domain/ReadingProgressRules.kt`、`data/reader/ReaderPreferences.kt`（`ReaderFontScale`、`DataStoreReaderPreferences`、`MemoryReaderPreferences`）、`feature/reader/ReaderPagination.kt`、`feature/reader/ReaderChapterLayout.kt`、`feature/reader/ReaderViewModel.kt`、`feature/reader/ReaderScreen.kt`，扩展 `DocumentDao`、`AnchorDao`、`DiaryRepository`、`RoomDiaryRepository`、`AppContainer`、`MainActivity`、`DiaryNavHost`、`Routes`、`BookDetailScreen` 与 `strings.xml`，并新增 `ReadingProgressRulesTest`、`ReaderFontScaleTest`、`ReaderPaginationTest`（JVM）与 `ReaderRepositoryTest`、`ReaderUiTest`（instrumentation）。

### 实现范围

- 入口与导航：书籍详情新增「开始阅读/继续阅读」按钮（有 `PROGRESS` 时显示「继续阅读」，直接定位到锚点所在章与页）与可点章节目录；`Routes.READER = "reader/{bookId}?ordinal={ordinal}"`，书籍详情传入 `onRead: (Int?) -> Unit` 时携带目标章。`DiaryNavHost` 新增 `readerPreferences` 与 `assetStore` 可选参数（Provider 为 `DataStoreReaderPreferences`，测试用内存实现），封面、目录与末页由阅读器渲染，不写假日记。
- 内容坐标与分页：`ReaderPagination.splitLogicalLines` 把正文拆成逻辑行并保留空行、尾换行；`ReaderChapterLayout.buildChapterLayout` 用 `TextMeasurer`/`TextLayoutResult` 的实际行高与 `getLineEnd(..., visibleEnd = false)` 排他终点按可用宽高、密度、字体与字号排版，`block=0` 记录正文 UTF-16 偏移，首屏标题区含日期与标题（超长标题可点开完整标题），空间不足把正文推到下一页且不输出空标题页；图片按 `position` 顺序逐张独占一页（`block=position+1`、`offset16=0`），失效图片保留同尺寸占位；`resolvePage` 按包含关系定位锚点（恰在页边界取后页，正文尾端取最后一个包含该段文字的页），`ReadingProgressRules.normalize` 拒绝负 ordinal 与越界 block、把图片块偏移归零、不切开代理对。
- 阅读交互：点按左 30% 上一页、右 30% 下一页、中间切换工具栏，底部有「上一页/下一页」按钮与「第 N/M 篇 · 本篇第 a/b 页」进度；封面点右 30% 或「开始阅读」进入正文，末页可返回书籍或「从封面重读」。只用最小换页，无拖动/折痕/速度判定；无连续滚动降级、屏幕阅读器连续模式、邻页与三章缓存。
- 进度写入：翻页与目录跳转落定后调用 `saveProgress`（WriteGate + 事务；先按章节重新规范化锚点，`AnchorDao.update` 未命中时 `insert`，同名 `PROGRESS` 锚点每书一个），封面与末页不写并保留上次正文位置；写入失败用 Snackbar 提示「进度没有记住，阅读不受影响」，不阻断阅读。`readingChapter(bookId, ordinal)` 只读取独立 `CHAPTER` 快照与图片摘要，不回写章节或原文。
- 字号：`ReaderFontScale` 三档（小 0.9、标准 1.0、大 1.15），`DataStoreReaderPreferences` 用 preferences DataStore（`reader_preferences`）持久化，不随系统字体缩放；工具栏字号按钮循环切换，切换后保留内容锚点并按锚点重排定位。
- 图片：`AssetStore.load(hash, edge, false)` 逐张加载并复用图片；缺失图片渲染「图片缺失」与「图片未能读取，原文补回后可重新成书。」，Canvas 提供 `contentDescription`（非缺失图为「第 N 张图片」，加载中为「正在加载图片」）。

### 构建与测试

~~~powershell
.\gradlew.bat --offline --console=plain :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest
# 只跑 T14 相关测试（API 26）
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=dev.localdiary.app.data.repo.ReaderRepositoryTest,dev.localdiary.app.feature.reader.ReaderUiTest"
~~~

- JVM 71/71 通过（T13 的 56 项 + `ReadingProgressRulesTest` 4 项、`ReaderFontScaleTest` 2 项、`ReaderPaginationTest` 9 项）。`ReaderPaginationTest` 覆盖标题页正文流、首屏空间不足推正文、长行分页不重复、图片独占页顺序、空正文标题页、`resolvePage` 边界/尾端/超长 clamp、纯图章文本锚点回标题页、`splitLogicalLines` 空行与尾换行；`ReadingProgressRulesTest` 覆盖负 ordinal/越界 block 拒绝、合法偏移与 clamp、代理对边界不拆、图片 block 偏移归零；`ReaderFontScaleTest` 覆盖非法值归最近档与循环切换。
- 全量 instrumentation 110 项（T13 的 104 项 + `ReaderRepositoryTest` 4 项 + `ReaderUiTest` 2 项）：API 26 110/110 通过（`t14_connected_api26.log`）；API 36 110/110 通过（`t14_connected_api36.log`）。T14 定向（`ReaderRepositoryTest`、`ReaderUiTest`）在 API 26 6/6 通过（`t14_targeted_api26.log`）。
- `--offline` 的 `testDebugUnitTest lintDebug assembleDebug assembleRelease` 通过（`t14_build_lint_final.log`）；Lint 0 错误、8 条既有警告、1 条提示（与 T13 相同；本轮曾因 `DiaryNavHost` 把 `modifier` 放在新可选参数之后多出 1 条 `ModifierParameter` 警告，调整参数顺序后消除）。
- `connectedDebugAndroidTest` 本机未能离线运行：缓存缺少 `com.android.tools.utp:android-test-plugin-host-additional-test-output:31.13.2`，需联网解析；上述 instrumentation 结果均在不带 `--offline` 的运行中取得。
- 自检 `docs/tools/check.py` 用 DSH 自带 Python 运行（本机 `D:\Android\python\python.exe` 不存在，PATH 的 python 是 WindowsApps 占位符）：PASS 5/5。
- 首次定向运行 6 项中 1 项失败：`ReaderUiTest.readerShowsMissingImagePlaceholderOnItsOwnPage` 在首页时间线渲染带图日记条目时抛出 `IllegalStateException: Missing diary asset store`（`LocalAssetStore` 未由测试宿主提供）。该失败来自测试宿主环境而非阅读器产品逻辑；`ReaderUiTest.launchUi` 改为用 `CompositionLocalProvider(LocalAssetStore provides store)` 包裹并始终提供 `AssetStore` 后，定向 6/6 与全量 110/110 通过。首轮测试中断后，结果 XML 只保留最后一次运行的设备结果。

| 场景 | 结果 |
|---|---|
| 章节快照与进度写入 | `ReaderRepositoryTest`（4 项）：`readingChapter` 按书与 ordinal 返回包含日期、标题、正文、图片摘要的 `CHAPTER` 快照且不改原文与章序；首次 `saveProgress` 插入、再次调用更新同一 `PROGRESS` 锚点并规范化与 clamp；图片块偏移归零且代理对边界不切开；未知书/章返回 `NotFound`、非法锚点返回 `Invalid` 且不写入。 |
| 阅读主流程 | `ReaderUiTest.readerStartsAtCoverTurnsPagesKeepsAnchorAndContinuesAtProgress`：成书「大书」（200 行正文 + 短篇两章）→ 详情点「开始阅读」显示封面 → 「开始阅读」进入第 1/2 篇第 1 页 → 点右侧翻到第 2 页且 `PROGRESS` 锚点 `ordinal=0, block=0, offset16>0` → 点字号切换到「大」并确认锚点不变 → 目录选第 2 章（锚点 `ordinal=1, offset=0`）→ 点右侧进入末页（`reader_end_back`）→ 返回详情显示「上次读到第 2 章」与「继续阅读」→ 点「继续阅读」直接打开第 2/2 篇第 1 页（无封面）→ 返回详情点章节跳到第 1/2 篇第 1 页。 |
| 图片页与缺失占位 | `ReaderUiTest.readerShowsMissingImagePlaceholderOnItsOwnPage`：带图日记成书「图册」→ 封面 → 开始 → 第 1/1 篇第 1/2 页（正文页）→ 右侧翻到第 2/2 页 → 原图缺失时显示「图片缺失」与「图片未能读取，原文补回后可重新成书。」说明（`contentDescription` 含「图片缺失」）。 |

证据日志（工作区忽略目录 `.work/`）：`t14_targeted_api26.log`、`t14_connected_api26.log`、`t14_connected_api36.log`、`t14_build_lint_final.log`。这些路径只作本机复现证据，不随仓库提交。

### 未验证项

- 只验证 API 26/36 模拟器与合成数据，未跑真机；真实中文输入法/语音输入、系统大字号、屏幕旋转、折痕/手势真机手感与无障碍朗读（点按区域、标题展开、图片语义）未手测。
- 未做满额规模测试：365 篇章、超长正文、多图、生成后长时间翻页的排版耗时与内存；每次重排都重新布局当前章、未做邻页与三章缓存，图片在切换章节时一次解码，这些代价未测。
- 分页只覆盖少量合成文本（200 行、长行、空行、代理对、纯图）；未覆盖组合字、复杂 emoji 序列、中英文混排、真实长段落与窄屏/大字号下的视觉回归，也未验证平台 `TextMeasurer` 与绘制复用 `TextLayoutResult` 在设备上的像素一致性。
- 拖动翻页、折痕/裁剪平移引擎、速度判定、`FOLD`/`FLAT` 降级与纸感绘制属于 T15；连续滚动降级（可用高度不足一行）、屏幕阅读器连续阅读模式、邻页与最近三章缓存未实现；`BOOKMARK` 锚点写入/取消/替换与连续阅读属于 T16。
- `DataStoreReaderPreferences` 的真实跨进程持久化未做界面测试，`ReaderUiTest` 使用 `MemoryReaderPreferences`；进度写入失败时的 Snackbar 分支未做故障注入测试。
- T12 恢复出的书在正式书架中打开并核对目录与 BOOKMARK/PROGRESS 锚点的端到端界面复验仍未重做。

## T15 实际书页翻页、折痕与手势

2026-12-17，基于 T14 的 `9b83ff6`。使用 API 26（`diary_api26`，Android 8.0，emulator-5554）与 API 36（`diary_api36`，Android 16，emulator-5554）x86_64 模拟器及合成数据；未新增依赖与权限，Room 仍为 v2，未改 DDL。T15 修改 `TurnRules.kt`（新增 `TurnFrameBudget`）、`TurnPlaybackState.kt`（帧间隔回调）、`ReaderViewModel.kt`（三章内容缓存、前后章预取、`previousChapter`/`nextChapter`）、`ReaderChapterLayout.kt`（`ChapterLayoutCache`）、`ReaderScreen.kt`（翻页手势与绘制、图片按需解码、页面语义、纸纹、系统动画与生命周期处理）与 `strings.xml`，新增 `ReaderTurnModel.kt`、`ReaderPageDraw.kt` 与 JVM 测试 `ReaderTurnModelTest`，并在 `ReaderUiTest` 增补 4 项拖动测试。

### 实现范围

- 手势与落定：`TurnGestureTracker` 经 `pointerInteropFilter` 接入，沿用 `DRAG_FRACTION=0.82`、`COMMIT_PROGRESS=0.38`、甩页 `850 dp/s`、反向取消 `-700 dp/s`、方向锁定 `1.2` 与边界阻尼 `0.20`/最大 `0.12`；点按左 30%、右 30%、中间切换工具栏与上一页/下一页按钮沿用 T14。拖动、回弹、`ACTION_CANCEL`、第二指、纵向拖动与多指只修改动画进度，回弹/取消恢复已确认页且不写进度；动画期间连点由 `settling`/已有方向锁定；`ON_STOP` 取消在途手势与动画；系统动画缩放为 0 时直接切页。
- 跨章虚拟槽与进度：`ReaderTurnModel` 用 `virtualCount = 本章页数 + 2` 表示「上一章末页/封面、本章各页、下一章首页/末页」；落定在章节页才调用 `onPageSettled`，落到槽 0 调用上一章（第一章回封面），落到末槽调用下一章（末章进末页），封面与末页仍不写 `PROGRESS`；`preferLastPage` 在章节切换后写最后一页锚点。
- 渲染：`ReaderPageDraw` 在 Canvas 上绘制 `FOLD`（页面区坐标计算折痕，前页裁剪平移、背面镜像 `scaleX=-1` 并铺纸色 0.94，折痕附近 12–28 dp 以 8 条渐变窄带和高光/阴影模拟圆弧）与 `FLAT`（裁剪平移）；目标视觉复用章节实际布局、图片与缺失占位，也支持封面与末页作为跨章翻转目标；页面带圆角、纸色、书脊与堆叠边线，纸纹用 `ImageBitmap.imageResource(R.drawable.paper_grain)` 的 `ImageShader` 平铺并低透明度叠加。文字与图片在 composable 中预量/预收集，拖动帧不重排。
- 缓存与图片：`ReaderViewModel` 内容缓存上限 3 章并预取前后章快照；`ChapterLayoutCache` 布局缓存上限 3 章；`requiredImages` 只收集当前已确认页、相邻候选页与首尾槽位需要的图片，`AssetStore.load(hash, imageEdge, false)` 仅在新增 key 时调用，已确认页在拖动中不变；换章、换字号或尺寸变化会重建播放状态并取消旧动画。
- 降级：`TurnFrameBudget` 在动画每帧收到帧间隔，连续 3 帧超过 20 ms 将本次阅读会话切换为 `FLAT`；快速帧清零连续计数；系统动画缩放为 0 直接切页。表格中未列出的 A16 反向拖回、A17 真机性能等见「未验证项」。
- 语义：阅读覆盖层通过 `semantics` 提供图片页语义（沿用 T14）与页面语义 `第 %1$d 篇，第 %2$d/%3$d 页`；首屏标题溢出时未建立拖动锁的点按先检查 `titleBounds` 展开完整标题；工具栏、目录、字号、封面、末页、缺失图片与加载失败界面沿用 T14。

### 构建与测试

~~~powershell
.\gradlew.bat --offline --console=plain :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest
# T15 定向（API 36 复验）
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=dev.localdiary.app.feature.reader.ReaderUiTest,dev.localdiary.app.data.repo.ReaderRepositoryTest,dev.localdiary.app.feature.book.BookUiTest,dev.localdiary.app.feature.TrashFlowTest"
~~~

- JVM 77/77 通过（T14 的 71 项 + `ReaderTurnModelTest` 6 项：虚拟槽映射、跨章边界判定、初始索引夹取与 `TurnFrameBudget` 降级/快帧清零/降级保持）。
- 全量 instrumentation 114 项（T14 的 110 项 + `ReaderUiTest` 新增 4 项）：API 26 114/114 通过（清理前 `t15_connected_api26.log`；清理后重跑 `t15_connected_api26_final.log`，`tests=114 failures=0 errors=0 skipped=0`）。
- API 36 全量两次运行分别只完成 93/114 与 95/114：模拟器进程在测试中退出，日志出现 `device 'emulator-5554' not found`，结果 XML 将当时正在执行的 `TrashFlowTest.personalPageClearsOnlyTrashAndDraftBlocksMove`（第一次）与 `BookUiTest.detailIncomeButtonPrefillsPicker`（第二次）记为无信息的 `<failure></failure>`，UTP 报告 `Expected 114 tests, received 92/95`。两次失败用例不同且设备随后消失，未形成完整全量结果；在新起 API 36 模拟器上运行定向 14 项（`ReaderUiTest` 6、`ReaderRepositoryTest` 4、`BookUiTest` 2、`TrashFlowTest` 2）全部通过（`t15_targeted_api36.log`），确认不是产品回归。API 36 全量 114 项仍未取得完整通过结果，列为未验证项（复盘见 [12](12-lessons.md) INC-012）。
- 清理与收尾：首次全量后把纸纹解码从 `LocalContext.current.resources` 改用 `ImageBitmap.imageResource`（消除新增 `LocalContextResourcesRead` Lint 警告），并去掉 `ReaderScreen`/`ReaderViewModel` 中 Kotlin 2.3 数据流已知恒真/恒假的空值条件（消除编译警告）；清理后重跑 `--offline` 的 `testDebugUnitTest lintDebug assembleDebug assembleRelease` 通过（`t15_build_lint_final.log`），Lint 0 错误、7 条警告（6 条依赖版本提示 + 既有 `mipmap-anydpi-v26` 的 `ObsoleteSdkInt`）、1 条提示，API 26 全量 114/114 与 API 36 定向 14/14 通过。
- `connectedDebugAndroidTest` 仍需联网解析 UTP 插件缓存（不带 `--offline`）；自检 `docs/tools/check.py` PASS 5/5。

| 场景 | 结果 |
|---|---|
| 纯逻辑与边界 | `ReaderTurnModelTest` 6 项：虚拟槽映射（单页章 `virtualCount=3`、首尾返回 `null`）、跨章边界判定、初始索引夹取、帧预算连续 3 帧 >20 ms 降级/快帧清零/降级保持。 |
| 小幅拖动回弹与超过阈值落定 | `ReaderUiTest.readerSlowDragBouncesBackUnderThresholdAndTurnsOnCommit`：长文第 1 页 `PROGRESS` 为 `(0,0,0)`；慢速左拖 15% 宽度回弹后仍第 1 页且锚点不变；慢速左拖 50% 宽度落定到第 2 页，锚点 `offset16 > 0`。 |
| 取消、纵向与多指 | `ReaderUiTest.readerCancelledVerticalAndMultiTouchDragsDoNotTurnPages`：方向锁定后 `ACTION_CANCEL`、纵向拖动、第二指按下三种情况均回弹，进度文本与 `PROGRESS` 均为第 1 页/`(0,0,0)`。 |
| 第一章右拖回封面 | `ReaderUiTest.readerFirstPageRightDragReturnsToCoverWithoutWritingProgress`：单页章第 1 页右拖 50% 宽度回到封面（`reader_start` 与「封面」），`PROGRESS` 仍为 `(0,0,0)`；再开始阅读回到第 1 页且锚点不变。 |
| 跨章拖动 | `ReaderUiTest.readerDragsCrossChapterBoundariesAndRestoreLastPage`：两篇单页书，第 1 章左拖进入第 2 章第 1 页并写入 `(1,0,0)`；第 2 章右拖回到第 1 章最后一页并写回 `(0,0,0)`。 |
| 既有阅读器与回归 | `ReaderUiTest.readerStartsAtCoverTurnsPagesKeepsAnchorAndContinuesAtProgress`（点按、字号、目录、末页、继续阅读、章节跳转）与 `readerShowsMissingImagePlaceholderOnItsOwnPage`（图片缺失占位）通过；API 26 全量其余既有 104 项通过。 |
| 构建与静态检查 | 离线 JVM/lint/Debug/Release 通过；Lint 0 错误 7 警告 1 提示。 |

证据日志（工作区忽略目录 `.work/`）：`t15_targeted_api26.log`、`t15_connected_api26.log`、`t15_connected_api26_final.log`、`t15_connected_api36.log`、`t15_connected_api36_retry.log`、`t15_targeted_api36.log`、`t15_build_lint.log`、`t15_build_lint_final.log`，以及结果 XML 归档 `t15_results_api26/`、`t15_results_api26_final/`、`t15_results_api36_targeted/`。这些路径只作本机复现证据，不随仓库提交。

### 未验证项

- 只在 API 26/36 模拟器与合成数据验证，未跑真机；折痕/纸纹实际观感、拖动跟手手感、快速连击、真实中文输入法、系统大字号、旋转与 TalkBack 朗读均未手测。
- A16 手势表未全部做界面级自动化：拖动中途反向改变方向后释放（反向速度 `CANCEL`）只在既有 JVM `TurnRulesTest` 覆盖，Compose UI 未单独注入反向手势；边界阻尼、超过屏幕不同宽度的手势也未逐一覆盖。
- A17 性能未测：未在 60 Hz/120 Hz 真机做翻页 100 次、切后台 10 次并记录帧/堆/分配；60 Hz P95 ≤20 ms、>50 ms <1% 未测量；`TurnFrameBudget` 的降级只在 JVM 单测覆盖，模拟器上的帧超限与 `FOLD→FLAT` 自动切换未在界面测试中触发。
- 规模未测：长文多图、365 篇成书、数百本书与连续快速跨章拖动下的内存、最近三章内容/布局缓存与图片缓存峰值未测；相邻页变化时 `AssetStore.load` 的同步解码耗时未测。
- `ON_STOP` 取消、系统动画缩放为 0、布局尺寸变化和配置变更后的翻页中状态只有代码路径与状态推演，无界面自动化断言；进程重建/旋转后的播放恢复未测。
- T16 范围（连续滚动降级、屏幕阅读器连续阅读模式、`BOOKMARK` 写入、备份恢复真实书籍端到端复验）与 T14 遗留的 DataStore 持久化、进度写入失败故障注入等仍未完成。

## T16 书签、连续阅读与恢复真实书籍端到端

2026-12-17，基于 T15 的 `2f37a92`。使用 API 26（`diary_api26`，Android 8.0，emulator-5554）与 API 36（`diary_api36`，Android 16，emulator-5554）x86_64 模拟器及合成数据；未新增依赖与权限，Room 仍为 v2，未改 DDL。T16 修改 `AnchorDao.kt`（删除指定类型锚点）、`BookModels.kt`（`BookDetail.bookmark`）、`DiaryRepository.kt`/`RoomDiaryRepository.kt`（`saveBookmark`/`clearBookmark` 与 `BOOKMARK` 读取）、`ReaderViewModel.kt`（书签状态、提示与提交任务）、`ReaderScreen.kt`（书签按钮与替换确认、连续阅读、48 dp 触控目标、滚动进度与锚点恢复）、`ReaderPagination.kt`（`bookmarkOnPage`）与 `strings.xml`，新增 `ReaderContinuousRules.kt`；测试新增 `ReaderContinuousRulesTest`（JVM 4 项）、`ReaderRepositoryTest` 书签 1 项、`ReaderUiTest` 书签/连续阅读 4 项与 `ReaderRestoreUiTest` 1 项。

### 实现范围

- 书签：`BOOKMARK` 与 `PROGRESS` 共用锚点表和校验规则（章存在、`block=0` 正文偏移夹取并落在 UTF-16 边界、`block>0` 对应图片且 `offset16=0`，不合法返回 `Invalid`）。`ReaderViewModel` 读取书签时只采纳章存在且块合法的锚点；保存/清除串行执行，失败不改界面状态并用 Snackbar 提示；同页点击取消，异页先弹替换确认；页码模式下按 `ReaderPagination.bookmarkOnPage` 判定所在页，连续模式按当前行首锚点相等判定。
- 连续阅读：`ReaderContinuousRules.usesContinuous` 在可用高度小于一行或 TalkBack/无障碍触摸探索开启时启用；`ReaderContinuousChapter` 用 `SelectionContainer` 包裹可滚动的日期、标题、正文与图片块，系统字号 `sp` 参与排版，支持选择复制；滚动停稳后按行首内容坐标写 `PROGRESS`，进入章节时按 `scrollYForAnchor` 恢复位置；连续模式底部按钮为上一章/下一章，标题溢出可点开全文；连续模式下图片按整章加载，图片缺失/加载中沿用原占位与语义。
- 触控与语义：阅读器工具栏五个按钮与底部翻页/切章按钮最小高度 48 dp（`ReaderUiTest` 用 `assertTouchHeightAtLeast`/`assertTouchWidthAtLeast` 断言）；手机宽度下阅读器在高度不足一行的测试盒（360×195 dp）中进入连续模式并验证滚动写回与书签。
- 恢复真实书籍：`ReaderRestoreUiTest` 把测试资源中的 `valid-v1.zip` 通过 `BackupManager` 恢复到内存库与临时 `AssetStore`，再在正式 `DiaryNavHost` 中从书架打开恢复出的书，核对目录标题、起始 `PROGRESS(0,0,5)`、封面继续阅读、翻页到图片页后的 `PROGRESS(0,1,0)` 与 `BOOKMARK(0,1,0)`、同页取消书签不改进度；恢复出的书在书架列表可见。

### 构建与测试

~~~powershell
.\gradlew.bat --offline --console=plain :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest
# T16 定向（API 36；模拟器启动加 -wipe-data 后可稳定通过）
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=dev.localdiary.app.feature.reader.ReaderUiTest,dev.localdiary.app.feature.reader.ReaderRestoreUiTest,dev.localdiary.app.data.repo.ReaderRepositoryTest"
~~~

- JVM 81/81 通过（T15 的 77 项 + `ReaderContinuousRulesTest` 4 项：连续模式判定、标题/行/图片块高度与锚点、按锚点换算滚动偏移、书签所在页判定）。
- 全量 instrumentation 120 项（T15 的 114 项 + `ReaderUiTest` 4 项 + `ReaderRepositoryTest` 1 项 + `ReaderRestoreUiTest` 1 项）：API 26 120/120 通过（清理前 `t16_connected_api26.log`，结果 XML 归档 `t16_results_api26.xml`；收尾清理后重跑 `t16_connected_api26_final.log`，XML 归档 `t16_results_api26_final.xml`，`tests=120 failures=0 errors=0 skipped=0`，`BUILD SUCCESSFUL`）。
- API 36 全量未取得完整通过结果：`t16_connected_api36.log` 运行到 91/120 时模拟器进程崩溃退出（Windows 应用事件记录 `qemu-system-x86_64-headless.exe` 访问冲突 `0xc0000005`），UTP 报 `Expected 120 tests, received 91`，`ReviewFlowTest.leapDayPrefillMetadataFavoriteAndReturnToSelectedDay` 被记为无信息的 `<failure></failure>`；此前一次全量也只完成 94/120（同样设备丢失，`TrashFlowTest.personalPageClearsOnlyTrashAndDraftBlocksMove` 空失败）；多次 API 36 定向运行在 2–3 项时同样因模拟器崩溃中断，使用 `-wipe-data` 重启后定向 16 项（`ReaderUiTest` 10、`ReaderRepositoryTest` 5、`ReaderRestoreUiTest` 1）全部通过（`t16_targeted_api36.log`，XML 归档 `t16_results_api36_targeted.xml`）。API 36 全量 120 项列为未验证项（沿用 [12](12-lessons.md) INC-012 的处理方式）。
- 收尾与清理：T16 期间把 `ReaderScreen` 中直接读取 `continuousScroll.value` 的当前锚点改为 `remember { derivedStateOf { ... } }`，消除新增的 `FrequentlyChangingValue` Lint 警告；清理后离线 `testDebugUnitTest lintDebug assembleDebug assembleRelease` 通过（`t16_build_lint_final.log`），Lint 0 错误、7 条警告（6 条依赖版本提示 + 既有 `mipmap-anydpi-v26` 的 `ObsoleteSdkInt`）、1 条提示；`connectedDebugAndroidTest` 需联网解析 UTP 插件（不带 `--offline`）。
- 模拟器：API 26 与 API 36 均以 `-no-snapshot-load -no-boot-anim -no-audio -no-window -gpu swiftshader_indirect` 启动；测试结束后用 `adb emu kill` 关闭；自检 `docs/tools/check.py` PASS 5/5。

| 场景 | 结果 |
|---|---|
| 连续模式与书签规则 | `ReaderContinuousRulesTest` 4 项：可用高度不足一行或屏幕阅读器开启时进入连续模式；标题/正文行/图片块高度与锚点换算；按锚点恢复滚动偏移；`bookmarkOnPage` 在正文页、图片页及跨章时不误判。 |
| 书签语义与持久化 | `ReaderRepositoryTest.bookmarkIsSingleAnchorIndependentOfProgressAndValidatedLikeProgress`：保存 `(0,1,99)` 归一化为 `(0,1,0)`，详情可读；替换为 `(0,0,1)`；无效 `block` 返回 `Invalid`；不存在的章/书返回 `NotFound`；清除书签不影响 `PROGRESS`，重复清除仍成功；其他既有 4 项通过。 |
| 同页取消、异页替换与进度独立 | `ReaderUiTest.readerBookmarkTogglesOnSamePageReplacesOnAnotherAndKeepsProgressIndependent`：第 2 页添加书签后 `BOOKMARK` 等于该页进度、按钮变「取消书签」；第 3 页变「替换书签」，点按弹替换确认，取消不变，确认后替换且 `PROGRESS` 不变；翻到第 4 页后书签不变；回第 3 页按钮恢复「取消书签」；取消书签后 `BOOKMARK` 为空且 `PROGRESS` 不变；同时断言工具栏与底部按钮触控尺寸 ≥48 dp。 |
| 字号变化与重开 | `ReaderUiTest.readerBookmarkSurvivesFontChangeAndReopeningBook`：更换字号后 `BOOKMARK`/`PROGRESS` 锚点不变、书签页判定与按钮文案保持；返回详情再点「继续阅读」后进度一致、书签仍在。 |
| 图片页书签 | `ReaderUiTest.readerBookmarkOnImagePageSurvivesReopenAndFontChange`：图片页（第 2/2 页）书签为 `(0,1,0)`，同页取消与再次添加；重开书与切换大字号后仍落在图片页且书签不变。 |
| 连续阅读滚动与书签 | `ReaderUiTest.readerContinuousModeScrollsAndBookmarksTheCurrentLine`：360×195 dp 容器进入连续模式，连续拖拽后 `onPageSettled` 收到 `offset16 > 0` 的锚点，点书签保存同一锚点。 |
| 恢复真实书籍端到端 | `ReaderRestoreUiTest.restoredBookOpensInShelfWithItsChapterSnapshotAndAnchors`：从 `valid-v1.zip` 恢复到内存库后，在正式书架看到「十二月」，详情有「江边散步」，阅读器从封面继续并落在 `PROGRESS(0,0,5)`；目录存在，翻页到图片页写入 `PROGRESS(0,1,0)` 且书签 `(0,1,0)` 恢复；取消书签不改进度。 |
| 构建与静态检查 | 离线 JVM/lint/Debug/Release 通过；Lint 0 错误 7 警告 1 提示。 |

证据日志（工作区忽略目录 `.work/`）：`t16_targeted_api26.log`、`t16_restore_api26.log`、`t16_connected_api26.log`、`t16_connected_api26_final.log`、`t16_targeted_api36.log`、`t16_connected_api36.log`、`t16_build_lint.log`、`t16_build_lint_final.log`，结果 XML 归档 `t16_results_api26.xml`、`t16_results_api26_final.xml`、`t16_results_api36_targeted.xml`。这些路径只作本机复现证据，不随仓库提交。

### 未验证项

- 只在 API 26/36 模拟器与合成数据验证，未跑真机；TalkBack 真实朗读、系统大字体、横屏/旋转、真实中文输入法与无障碍焦点顺序未手测；屏幕阅读器连续模式由开关进入的路径只有 JVM 判定覆盖，界面测试只覆盖高度不足一行的连续模式。
- 连续模式下标题溢出点击展开、图片缺失/加载占位、长文多图滚动性能与内存、字号 2.0 下的排版未做界面测试；`SelectionContainer` 选择复制未做系统级操作测试。
- 书签写入/清除在数据库繁忙、并发保存与进程重建下的行为未做故障注入；书签所在章节被删除或重建后的越界处理只有代码路径与 `ReaderRepositoryTest` 的非法锚点校验，未做界面断言。
- A18/A23/A24 的真机验收、A17 性能与 T13–T15 遗留的真机项仍未完成；完成阅读器相关任务后如需真机验证请提醒用户。
- 只完成了 T16 范围内的书签与连续阅读；T14/T15 遗留的 DataStore 持久化、进度写入失败故障注入等仍未覆盖。

## 2026-12-17 图文编辑器

- JVM 单元测试 84/84，通过的新增用例覆盖连续插图、文字修改与偏移、说明随图片移动、删图合并、备份版本校验和双阅读模式定位。
- Android 8.0 API 26 与 Android 16 API 36 只读模拟器各 122/122。包含 Room 迁移、旧包逐字节回写、V2 图文 ZIP 校验恢复，以及编辑已有照片前后文字和说明后回读。首轮旧包重写差异已修复。图片加载标记在未合并语义树中检查。
- Gradle 离线执行 testDebugUnitTest、connectedDebugAndroidTest、assembleRelease、lintDebug 均成功。
- 尚未在真机测试第三方中文输入法、低内存长文多图、外部相册选图期间杀进程。跨图片连续选区和文档级撤销不在本次功能范围。

## T17 设置、隐私说明与离线无障碍审查

### 实现范围

- `ReaderPreferences`：新增 `ReaderTurnSpeed`（慢 1.25× / 标准 1.0× / 快 0.75×）、`reduceMotion`、`preferencesReset` 流；`DataStoreReaderPreferences` 支持 `ReplaceFileCorruptionHandler` 恢复默认并置一次性提示；`MemoryReaderPreferences` 支持同样的初始状态注入用于界面测试。字号档位仍为 0.9 / 1.0 / 1.15。
- 阅读器接入：`ReaderRoute` 收集速度与减少动画偏好；`ReaderScreen` 以 `turnSpeed.tempo` 控制落定/甩页动画，`reduceMotionPreference || systemReducedMotion` 控制直接切页；系统动画缩放为 0 或用户开启减少动画时均直接切页。
- 「阅读设置」页：字号、翻页速度单选项，减少动画开关，偏好损坏恢复提示与关闭按钮；所有可点击控件触控高度不小于 48 dp。入口在「我的」页，路由 `reader_settings`。
- 「隐私说明」页：展示备份为未加密明文、卸载会删除本机数据、系统备份排除规则、无网络与无权限、共享图片/书中副本风险等说明；入口在「我的」页，路由 `privacy`。
- 离线/隐私审查：Release 合并清单、备份/数据提取规则 XML、Gradle 依赖目录、`MainActivity` 的 `FLAG_SECURE`、主代码日志调用。

### 构建与测试

~~~powershell
.\gradlew.bat --offline --console=plain :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest
# API 36 定向（首次合并运行中断后重跑）
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=dev.localdiary.app.feature.settings.SettingsUiTest,dev.localdiary.app.data.reader.ReaderPreferencesTest"
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=dev.localdiary.app.feature.reader.ReaderUiTest,dev.localdiary.app.feature.reader.ReaderRestoreUiTest"
~~~

- JVM 86/86 通过（T16 的 81 项 + 图文编辑器新增 3 项 + `ReaderTurnSpeedTest` 2 项）。`t17_build_lint_final.log` 显示 `BUILD SUCCESSFUL`，`testDebugUnitTest` 汇总 `tests=86 failures=0 errors=0 skipped=0`。
- 全量 instrumentation 127 项（T16 的 120 项 + 图文编辑器 2 项 + T17 的 `SettingsUiTest` 3 项与 `ReaderPreferencesTest` 2 项）：API 26 127/127 通过（`t17_connected_api26.log`，结果 XML 归档 `t17_results_api26.xml`，`tests=127 failures=0 errors=0 skipped=0`）。
- API 36：首次合并定向运行在 16 项中执行到第 2 项时模拟器进程退出（`t17_targeted_api36.log`，UTP 报 `Test run failed to complete. Expected 16 tests, received 2`，属 INC-012 同类现象而非产品断言失败）；冷启动后分两批重跑：`SettingsUiTest`+`ReaderPreferencesTest` 5/5 通过（`t17_targeted_api36_settings.log`），`ReaderUiTest`+`ReaderRestoreUiTest` 11/11 通过（`t17_targeted_api36_reader.log`，结果 XML 归档 `t17_results_api36_reader.xml`）。API 36 全量 127 项未运行。
- lint：最终 0 错误 8 警告（6 条依赖版本提示、`ObsoleteSdkInt`、`UnusedResources photos_hint`），与 T16 既有告警一致；为消除新增的 `ModifierParameter` 警告，已将 `ReaderScreen` 的 `modifier` 参数移到可选参数首位（仅参数顺序调整，调用方全部使用命名参数）。
- 自检：`docs/tools/check.py` PASS 5/5。
- 模拟器：API 26 与 API 36 均以 `-no-snapshot-load -no-boot-anim -no-audio -no-window -gpu swiftshader_indirect` 启动；测试后已用 `adb emu kill` 关闭。

| 场景 | 结果 |
|---|---|
| 翻页速度选项 | `ReaderTurnSpeedTest`：缺失/非法值归一化为 `NORMAL`，三档速度顺序与 `TurnRules` tempo 常量对齐。 |
| 偏好读写回环 | `ReaderPreferencesTest.defaultsAndValuesRoundTrip`：默认字号 1.0、速度 `NORMAL`、减少动画关闭；写入后逐项读回一致。 |
| 偏好文件损坏恢复 | `ReaderPreferencesTest.corruptFileResetsToDefaultsAndRaisesNotice`：写入非法 protobuf 字节后恢复默认并置 `preferencesReset`；`SettingsUiTest.resetNoticeIsShownAndCanBeDismissed`：设置页显示恢复提示，关闭后提示消失且标记清除。 |
| 设置默认、持久化与触控目标 | `SettingsUiTest.readerSettingsDefaultsPersistAndMeetTouchTargets`：默认选中项与减少动画关闭；7 个可选项/开关高度不小于 48 dp；切换字号/速度/减少动画后偏好流更新；返回再进入仍保持；修改字号后再次进入验证速度与减少动画的持久化。 |
| 隐私说明页面 | `SettingsUiTest.privacyPageExplainsDataRisksAndReturnsToMe`：页面包含未加密明文备份、卸载删除本机数据、共享图片与书中副本风险文案；点返回回到「我的」。 |
| 既有阅读器回归 | 全量 API 26：翻页、折痕、书签、连续阅读、恢复真实书籍、离线构建等 T01–T16 与图文编辑器 127 项全部通过；T17 未新增阅读器动画时长/减少动画的界面级断言（仅 JVM 映射与既有阅读器测试回归）。 |

证据日志（工作区忽略目录 `.work/`）：`t17_build_lint.log`、`t17_build_lint_final.log`、`t17_targeted_api26.log`、`t17_connected_api26.log`、`t17_targeted_api36.log`、`t17_targeted_api36_settings.log`、`t17_targeted_api36_reader.log`；结果 XML 归档 `t17_results_api26.xml`、`t17_results_api36_reader.xml`。这些路径只作本机复现证据，不随仓库提交。

### A02 离线/隐私审查结论

- Release 合并清单 `app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml`：唯一权限为自动生成的 `dev.localdiary.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`，无 INTERNET、存储、相机、位置或通知权限；`android:allowBackup="false"`、`android:dataExtractionRules="@xml/data_extraction_rules"`、`android:fullBackupContent="@xml/backup_rules"`、`android:usesCleartextTraffic="false"`。
- 组件：`MainActivity` 为唯一 exported 启动入口；`androidx.startup.InitializationProvider` 与 Room `MultiInstanceInvalidationService` 均 `exported="false"`；`ProfileInstallReceiver` 虽 `exported="true"` 但受 `android.permission.DUMP` 保护。
- `res/xml/backup_rules.xml` 与 `res/xml/data_extraction_rules.xml` 对 `root`、`file`、`database`、`sharedpref`、`external` 五个域全部排除，覆盖 cloud-backup 与 device-transfer。
- `android-app/gradle/libs.versions.toml` 与应用依赖中未发现 okhttp、retrofit、ktor、volley、coil、picasso、glide、firebase、analytics、crashlytics、play-services 等联网、分析或图片加载第三方库。
- `MainActivity.kt:18` 设置 `FLAG_SECURE`；主代码未发现 `Log.*` 调用。

### 未验证项

- 只在 API 26/36 模拟器与合成数据验证，未做真机 TalkBack 朗读、系统字号 2.0、横屏/旋转、真实中文输入法与无障碍焦点顺序手测；A01/A02 的飞行模式离线、系统备份与设备迁移仅在静态清单/规则与模拟器层面核对，未真机实测。
- 阅读器设置中的翻页速度与减少动画未做界面级动画时长断言，只覆盖 JVM `tempo`/`normalize` 映射与既有阅读器全量回归；设置页与隐私页未做深色主题（项目当前仅浅色主题）。
- 偏好持久化测试在同一测试进程内完成读写回环，未做真实进程被杀后重启恢复的专项验证；偏好文件损坏处理只覆盖真正 wire 格式错误，解析为空的损坏文件不会触发提示。
- API 36 全量 127 项未运行（首次合并定向因模拟器进程退出中断，之后分两批 16/16 通过）；沿用 INC-012 的记录方式。
- A17 性能门槛、A16 手感与 T13–T16 遗留真机项仍未完成；需要时请提醒用户做真机验证。

## T18 迁移、性能与故障回归、签名候选版本

### 实现范围

- 迁移失败出口（A25）：新增 `core/DatabaseGate.kt`（`Checking`/`Ready`/`Failed` 状态，generation 防止旧尝试覆盖新状态，`CancellationException` 透传不计为失败）与 `feature/startup/StartupScreens.kt`；`MainActivity` 经 `databaseGate.check()` 在 IO 线程执行 `database.openHelper.writableDatabase`，成功后才显示 `DiaryNavHost`，失败页说明原数据保留、显示错误详情并提供不小于 48 dp 的重试/退出按钮，不删除、不降级、不使用 `fallbackToDestructiveMigration`。库打开成功后 `AppContainer.startRecoveryOnce()` 才执行一次性的中断恢复清理。
- 发布配置：`applicationId = com.lsir10110.diarys`，`namespace`、源码与测试包名仍为 `dev.localdiary.app`；`build.gradle.kts` 从本地 `.work/release/keystore.properties`（被 Git 忽略，不入库）读取 keystore 配置，release 构建启用签名；`versionCode=1`、`versionName=1.0.0`。本地签名 APK 为 `.work/Diarys-v1.0.0-release.apk`，只供本地真机测试，不建 GitHub Release、不上 AAB、不上架。
- 迁移回归测试（`MigrationTest`，Room `MigrationTestHelper`）：v2→v3 保留数据并新增 `document_image.offset16` 与 `caption` 列；v1→v3 草稿 ID `draft-<uuid>` 重键并保留 book/chapter/tag/image/anchor 链接；自定义 2→3 迁移中途失败时 SQLite 回滚、原库仍为 v2 且正文保留，用真实迁移可再次打开并升级到 v3。
- V1/V2 备份回归由既有 `ArchiveValidatorTest`、`RestoreManagerTest`、`BackupManagerTest`、`T11BoundaryTest` 等全量 instrumentation 回归覆盖；未新增 V2 备份与 v2→v3 迁移组合的专项测试。
- 启动页与门控测试：`DatabaseGateTest` 3 项（成功→Ready、失败保存错误且重试恢复 Ready、取消留在 Checking 不报 Failed）；`StartupScreensTest` 2 项（失败页标题/保留说明/错误详情、重试与退出按钮 tag 及 48 dp 触控目标且各回调一次；检查页品牌与准备文案）。

### 构建与测试

~~~powershell
.\gradlew.bat --offline --console=plain :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest
.\gradlew.bat --console=plain :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=dev.localdiary.app.data.db.MigrationTest,dev.localdiary.app.feature.startup.StartupScreensTest"
~~~

- JVM 89/89 通过（T17 的 86 项 + `DatabaseGateTest` 3 项）。
- API 26：定向 5/5（`t18_targeted_api26.log`）；全量 132/132 通过（`t18_connected_api26.log`，结果 XML 归档 `t18_results_api26.xml`，`tests=132 failures=0 errors=0 skipped=0`）。
- API 36：定向 5/5 通过（`t18_targeted_api36.log`，结果 XML 归档 `t18_results_api36.xml`）；全量 132 项未运行。
- lint：0 错误 8 警告（6 条 `NewerVersionAvailable`、`ObsoleteSdkInt` `mipmap-anydpi-v26`、`UnusedResources photos_hint`），均为既有告警（`t18_build_lint.log`）。
- Release APK：`.work/Diarys-v1.0.0-release.apk`（10,612,414 字节，APK SHA-256 `D6B8F8A964433566B53240C9725821C5B1FBF2769E6AA1440DE1926D09ABC405`）；`apksigner verify --verbose --print-certs` 通过，v1 false / v2 true / v3 false，签名证书 DN `CN=Diarys, OU=Personal, O=LocalDiary, C=CN`，证书 SHA-256 `ce80b957d5678e69e2bd699f86c5b2aa51db83fe494f4c818a87968b1f4b0d3b`，RSA 4096；`aapt2 dump badging` package `com.lsir10110.diarys` versionCode 1 versionName 1.0.0 label 素记；合并清单唯一权限 `com.lsir10110.diarys.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`，`allowBackup=false`、`usesCleartextTraffic=false`。
- 自检：`docs/tools/check.py` PASS 5/5。
- 模拟器：API 26、API 36 均以 `-no-snapshot-load -no-boot-anim -no-audio -no-window -gpu swiftshader_indirect` 启动，测试与冒烟后已用 `adb emu kill` 关闭，`adb devices` 为空。

### A03 迁移回归结论

- `MigrationTest.migrate2To3PreservesDataAndAddsImageColumns`：v2 数据经 `MIGRATION_2_3` 升级后 `document_image.offset16` 为空、`caption` 为空串，原有 entry/book/chapter/tag/asset/image/anchor 数据与审计、外键、integrity check 均通过。
- `MigrationTest.migrate1To3RekeysDraftsAndPreservesBookChapterLinks`：v1 `draft-<uuid>` 经 `MIGRATION_1_2` + `MIGRATION_2_3` 重键为新 UUID v4，保留 `draft_of`、章节 `source_id`、标签、图片关联与锚点。
- `MigrationTest.failedMigrationRollsBackAndKeepsDatabaseForCompatibleRetry`：自定义 2→3 迁移先执行 `ALTER` 再抛 `injected migration failure`，失败后原库仍为版本 2、原正文保留、`document_image` 无新增列或按定义回滚；用真实迁移重开成功升级到 v3 且数据保留。该测试验证的是数据库层迁移回滚，不等于真机升级路径的手工验证。

### A21 故障回归结论

- 既有与新增故障测试：迁移失败不丢原库（本轮）；迁移后进程重启、迁移后备份恢复与恢复中断/清理（`RestoreManagerTest`、`ArchiveValidatorTest`、`T11BoundaryTest`、`ImageRecoveryTest` 等在本轮 API 26 全量 132 项中全部通过）；恢复独占与空库限制由 T11–T16 既有测试覆盖。
- 本轮新增的自定义迁移失败测试只覆盖数据库半途失败；恢复提交中断、图片移动失败、导出中断、取消等故障场景未做新的专项注入，沿用既有测试与 T11–T16 记录。

### 场景

| 场景 | 结果 |
|---|---|
| 迁移失败出口 | `StartupScreensTest`：失败页显示「数据库升级未完成」、保留原数据说明、错误详情；重试/退出按钮 tag 存在、高度不小于 48 dp、各触发一次回调。`DatabaseGateTest`：失败状态保存错误、重试恢复、取消不计失败。 |
| v2→v3 迁移 | `MigrationTest.migrate2To3PreservesDataAndAddsImageColumns` 通过。 |
| v1→v3 迁移 | `MigrationTest.migrate1To3RekeysDraftsAndPreservesBookChapterLinks` 通过。 |
| 迁移中途失败与重试 | `MigrationTest.failedMigrationRollsBackAndKeepsDatabaseForCompatibleRetry` 通过。 |
| 正式签名与包信息 | `apksigner verify`、`aapt2 dump badging`、合并清单检查通过（v2 签名；`com.lsir10110.diarys` v1.0.0；唯一权限为 AndroidX 内部权限；备份关闭；明文流量关闭）。 |
| Release 冒烟 | API 26 Status ok 886 ms，UI dump 显示空首页文案「素记/草稿箱/…/还没有日记/写第一篇/从备份恢复」，无崩溃。API 36 Status ok 960 ms；启动时出现 `Application Not Responding: com.android.systemui` 系统弹窗（非本应用崩溃），点 Wait 后 `mCurrentFocus` 回到 `com.lsir10110.diarys/dev.localdiary.app.MainActivity`，UI dump 同样显示首页文案，`pidof` 进程仍在，crash buffer 为空。 |
| 既有功能全量回归 | API 26 全量 132/132 通过，含 T01–T17 既有 127 项与图文编辑器回归。 |

证据日志（工作区忽略目录 `.work/`）：`t18_build_lint.log`、`t18_targeted_api26.log`、`t18_targeted_api36.log`、`t18_connected_api26.log`；结果 XML 归档 `t18_results_api26.xml`、`t18_results_api36.xml`；Release UI dump `t18_release_api26_ui.xml`、`t18_release_api36_ui.xml`；签名 APK `.work/Diarys-v1.0.0-release.apk`。这些路径只作本机复现证据，不随仓库提交。

### 未验证项

- 未做真机安装、升级与验收：A03 迁移的真实设备升级路径、A17 60 Hz 真机性能门槛（P95 ≤ 20 ms、>50 ms <1%）、A21 恢复/导出/迁移等故障注入演练、A25 真实设备上安装/升级/失败回退流程，均需用户真机自测；A16 手感与 T13–T17 遗留真机项仍待验证。
- 未在真机验证 `FLAG_SECURE`、飞行模式离线、V1/V2 备份文件在旧版本与新版本间的往返恢复、中文输入法、TalkBack、系统字号 2.0、横屏/旋转。
- API 36 全量 132 项未运行（仅定向 5/5）；沿用 T15–T17 的模拟器稳定性记录。
- 未新增 V2 备份与 v2→v3 迁移组合的专项自动化用例；V1 备份回归依赖既有测试集。
- `t18_results_api36.xml` 只包含定向 5 项；API 36 启动冒烟时模拟器的 System UI ANR 属模拟器环境问题，未复现到真机。
