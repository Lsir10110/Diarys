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
