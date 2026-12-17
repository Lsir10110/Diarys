# 02　工程基线与接口

[入口](README.md) · [数据库](03-database.md) · [依据](09-decisions.md)

## 1. 一次性搭建

建议新建 Android Studio 的 Empty Activity 工程，目录 `android-app/`，单模块 `:app`，Kotlin DSL。`namespace`、源码与测试包名使用 `dev.localdiary.app`，debug applicationId 加 `.debug`；T18 确定正式 applicationId 为 `com.lsir10110.diarys`，发布签名密钥与密码只保存在本地 `.work/release/` 并由签名保管者持有、不入库。UI 名称集中在字符串资源，应用名为“素记”（2026-12-16 确定）。不把现有 HTML 打进 WebView。

| 项目 | 工程起点 | 理由 |
|---|---|---|
| 平台 | minSdk 26，compileSdk / targetSdk 36，Java 与 Kotlin JVM 17 | 直接使用 java.time，简化日期与文件处理。只作为内部开发基线，发布前按渠道重新核验 |
| 构建 | JDK 17，Gradle Wrapper 8.13，AGP 8.13.2，Kotlin 和 Compose 插件 2.3.0，KSP 2.3.4 | 固定插件版本，减少初期构建差异。此处选择独立 Kotlin Android 插件的 AGP 8 配置 |
| UI | Jetpack Compose BOM 2025.12.00，Material 3，Navigation Compose，单 Activity | 原生输入法、生命周期、Canvas 与语义化操作。阅读器不依赖网页 |
| 数据 | Room 2.8.4 + 系统 SQLite，协程、Flow，Preferences DataStore | 表关系、事务和迁移放 Room。字号等轻设置与内容分离 |
| 文件 | ContentResolver、应用私有文件、BitmapFactory、ExifInterface 或平台解码、java.util.zip、kotlinx.serialization | 图片与备份流式处理。无需 HTTP 客户端。API 26–27 用 AndroidX ExifInterface 1.4.2 读取 JPEG 方向，API 28 起由 ImageDecoder 处理，避免二次旋转 |
| 依赖组织 | 手工 AppContainer、构造函数注入，单进程 | 数据库、文件仓、写锁全局单例。测试可替换 Clock、磁盘及仓库。后续再评估拆模块 |

[可复制版本目录](android/libs.versions.toml) 提供初始坐标，未在本机解析 Android 依赖。合入模板的 `gradle/libs.versions.toml`，去掉重复别名，保留模板现有 AndroidX Test、JUnit、测试 runner 与工具预览依赖。仓库使用 google()、mavenCentral() 和插件仓库 gradlePluginPortal()。首次下载 SDK 和依赖可联网，应用运行无需联网。依赖完成后缓存并提交 Wrapper 与版本目录，禁止动态版本。

```kotlin
// app/build.gradle.kts 的核心配置，保留模板的 namespace、applicationId、版本和测试配置
plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}
android {
    compileSdk = 36
    defaultConfig { minSdk = 26; targetSdk = 36 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    sourceSets["androidTest"].assets.srcDir("$projectDir/schemas")
}
kotlin { jvmToolchain(17) }
room { schemaDirectory("$projectDir/schemas") }
dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material)
    implementation(libs.activity)
    implementation(libs.exif)
    implementation(libs.lifecycle.ui)
    implementation(libs.lifecycle.vm)
    implementation(libs.nav)
    implementation(libs.preferences)
    implementation(libs.coroutines)
    implementation(libs.json)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.room.test)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
}
```

把 [备份规则](android/res/xml/backup_rules.xml) 与 [数据提取规则](android/res/xml/data_extraction_rules.xml) 复制到模块 `src/main/res/xml/`。按 [Manifest 属性](android/AndroidManifest.fragment.xml) 合并，保留启动 Activity 与已有 theme。确认合并后的 Release 清单。T01 必须完成首次构建、Room 代码生成和 API 26/36 启动验证后才冻结版本。若需调整，在 09 记录变更原因。

## 2. 目录与依赖方向

```text
app/src/main/java/dev/localdiary/app/
  DiaryApp.kt          AppContainer.kt        MainActivity.kt
  navigation/          Routes.kt              DiaryNavHost.kt
  core/                ClockProvider.kt       Failures.kt       WriteGate.kt
  domain/model/        Entry.kt  Draft.kt  Book.kt  Anchor.kt  Asset.kt
  domain/usecase/      CommitDraft.kt         BindBook.kt       RestoreArchive.kt
  data/db/             DiaryDb.kt  entity/  dao/  migrations/
  data/files/          AssetStore.kt  ImageImporter.kt  GarbageCollector.kt
  data/archive/        ManifestV1.kt  ArchiveWriter.kt  ArchiveValidator.kt  ArchiveReader.kt
  data/repo/           RoomDiaryRepository.kt RoomBookRepository.kt SettingsRepository.kt
  feature/             timeline/ editor/ detail/ calendar/ search/ library/ settings/ transfer/
  reader/              layout/ gesture/ drawing/ accessibility/
app/schemas/           每一版 Room 导出的 schema JSON
app/src/test/          业务规则、文本、时间和手势
app/src/androidTest/   Room、迁移、选择器、UI、文件与分页
```

界面产生动作 → ViewModel 发出业务请求 → 用例组合仓库 → DAO / AssetStore → Flow 更新界面。简单读取允许 ViewModel 直接调用仓库。界面层不拼 SQL，DAO 不返回 Bitmap。书籍排版只消费不可变章节，不修改原文。复杂参数通过构造函数注入，避免到处读取 Context。

## 3. 接口约定

以下为接口签名草案，模型按 [03](03-database.md) 实现。Id 是规范 UUID 字符串，Revision 为 Long，结果为成功值或可识别的 Failure。分页 Cursor 包含 diaryDate、minute、id。DraftSnapshot 是主线程复制出的不可变文本、元数据、标签和图像摘要，不传可变文本缓冲区。

```kotlin
interface DiaryRepository {
    fun observeEntry(id: Id): Flow<Entry?>
    fun observeDrafts(): Flow<List<DraftSummary>>
    fun observeMonth(month: YearMonth): Flow<List<DayCount>>
    suspend fun timeline(after: Cursor?): List<EntrySummary>
    suspend fun search(filter: Filter, skip: Int): List<EntrySummary>
    suspend fun openDraft(entryId: Id?, date: LocalDate): Draft
    suspend fun flush(draft: DraftSnapshot, expectedRevision: Long): Long
    suspend fun commit(draftId: Id, expectedRevision: Long): Id
    suspend fun discard(draftId: Id, expectedRevision: Long)
    suspend fun trash(id: Id, expectedRevision: Long)
    suspend fun restore(id: Id, expectedRevision: Long)
    suspend fun purge(id: Id, expectedRevision: Long)
    suspend fun favorite(id: Id, enabled: Boolean, expectedRevision: Long)
}
interface BookRepository {
    suspend fun bind(spec: BookSpec, ordered: List<VersionedId>): Id
    fun observeShelf(): Flow<List<BookSummary>>
    suspend fun chapter(bookId: Id, ordinal: Int): Chapter
    suspend fun anchors(bookId: Id): List<Anchor>
    suspend fun putAnchor(anchor: Anchor)
    suspend fun clearBookmark(bookId: Id)
    suspend fun rename(bookId: Id, title: String)
    suspend fun remove(bookId: Id)
}
interface BackupRepository {
    suspend fun exportTo(target: Uri, report: (Progress) -> Unit): Receipt
    suspend fun inspect(source: Uri, report: (Progress) -> Unit): Preview
    suspend fun restoreEmpty(previewId: Id, report: (Progress) -> Unit): Receipt
    suspend fun cancelPreview(previewId: Id)
}
```

- 列表使用轻投影。首次和回前台刷新，Room InvalidationTracker 观察 document、document_tag、document_image，发生数据变化时作废旧游标，从首屏重取并按首个可见 ID 恢复位置。筛选输入 debounce 200 ms + flatMapLatest，在结果合并时校验条件代次。
- 界面加载状态统一为 Loading、Content、Empty、Error。StateFlow 用 collectAsStateWithLifecycle 收集。提交成功返回 ID，导航消费一次。配置变化不能再次触发提交。
- 读写使用挂起接口，Room DAO 由 Room 调度。图像解码、文件、校验和在受限 IO/Default 调度器执行。Compose 测量与绘制遵守 UI 线程约束。禁止主线程磁盘读写或全书排版。
- 写入串行化顺序固定为编辑会话队列 → 应用级 WriteGate → Room 事务。WriteGate 是单进程 Mutex。复合用例只在最外层获取，内部使用已持锁函数，避免不可重入锁。文件准备在事务外。备份与恢复的锁范围见 06。
- 小型偏好只有 fontScale 0.9/1.0/1.15、turnSpeed FAST/NORMAL/SLOW、reduceMotion 布尔、lastVerifiedBackupMs 可空。默认 1.0、NORMAL、跟随系统、无。最后验证时间只作提醒，真实可恢复性由重新校验决定。内容和书签不进 DataStore。

## 4. 错误和日志

| 错误 | 界面行为 | 恢复条件 |
|---|---|---|
| InvalidInput(field) | 定位具体字段，保留输入 | 修正后重试 |
| StaleRevision / NotFound | 显示当前状态，编辑允许另存副本 | 禁止覆盖或复活旧数据 |
| DraftExists | 打开待处理草稿入口 | 完成或明确放弃 |
| StorageFull / IoFailure | 停止成功提示，展示释放空间、重试 | 保留内存文本和最后已提交草稿 |
| MissingAsset / UnsupportedImage | 占位或单项错误 | 原资料保持可读，完整备份失败要报告 |
| ArchiveInvalid / UnsupportedVersion / NotEmpty | 显示简短原因和安全出口 | 不修改原库 |
| DatabaseUnavailable | 进入只读故障提示，如可读则允许导出 | 保留数据库和日志文件，禁用自动删库 |
| Cancelled | 回到原页 | 协程取消继续向上传播，finally 释放暂存资源 |

生产日志仅留内部错误码、版本、耗时和计数。禁止记录正文、标题、路径、Uri、SQL 实参、图像摘要和备份内容。不得把异常原文直接显示给用户。
