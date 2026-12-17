# 12 问题复盘与防复发手册

**建立日期** 2026-12-17　｜　**适用范围** 本地日记 Android 工程全部任务

这份文档记录已经发生并被修复的缺陷，以及当时没有拦住它们的原因。目的不是追责某一个提交，而是让下一次需求、实现或测试遇到同类风险时，能先查到教训和检查办法。新问题修复后直接追加条目，不改写历史结论。

## 1. 怎么使用和追加

- 排查问题时先看下方「排查顺序」和索引，必要时用 `git show <提交>` 查看修复细节，用 [11 验证记录](11-verification.md) 核对当次构建和测试证据。
- 每个缺陷、回归或几乎漏掉的问题追加一个 `INC-NNN` 条目。一个条目只记录一类根因；关联的多个症状可以列在一起。
- 条目要写清：现象、暴露方式、根因、测试为什么没拦住、已落下的防复发规则、回归测试、关联提交和验收用例。没有证据的猜测单独标「推测」，不要当成结论。
- 修复完成后补一条「当前状态」；同一类问题再次发生，不改旧条目，新增条目并在两者之间互相链接。
- 如果教训变成跨任务必须遵守的规则，同时写入 [07 开发计划](07-plan.md) 的交接约束或 [08 验收用例](08-qa.md)，不要只留在这份复盘里。

### 条目模板

```markdown
### INC-NNN 标题

- 日期 / 状态：YYYY-MM-DD / 已修复、已加回归、观察中
- 关联任务与提交：Txx，`commit`
- 影响范围：用户可见结果、涉及的数据或页面

**现象**
发生了什么，用户如何感知。

**根因**
代码或状态模型里哪条假设错了；触发条件和时序是什么。

**为什么没拦住**
缺少哪类测试、断言太弱、手动验证路径、文档/验收遗漏或发布变体没验证。

**防复发**
已经落地的代码约束、测试、清单或评审要求。

**回归证据**
测试名或验证记录编号。

**当前状态**
修复提交、是否继续观察、遗留事项。
```

## 2. 排查顺序

遇到保存、恢复、分页或发布类问题时，按下面顺序查，通常比先改 UI 更快找到根因。

1. **先看落盘结果**：最终数据库里是什么，最后一次成功保存的快照和 revision 是什么，而不是先看输入框里显示了什么。
2. **再看时序**：防抖、写队列、退出、完成、生命周期回调、配置变化分别在哪一个协程/作用域里执行，谁等待谁，取消了谁。
3. **再看契约**：ID 格式、日期时间格式、版本号、数据库外键、备份 schema 是否跨层一致；格式是否是正式契约而不是测试夹具约定。
4. **再看查询和列表**：刷新与分页是否共享游标，过滤器是否把合法数据隐藏了，空值、前导空白和时区边界是否覆盖。
5. **最后看界面与发布**：布局、样式、文案、字数口径、Release Manifest、安全标志和调试入口是否只在 Debug 验证过。

## 3. 事件索引

| 编号 | 问题摘要 | 来源 | 状态 |
|---|---|---|---|
| INC-001 | 编辑退出/恢复丢最新文本，在途写入与完成竞态 | T05.1 `9d3e156` | 已修复，已加回归 |
| INC-002 | 草稿生命周期错误、草稿箱不可见、放弃删除未校验 | T05.1 `9d3e156` | 已修复，已加回归 |
| INC-003 | 首次写入版本基线错误，草稿转正 ID 破坏 UUID 契约 | T05.1 `9d3e156` | 已修复，已加迁移测试 |
| INC-004 | 时间线刷新与旧游标分页竞态，预览被前导换行隐藏 | T05.1 `9d3e156` | 已修复，已加回归 |
| INC-005 | 编辑/详情规范、输入边界、Release 配置偏离验收 | T05.1 `9d3e156` | 已修复，部分需真机输入法验收 |
| INC-006 | 导出回读未绑定本次写出的清单，旧备份可被误认为本次成功 | T11.1 | 已修复，已加回归 |
| INC-007 | 两个 UTF-8 BOM 的空 TXT 可导入为草稿 | T11.1 | 已修复，已加回归 |
| INC-008 | 草稿预览先截断后清理，前导换行导致预览为空 | T11.1 | 已修复，已加回归 |
| INC-009 | 恢复空间估算重复计入已占空间，容量预警漏记录文件限制 | T11.1 | 已修复，已加回归 |
| INC-010 | Room `INSERT … SELECT` 的返回值是 rowid，被当作复制行数，成书校验误判 | T13 | 已修复，已加回归 |
| INC-011 | Compose 测试宿主缺少 `LocalAssetStore`，带图日记首页时间线异常 | T14 | 已修复，已加回归 |
| INC-012 | API 36 全量 instrumentation 中途模拟器进程消失，空失败被误认为产品失败 | T15 | 已记录，已补定向复验 |
| INC-013 | 书签断言把 PROGRESS 锚点与 BOOKMARK 整体比较导致超时；API 36 上连续阅读 `swipeUp()` 不滚动 | T16 | 已修复，已加回归 |
| INC-014 | DataStore 损坏测试字节被当作有效空偏好；空库隐藏底部栏导致「我的」不可达；文案子串断言命中多节点 | T17 | 已修复，已加回归 |

## 4. 事件详情

### INC-001 编辑退出/恢复丢最新文本，在途写入与完成竞态

- 日期 / 状态：2026-12-16 / 已修复，已加回归
- 关联任务与提交：T05.1，`9d3e156`
- 影响范围：草稿自动保存、返回退出、系统恢复、完成提交；用户会看到旧稿复现、最新文字丢失、重复提交或提交旧内容。

**现象**

自动保存 B 之后把文字改回 A，直接返回时没有落盘，草稿仍是 B；保存仍在途时撤回文字，可能用旧 revision 回写；防抖到期但页面没写时打开退出弹窗，关闭弹窗后不再保存；慢速首次保存时连点完成，出现重复提交或只提交旧内容；系统恢复或旋转期间完成，可能丢失上下文。

**根因**

「是否脏」拿当前文字和打开时文字比较，而不是和最后一次成功保存的快照比较；保存、退出、完成分别在自己的协程中执行，没有统一队列屏障；页面作用域中的写任务可随页面销毁被取消；日期时间半成品直接进入共享状态，导致整个快照校验失败并阻塞正文保存；组合输入超时后没有阻止完成。

**为什么没拦住**

JVM 测试主要覆盖正常防抖和接口返回成功，没有虚拟时钟驱动的竞态序列；仪器测试没有覆盖慢写、旋转重建、进程恢复和连续完成；手动测试只验证了新建和保存基线。

**防复发**

- 保存必须基于不可变快照、最后成功快照和 revision；退出/完成只能发生在保存队列屏障之后，并复检期间是否又有修改。
- 页面级任务不能承载不可取消的提交；使用应用范围协程和单写者租约，释放前完成或明确回滚。
- 组合输入未稳定和日期时间半成品只在对话框内处理，不能污染可保存快照，也不能阻塞正文保存。
- 每个保存类 bug 必须用虚拟时钟、阻塞通道或假时钟写成确定的时序测试，断言实际写序列和最终落盘内容。

**回归证据**

`EditorAndTimelineTest` 8 项；`EditorFlowTest` 2 项；`EditorInputTest`；[11 验证记录](11-verification.md) 的 T05.1 节。

**当前状态**

修复提交 `9d3e156` 已完成，JVM 与 API26/API36 仪器测试通过。真实中文输入法相关验收仍按计划跟踪。

### INC-002 草稿生命周期错误、草稿箱不可见、放弃删除未校验

- 日期 / 状态：2026-12-16 / 已修复，已加回归
- 关联任务与提交：T05.1，`9d3e156`
- 影响范围：打开旧文、草稿箱、放弃修改、重复草稿、元数据/图片草稿。

**现象**

打开旧文就插入一条永久空草稿，甚至未修改也留行；只改日期、清空正文或只加图片的草稿在草稿箱不可见；正文以大量换行开头时列表预览为空；旧文已有草稿时打开不再询问是否继续或放弃；放弃接口即使没删除到行也返回成功；同一篇被不同窗口同时编辑时可能产生重复草稿。

**根因**

把「草稿是否需要显示」错误地做成 SQL 的非空过滤，把「用户是否编辑」错误地和初始文本比较；打开时提前建行导致 revision 基线和草稿 ID 绑定错位；删除接口忽略受影响行数；编辑器缺少应用级单写会话互斥和恢复提示状态。

**为什么没拦住**

仓库测试夹具使用假 ID 和直接插入，绕过了真实打开流程；草稿箱测试只验证正常标题正文；删除测试没有模拟 stale revision；手动测试只覆盖新建后自动保存，没有覆盖元数据草稿、空正文草稿和带换行预览。

**防复发**

- 草稿应在首次有效修改时才落库，而不是打开页面就建行；打开旧文必须处理已有草稿的继续/放弃分支。
- 可编辑的草稿必须全部可见、可放弃；显示查询不要复用「是否值得展示」的业务过滤；预览过滤前导空白但保留原文。
- 更新/删除必须用 `WHERE id, revision` 并检查实际影响行数；同一篇/新草稿使用应用级单写者租约。
- 为「空标题/空正文/仅日期/仅图片/前导换行/旧草稿占据」分别写持久化测试和 UI 流程测试。

**回归证据**

`DraftRepositoryTest` 场景；`EditorFlowTest`；[11 验证记录](11-verification.md) T05.1 节。

**当前状态**

修复提交 `9d3e156` 已完成，相关仪器测试通过。

### INC-003 首次写入版本基线错误，草稿转正 ID 破坏 UUID 契约

- 日期 / 状态：2026-12-16 / 已修复，已加迁移
- 关联任务与提交：T05.1，`9d3e156`
- 影响范围：打开旧文后首次保存、并发修改检测、草稿转正/另存、数据库版本、备份与恢复。

**现象**

打开旧文后、首次落盘前原文被其他路径修改，首次保存仍以最新原文 revision 作为基线，覆盖冲突检测失效；草稿 ID 用 `draft-<uuid>`，转为正式日记后直接把带前缀的 ID 写入 `document.id`，后续 UUID 校验和备份契约不成立，需要 Room 1→2 迁移。

**根因**

仓库层用 `original?.revision` 计算 `baseRevision`，而不是打开时快照携带的基线；ID 生成是临时实现细节，没有在数据契约层统一生成与校验；测试使用假 ID（如 `flow-entry`）掩盖了正式数据格式要求。

**为什么没拦住**

测试构造数据时绕过了正常 ID 生成器；没有跨「草稿转正 → 正式条目 → 导出/校验」的契约测试；迁移只在问题暴露后补，初始 schema 设计时未把 ID 格式作为不可变跨层契约。

**防复发**

- 版本基线属于打开时快照，不能从当前数据库行重新取值；首次写入也必须能检测打开后的原文修改。
- ID、时间、日期、长度等跨层格式集中在一个领域规则里生成和校验；测试夹具不得使用正式契约之外的随意 ID。
- 数据格式一旦被导出/备份使用，就是跨版本契约；变更必须配迁移脚本、迁移测试和旧 schema 回放。
- 草稿转正前检查重复草稿并生成标准 UUID；新增 schema 变更同步更新 schema JSON、迁移测试和验证文档。

**回归证据**

`EditorAndTimelineTest` 的 `slowFirstWriteAndDoubleCompletionCommitOnlyLatestOnce` 等；`DraftRepositoryTest`；`DiarySchemaBaselineTest`；Room schema 1→2 迁移与 `Migrations.kt`。

**当前状态**

修复提交 `9d3e156` 已完成，迁移测试通过。

### INC-004 时间线刷新与旧游标分页竞态，预览被前导换行隐藏

- 日期 / 状态：2026-12-16 / 已修复，已加回归
- 关联任务与提交：T05.1，`9d3e156`
- 影响范围：首页时间线、搜索/筛选结果、日期分组、预览文本。

**现象**

刷新时已有 `loadMore` 在途，旧游标返回后拼接进新列表，中间条目被跳过；旧测试只看 `endReached`，没看完整列表；正文以换行开头时时间线预览为空；应用跨过午夜后首页日期没有更新。

**根因**

分页追加没有校验结果是否仍属于当前列表，刷新没有取消或隔离旧请求；SQL `substr(body,1,96)` 不做前导空白处理；`today` 只在首次组合时读取；刷新和生命周期回调重复触发。

**为什么没拦住**

测试只断言布尔标志和单页结果，没有构造刷新与新页返回交错的时序；预览测试只使用正常开头文本；没有覆盖跨午夜和生命周期重复刷新。

**防复发**

- 列表追加必须带游标/代次校验，刷新时让旧请求失效；状态更新以「完整列表内容」为断言对象，而不只是 `endReached`。
- 用于展示的预览在查询或领域层明确处理空白，但不要改动原文；修改 SQL 时补字形/换行边界测试。
- 时间、时区相关的「今天」从可注入时钟读取，并在生命周期/午夜边界重新计算。
- 并发列表问题用可控挂起的请求和结果顺序测试，不依赖设备速度碰运气。

**回归证据**

`EditorAndTimelineTest` 的 `refreshAndOldCursorCannotSkipMiddlePage`；`DraftRepositoryTest` 的前导换行预览测试；[11 验证记录](11-verification.md)。

**当前状态**

修复提交 `9d3e156` 已完成，回归测试通过。

### INC-005 编辑/详情规范、输入边界、Release 配置偏离验收

- 日期 / 状态：2026-12-16 / 已修复
- 关联任务与提交：T05.1，`9d3e156`
- 影响范围：新建/编辑页、详情页、日期时间输入、字数显示、Debug/Release 构建。

**现象**

编辑页顺序和「完成」位置、详情页标题顺序不符合「山信」视觉规范；日期或时间输入非法中间态会覆盖已确认状态或阻塞保存；字数用 UTF-16 长度显示，但正文要求按 Unicode 码点；Release 缺少 `FLAG_SECURE`，调试翻页入口在 Release 可见。

**根因**

功能实现先于视觉规范核对；文本输入验证放在 UI 临时状态与领域状态之间，没有单一确认边界；计数口径没有统一；安全标志和调试入口用调试思维处理，没有在 Release 变体核对。

**为什么没拦住**

主要构建和手动验证都使用 Debug APK；视觉规范没有逐条转为验收检查；输入边界只测试了正常格式；发布前没有检查 Release 合并 Manifest、导出组件和界面入口。

**防复发**

- 视觉/文案/布局规范按 [10 视觉风格基线](10-style.md) 逐条核对，编辑器与详情页改动必须有对应检查。
- 日期、时间、长度、字符边界在领域层提供单一校验入口；UI 只决定何时确认，不让非法中间态进入可保存状态。
- 明确定义字数口径（码点）与容量口径（UTF-16），在接近上限和超限时都显示正确。
- 安全标志、调试入口、权限和样板功能必须验证 Release 构建，不能只验证 Debug。
- 输入法与组合输入的真机验收未完成时，在验证记录中保留为未覆盖，不以模拟器测试代替。

**回归证据**

`EditorInputTest`；`EditorAndTimelineTest`；Release 构建核对；[11 验证记录](11-verification.md)。

**当前状态**

代码修复已随 `9d3e156` 完成。真实中文输入法（拼音组合、语音替换、粘贴 emoji、撤销）和真机视觉验收仍按原计划跟踪。

### INC-006 导出回读未绑定本次写出的清单，旧备份可被误认为本次成功

- 日期 / 状态：2026-12-17 / 已修复，已加回归
- 关联任务与提交：T11.1
- 影响范围：完整备份导出的回读校验与「上次校验通过」时间；提供方返回旧文件或错误内容时用户会得到错误的成功结论。

**现象**

日记收藏状态改变但记录数不变时，导出 B 后，如果回读提供方返回旧备份 A，`checkBackup` 能正确验证 A 自身有效，但导出路径也把 A 当作本次导出成功，并把最近校验时间更新为本次导出时间。QA 复现中旧包导出时间为 `1800000000000`，最近校验被更新为 `1800000060000`。

**根因**

`ArchiveWriter.writeLocked` 本次写出的 `ManifestV1` 被丢弃；回读只检查文件自身合法，没有与本次期望清单比对。相同计数不代表内容相同，`ManifestV1` 还包含 `exportedMs`、`recordsBytes` 与 `recordsSha256`。

**为什么没拦住**

原测试只覆盖写入后正常回读和目标自身校验，没有让 `DocumentAccess.openInput` 在导出后返回上一份合法旧包；同样的 fixtures 计数相同会被误认为等价。缺少「回读内容 ≠ 本次写出内容」的负向断言。

**防复发**

- 回读校验接收本次 `ManifestV1` 并与实际读到清单做完整相等比较；不一致返回 `VERIFY_FAILED`，不更新 `lastVerifiedMs`。
- 单独检查旧备份仍允许自校验（`expectedManifest = null`），但导出路径不得省略期望清单。
- 导出/回读测试必须使用内容不同但计数相同的两份备份，并断言结果不是 `Success`、最近校验时间不变。

**回归证据**

`T11BoundaryTest.rejectOldReadbackWithSameCounts`；`docs/11-verification.md` T11.1。

**当前状态**

T11.1 已修复并验证。

### INC-007 两个 UTF-8 BOM 的空 TXT 可导入为草稿

- 日期 / 状态：2026-12-17 / 已修复，已加回归
- 关联任务与提交：T11.1
- 影响范围：TXT 导入为草稿。

**现象**

文件为两个 U+FEFF 字符（编码上是两组 UTF-8 BOM）时，导入没有按“空文件”拒绝，生成了空草稿。

**根因**

`parseImport` 只移除第一个 3 字节 BOM，剩下 `U+FEFF`；Kotlin `String.isBlank()` 不把该字符视为空白，导致空白判断漏过。

**为什么没拦住**

`TextExchangeTest` 只有单 BOM 空文件、纯空格和换行测试；QA 边界测试才覆盖重复 BOM。

**防复发**

- TXT 空白判断把普通空白与剩余 `U+FEFF` 都视为空；只在全文为空时拒绝，正文内部的合法 `U+FEFF` 保留。
- 同时覆盖双 BOM 全空、单 BOM 全空、含内部 BOM 的正常文本，避免为了修空文件误删正文内容。

**回归证据**

`T11BoundaryTest.rejectDoubleBomOnly`；`TextExchangeTest.parseImportRejectsBlankAndBomOnlyFiles`（新增双 BOM 与内部 FEFF 断言）；`docs/11-verification.md` T11.1。

**当前状态**

T11.1 已修复并验证。

### INC-008 草稿预览先截断后清理，前导换行导致预览为空

- 日期 / 状态：2026-12-17 / 已修复，已加回归
- 关联任务与提交：T11.1
- 影响范围：草稿箱列表的摘要预览。

**现象**

无标题草稿正文开头有 96 个换行、随后是「正文首行」时，数据库原文保留完整，但草稿箱预览为空，标题也回退为默认值。

**根因**

`DocumentDao.drafts()` 使用 `substr(body,1,96)` 先截出前缀再交给 `EntryRules.previewText` 清理；截出的 96 个换行被清理后变成空串。时间线和搜索查询此前已用 `ltrim` 先去掉前导空白再截断（T05.1），草稿查询漏掉了同一处理。

**为什么没拦住**

草稿预览测试都使用正常文本开头，没有覆盖前导换行、制表符和不可见空白；同一套查询表达式在三处维护时没有统一回归。

**防复发**

- 展示型预览查询统一先 `ltrim`（沿用 timeline/search 的空白字符集合）再 `substr`，不改动数据库正文。
- 对草稿箱与时间线预览都加入前导换行的边界测试，断言原文仍完整、摘要显示首行正文。

**回归证据**

`T11BoundaryTest.previewSkipsLeadingBlankLines`；`docs/11-verification.md` T11.1。

**当前状态**

T11.1 已修复并验证。

### INC-009 恢复空间估算重复计入已占空间，容量预警漏记录文件限制

- 日期 / 状态：2026-12-17 / 已修复，已加回归
- 关联任务与提交：T11.1
- 影响范围：完整备份恢复的磁盘空间判断；数据管理页容量预警。

**现象**

恢复流程在源 ZIP 已复制、图片与临时库已落盘、并且临时图片随后只是同卷移动的情况下，仍把 `archiveBytes` 与全部 `assetBytes` 计入剩余空间，可能提前返回空间不足；容量预警只检查图片数、数据库与图片总占用，未覆盖独立的 256 MiB 记录文件阈值。

**根因**

空间公式直接复用了导出阶段“目标 ZIP 与媒体尚未存在”的预算思路，没有按恢复当前阶段扣除已占用空间；`usage()` 的预警指标用了数据库+图片代理，没有计算记录文件的实际大小。

**为什么没拦住**

已有空间测试只有 `available=0` 和充足空间两条极端路径，没有验证刚好等于剩余需求的边界值；容量预警没有记录字节级回归测试。该问题由 QA 代码审阅和本轮返修复核发现，不是自动化测试首轮失败发现。

**防复发**

- 恢复空间估算按阶段只保留尚未占用的数据库/日志增长 `recordsBytes*6 + 64MiB`；源包、暂存数据和同卷移动不重复计入。
- `usage()` 通过计数输出流实际扫描记录字节并检查 `RECORDS` 的 80% 阈值，扫描或结构异常不会误报为容量超限；阈值规则收敛为可单测的纯函数。
- 空间与预警边界用等于阈值的值测试，不只用 0/Max 两端。

**回归证据**

`T11BoundaryTest.restoreReservesOnlyRemainingDiskGrowth`；`BackupLimitRulesTest.nearLimitCoversEveryArchiveLimitAtEightyPercent`；`docs/11-verification.md` T11.1。容量扫描在超大库上的耗时尚未做性能测试。

**当前状态**

T11.1 已修复并验证；大库容量扫描性能列为后续容量测试观察项。

### INC-010 Room `INSERT … SELECT` 的返回值是 rowid，被当作复制行数

- 日期 / 状态：2026-12-17 / 已修复，已加回归
- 关联任务与提交：T13（书架、选篇排序、章节快照与书籍管理）
- 影响范围：`RoomDiaryRepository.createBook` 的标签/图片复制校验与成书事务结果；误判时整本回滚并返回 `BookCreateResult.Failure`，不会写入半成品。

**现象**

成书时对带多个标签或多张图片的日记，`copyTags` / `copyImages` 返回的数值与来源标签/图片数量不相等，事务抛出 `book tag copy mismatch` / `book image copy mismatch`，界面提示「生成书籍失败，请重试」，书架上没有新书。

**根因**

`chapter`、`copyTags`、`copyImages` 都是 `@Query` 的 `INSERT INTO … SELECT …` 且返回 `Long`。SQLite/Room 对这类写入返回的是最后插入行的 rowid，不是受影响行数；rowid 随表内已有行数与自增序列变化，与「复制了几行」没有固定关系。首版 `createBook` 把 `copyTags` / `copyImages` 的返回值直接与来源标签/图片计数比较，于是来源有 1 个标签但 rowid 不为 1，或来源有 2 个标签但返回更大 rowid 时，都会误判为复制不完整并触发整本回滚。

**为什么没拦住**

这是 T13 第一版实现时的 SQLite/Room 返回语义假设错误，不是既有代码回归。本轮新增的 `BookRepositoryTest` 在提交前发现：夹具先插入了其他行的标签和图片，且日记 `e2` 有 2 个标签，复制返回值与计数不再偶然相等。只有 0/1 个标签且表几乎为空的简单夹具会让 rowid 恰好等于计数，容易掩盖同类错误。

**防复发**

- `INSERT … SELECT` 的返回值只可用于判断「是否至少写入一行」（`> 0`，`chapter` 即按此使用），不得当作行数。
- 成书事务改为在 `copyImages`、`copyTags` 之后分别用 `imageDao.imagesOf(chapterId).size`、`tagDao.tagsOf(chapterId).size` 与复制前记录的来源计数核对，不一致即抛异常回滚；提交前再查询一次 `chapters(bookId)` 复核章节数、`ordinal` 从 0 连续、`source_id` 非空。
- 新增仓库测试使用多标签、多行既有数据与非空图片夹具，并断言书章的标签集合、图片摘要与来源一致。

**回归证据**

`BookRepositoryTest.createBookCopiesOrderedSnapshotsTagsAndImagesWithoutTouchingEntries`（来源 2 个标签 + 1 张图，断言书章标签集合 `{旅行, 家}`、图片摘要与正文快照）、`BookRepositoryTest.deletingOneCopyKeepsSharedImageAndDeletingLastCopyReclaimsIt` 等 `BookRepositoryTest` 6 项；`docs/11-verification.md` T13。

**当前状态**

T13 已修复并验证：API 31 与 API 26 全量 instrumentation 各 104/104 通过。其他使用 `INSERT … SELECT` 返回值的地方（如 `chapter`）只做 `> 0` 判断；后续新增同类查询须按本条目复核返回语义。

### INC-011 Compose 测试宿主缺少 `LocalAssetStore`，带图日记的首页时间线抛出异常

- 日期 / 状态：2026-12-17 / 已修复，已加回归
- 关联任务与提交：T14（阅读器、内容坐标分页与阅读进度）
- 影响范围：仅影响测试宿主，不涉及产品逻辑；`ReaderUiTest` 首次定向运行 6 项中 1 项失败，其余 5 项通过。

**现象**

`ReaderUiTest.readerShowsMissingImagePlaceholderOnItsOwnPage` 启动后立即抛出 `java.lang.IllegalStateException: Missing diary asset store`，栈经 `DiaryPhotosKt.LocalAssetStore` → `DiaryThumbnail` → `TimelineScreenKt.EntryRow`（`TimelineScreen.kt:493`）。

**根因**

首页时间线的条目缩略图读取 `LocalAssetStore`。生产入口 `MainActivity` 用 `CompositionLocalProvider(LocalAssetStore provides container.images)` 包裹 `DiaryNavHost`；测试宿主 `ReaderUiTest.launchUi` 只把 `AssetStore` 作为 `DiaryNavHost` 的参数传入（阅读器用），没有提供 `LocalAssetStore`。该用例是首个带图日记的用例，进入阅读器前首页时间线先渲染了带图条目。

**为什么没拦住**

- 首个用例只构造无图日记，因此未读取 `LocalAssetStore`；
- 图片缺失用例的失败发生在测试宿主渲染首页，而不是阅读器断言；
- `ReaderRepositoryTest` 直接调用仓库，不经过 Compose。

**防复发**

- 用 `DiaryNavHost` 启动界面的 UI 测试须与 `MainActivity` 一致，用 `CompositionLocalProvider(LocalAssetStore provides store)` 提供与夹具一致的存储；
- 新增依赖 `CompositionLocal` 的界面测试要同时覆盖带图路径。

**回归证据**

`ReaderUiTest` 2 项修复后通过；API 26 定向 6/6、全量 110/110 通过；API 36 全量 110/110 通过。见 `docs/11-verification.md` 的 T14 章节。

**当前状态**

T14 已修复并验证；后续新增存储相关 `CompositionLocal` 时同步更新测试宿主包装。

### INC-012 API 36 全量 instrumentation 中途模拟器进程消失，空失败与不完整结果

- 日期 / 状态：2026-12-17 / 已记录，已补定向复验
- 关联任务与提交：T15
- 影响范围：仅测试环境；API 36 全量两次运行分别只完成 93/114 与 95/114，未得到完整结果。

**现象**

`diary_api36` 全量运行约 1 分 40 秒时，设备 `emulator-5554` 消失，日志出现 `device 'emulator-5554' not found`；结果 XML 把当时正在执行的用例（第一次 `TrashFlowTest.personalPageClearsOnlyTrashAndDraftBlocksMove`，第二次 `BookUiTest.detailIncomeButtonPrefillsPicker`）记为无信息的 `<failure></failure>`，UTP 随后报告 `Expected 114 tests, received 92/95`，模拟器进程以退出码 1 结束。API 26 同版本全量 114/114 通过。

**根因**

模拟器进程在运行中退出（主机内存余量约 3 GB，使用 `-gpu swiftshader_indirect`；日志无错误文本，退出码 1）；UTP 将设备丢失时正在执行的用例记为失败且不填充失败信息。不是产品断言失败：两次“失败”用例不同，随后在新起模拟器上定向运行均通过。

**为什么没拦住**

没有在测试前检查主机余量与模拟器稳定性；看到 1 failed 容易直接当产品回归；XML 里的空 `<failure>` 和不完整 tests 数需要单独核对。

**防复发**

- 读取 connected 结果时同时核对实际执行数与总数、设备是否仍在、失败节点是否有信息；先查 `adb devices` 与日志中的 `device ... not found`，再判断产品回归。
- 设备中途丢失时保留该次日志与 XML，在新起模拟器上对涉及类做定向复验，并在验证记录里把“全量未完成”和“定向通过”分开写。
- 模拟器全量运行前确认主机内存充足；API 36 全量不稳定时优先用 API 26 全量 + API 36 定向覆盖，不把未完成结果写成通过。

**回归证据**

T15：API 26 全量 114/114 通过（`t15_connected_api26_final.log`）；API 36 定向 14/14 通过（`t15_targeted_api36.log`）；两次中断日志见 `t15_connected_api36.log`、`t15_connected_api36_retry.log`。见 `docs/11-verification.md` 的 T15 章节。

**当前状态**

已记录；T15 代码验证以 API 26 全量与 API 36 定向为准，API 36 全量列为未验证。

### INC-013 书签断言误用实体整体相等；连续阅读测试 `swipeUp()` 在 API 36 不滚动

- 日期 / 状态：2026-12-17 / 已修复
- 关联任务与提交：T16
- 影响范围：仅测试代码；实现未出错。

**现象**

- `ReaderUiTest` 三个书签测试超时：断言用 `bookmarkAnchor() == pageTwo`，其中 `pageTwo` 是 `PROGRESS` 页的 `AnchorEntity`；书签以 `kind=BOOKMARK` 保存，`AnchorEntity` 整体比较因 `kind` 不同永不相等，界面实际已写入书签。
- API 36 上 `readerContinuousModeScrollsAndBookmarksTheCurrentLine` 超时：`performTouchInput { swipeUp() }` 后滚动容器 `VerticalScrollAxisRange` 始终为 `value=0.0, maxValue=1642.0`；改成显式 `down(center); moveBy(Offset(0f, -120f), 300); up()` 后滚动并写入锚点。

**根因**

- 测试把锚点表的物理行（含 `kind`、`updatedMs`）当作书签值比较；PROGRESS 与 BOOKMARK 是两条不同行。
- API 36 模拟器上 Compose 测试的默认 `swipeUp()` 与 `SelectionContainer`/软件渲染组合下未产生滚动距离（API 26 同样代码可滚动），是测试输入方式的环境差异；显式拖动事件可稳定触发。

**防复发**

- 比较书签时只比较 `ordinal/block/offset16` 或经 `BookProgress` 值对象比较，不比较 `AnchorEntity` 整体；断言类型与返回值类型对齐（`BookProgress?`）。
- 连续阅读滚动测试用显式 `down/moveBy/up` 慢速拖拽，并在失败时先看滚动容器语义的 `value/maxValue` 再判断产品问题。

**回归证据**

T16：API 26 全量 120/120 通过（`t16_connected_api26.log`）；API 36 定向 16/16 通过（`t16_targeted_api36.log`）。见 `docs/11-verification.md` 的 T16 章节。

**当前状态**

已修复并验证。

### INC-014 DataStore 损坏测试字节被当作有效空偏好；空库隐藏底部栏；文案子串断言命中多节点

- 日期 / 状态：2026-12-17 / 已修复
- 关联任务与提交：T17
- 影响范围：仅测试代码；实现未出错。

**现象**

- `ReaderPreferencesTest` 向偏好文件写入 `"this is not a valid preferences protobuf"` 文本后期待损坏恢复提示，实际读取成功且 `preferencesReset` 未触发，测试失败。
- `SettingsUiTest` 从空库首页找不到「我的」入口；隐私页用 `onNodeWithText("未加密", substring = true)` 断言时失败：`Expected exactly '1' node but found '2' nodes`。

**根因**

- DataStore 的 protobuf 解析对该文本首字节 `0x74`（`'t'`）按合法 end-group tag 处理，直接得到一个空消息，文件被视为有效空偏好；要到真正 wire 格式错误才会走 `ReplaceFileCorruptionHandler`。
- 空库首页时间线为空时底部标签栏按 `tab != HOME || timeline.items.isNotEmpty()` 隐藏，「我的」标签不可见；需要在测试前置一条日记。
- 隐私页段落标题与正文都含「未加密」，子串匹配命中两个语义节点。

**防复发**

- 损坏偏好测试使用真正解析失败的字节（如 `byteArrayOf(0x0a, 0x10, 0x01)`），而不是随意文本。
- 依赖底部标签的 UI 测试先 seed 一条活动日记，或直接从目标路由进入；断言文案时用唯一短语或精确文本，避免对标题与正文共享子串做单节点断言。

**回归证据**

T17：JVM 86/86（`t17_build_lint_final.log`）；API 26 全量 127/127（`t17_connected_api26.log`）；API 36 定向 16/16（`t17_targeted_api36_settings.log`、`t17_targeted_api36_reader.log`）。见 `docs/11-verification.md` 的 T17 章节。

**当前状态**

已修复并验证。

### INC-015 API 36 模拟器 System UI ANR 弹窗遮挡 Release 冒烟界面

- 日期 / 状态：2026-12-17 / 已识别，环境问题非产品缺陷
- 关联任务与提交：T18
- 影响范围：仅 API 36 模拟器 Release 冒烟验证。

**现象**

Release APK 在 API 36 模拟器冷启动 960 ms 后，项目 `MainActivity` 已处于 `topResumedActivity`，但 `mCurrentFocus` 为 `Application Not Responding: com.android.systemui`，UI dump 只看到「System UI isn't responding / Close app / Wait」，易被误判为本应用卡死。

**根因**

`-no-window -gpu swiftshader_indirect` 的无窗冷启动模拟器上 System UI 首次启动发生 ANR，与本应用无关；本应用无 crash buffer、进程存活，点弹窗「Wait」后焦点回到本应用并正常显示空首页。

**防复发**

- 冒烟判定以 `topResumedActivity`、`pidof`、crash buffer、`mCurrentFocus` 组合判断，不只看 UI dump 文案；遇到系统 ANR 弹窗先查焦点与 logcat 再下结论。
- 模拟器冒烟此现象与 T15–T17 的 API 36 全量中途崩溃同属模拟器环境不稳定，记录到验证证据而不是当作产品失败。

**回归证据**

`docs/11-verification.md` 的 T18 章节 Release 冒烟记录；`.work/t18_release_api36_ui.xml`。

## 5. 下次开始任务前的检查清单

- [ ] 先把本文涉及的任务不变量写进实现说明：最后成功快照、revision、ID 格式、时区、交易边界和取消语义。
- [ ] 新建/修改测试先写「最终数据库/文件/列表应是什么」，再写操作序列；至少覆盖一个并发或异常分支。
- [ ] 针对 UI 改动核对 [10 视觉风格基线](10-style.md)、字数和文案口径；针对发布相关改动构建 Release 检查。
- [ ] 任何「未覆盖/未验证/临时绕过」都要写入 [11 验证记录](11-verification.md)，不得用「测试通过」概括未验证的验收项。
- [ ] 修复提交说明包含任务编号、根因、回归测试名和文档更新；提交前重新阅读本清单。
