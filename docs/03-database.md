# 03　数据库设计与一致性

[入口](README.md) · [建表](sql/schema-v1.sql) · [查询](sql/queries.sql) · [数据审计](sql/audit.sql)

## 1. 存储分工

Room 以 `diary.db` 为唯一业务数据库，采用应用内部默认数据库目录，单进程单实例，启用外键和 WAL。图片正文独立放在 `noBackupFilesDir/assets/`。临时文件放 `noBackupFilesDir/staging/<jobId>/`，可再生缩略图放 `cacheDir/thumb/`。媒体只通过小写 SHA-256 定位，路径为 `assets/<前两位>/<完整摘要>`，没有扩展名。禁止保存外部绝对路径、长期 Uri 或 base64 图片。

文档表以 kind 区分正式记录、草稿、书籍章节。三者共享文本、日期、标签、图片顺序，在数据库中各自持有一行。这样草稿可回滚，章节可保留旧版，单张图片仍只存一次。任何业务查询都要写清 kind。

```mermaid
erDiagram
    book ||--|{ document : "book_id 仅章节"
    document ||--o{ document_tag : "标签"
    document ||--o{ document_image : "有序图片"
    asset ||--o{ document_image : "共享文件"
    document ||--o{ anchor : "章节复合外键"
    document o|--o| document : "原日记与编辑草稿"
```

## 2. 字段契约

完整字段类型、主键和 NULL 规则以 SQL 为准。SQLite TEXT 映射 String。时间戳、revision、文件字节数用 Long，其他计数和位置用 Int。favorite 在实体为 Boolean，备份编码为整数 0 或 1。所有 ID 用 UUID v4 小写带连字符，使用随机生成器。创建和更新时间是 UTC Unix 毫秒。设备时钟可能回拨，禁止用时间代替 revision。

| 表 | 字段 | 约束与用途 |
|---|---|---|
| book | id、title、cover、created_ms | 一本书的身份。章节顺序不可变。改名不改内容 |
| document | id、kind | 全库文档主键。合法种类 ENTRY、DRAFT、CHAPTER |
|  | diary_date、minute、zone_id | ISO YYYY-MM-DD、分钟、创建时 ZoneId。日期和分钟表达用户意图，不从 UTC 反推 |
|  | title、body、mood、place | 标题与正文允许空字符串，其余可空。详见 [01](01-scope.md) |
|  | favorite、deleted_ms | 仅 ENTRY 可收藏和入回收站。deleted_ms 非空即已删除 |
|  | created_ms、updated_ms、revision | 新行 revision=1。持久修改 revision+1。修改不覆盖 created_ms |
|  | draft_of、base_revision | 编辑草稿共同非空，引用一条活动 ENTRY，记录打开时正式版号。新建草稿均为 NULL |
|  | book_id、ordinal、source_id | 仅章节三者必填。ordinal 从 0 连续。source_id 仅记录来源 UUID，不作外键，允许原文已永久删除 |
| document_tag | document_id、tag | 联合主键。标签嵌入每份文档，无全局改名。标签选择器只查活动 ENTRY 去重 |
| asset | sha256、mime、bytes、width、height | 摘要对应最终存储字节。正尺寸正长度，元数据来自实际解码。文件不可原地编辑 |
| document_image | document_id、position、sha256 | position 从 0 连续。每个文档内摘要唯一，asset 外键 RESTRICT |
| anchor | book_id、kind、ordinal、block、offset16、updated_ms | 每书每种至多一行。PROGRESS 或 BOOKMARK。复合外键绑定该书章节，具体坐标见 [05](05-reader.md) |

### 行的合法组合

| kind | draft_of / base_revision | book_id / ordinal / source_id | favorite / deleted_ms | 可见范围 |
|---|---|---|---|---|
| ENTRY | NULL / NULL | 全 NULL | 0 或 1 / NULL 或时间 | 时间线或回收站 |
| DRAFT | 均空或均非空 | 全 NULL | 0 / NULL | 草稿箱与编辑器 |
| CHAPTER | 均空 | 全非空 | 0 / NULL | 指定书籍和目录 |

SQLite 唯一索引允许多个 NULL，`uq_draft` 只限制同一原文的编辑草稿数量。`uq_chapter` 同时作为 anchor 的复合父键，创建 Room Entity 时保留相同列序和唯一性。`uq_source` 杜绝一本书重复收录。形状、文本限制和连续序号由仓库与导入器共用 Validator 校验。DDL 仅声明 Room 可以直接生成的约束。`audit.sql` 是补充检查，不能代替字段校验。

## 3. Room 落地清单

- 使用 @Entity(tableName=...)、@ColumnInfo(name=...) 精确对应表列。索引按 DDL 显式命名，联合主键顺序保持一致。声明全部 @ForeignKey，特别是自引用、CASCADE、RESTRICT 和复合父键。不可空属性不提供数据库默认值，新增记录显式填满。
- @Database(version=2, exportSchema=true) 纳入六个实体。保留 `app/schemas/…/1.json` 和 `2.json`。开发库由 Room 创建，不要在 Room 的 onCreate 里重复执行 DDL、BEGIN 或 PRAGMA user_version。
- 将 [queries.sql](sql/queries.sql) 中每段命名 SQL 分别映射为 DAO。SELECT 返回投影或 Flow，UPDATE/DELETE 返回受影响行数。INSERT SELECT 后以同事务的 changes() 或按主键查询验证确实插入一行。异常要抛出事务再转换错误。
- [audit.sql](sql/audit.sql) 在导入前的临时库、正式导入提交前、迁移测试中执行，预期零行。另跑 PRAGMA foreign_key_check 预期零行，PRAGMA integrity_check 预期单行 ok。全库检查放后台，避免每次启动阻塞。
- 首次 Room 构建比较 table_info、foreign_key_list、index_list/index_info 与参考库，忽略 Room 内部表、SQLite 自动索引名和 SQL 空白。空表数据导入、备份再导入均过关后标记 T02 完成。

## 4. 写操作的原子边界

所有业务写经过 WriteGate。检查版本、写主表和子表必须处于同一个 withTransaction，0 行更新视为冲突，禁止先查版本再分开提交。禁止对 document 或 book 使用 INSERT OR REPLACE，以免级联删除子行。

| 操作 | 同一事务内的动作 | 失败 |
|---|---|---|
| 打开已有日记 | 查 active ENTRY，先找 draft_of。已有则返回待恢复标识。否则按需复制内容及关联，draft revision=1、favorite=0 | 唯一冲突重读已存在草稿 |
| 保存草稿 | WHERE id、kind=DRAFT、revision 匹配，更新内容与版号。替换标签、图片关联 | 事务失败保留旧草稿，可重试 |
| 首次完成 | 原位把新建 DRAFT 改 ENTRY，保留 ID 和子表，更新保存时间和版号 | 再点不能二次创建 |
| 完成修改 | 读取指定版本草稿。用 base_revision 执行 applyDraft。替换原文标签/图片，再删除草稿。保留正式收藏值、ID、创建时间 | 任一环节失败回滚，旧稿和原文都在 |
| 收藏 | 只更新 active ENTRY 的 favorite、updated_ms、revision。若存在草稿且 base_revision 正好等于旧版，同事务将其 base_revision 前推一版 | 不可让标签/正文变化通过同一捷径跳过版本保护 |
| 回收/恢复/永久删除 | 调用 trash、restore、purge。仅在确认后永久删除，外键连带移除该文档的子行 | 有草稿先提示处理。失败不显示已删除 |
| 成书 | 插入 book，再逐篇执行 chapter、copyTags、copyImages，验证篇数与连续序号 | 任一失败整本取消 |
| 删除书 | 二次确认后按 ID 删 book，级联章节、标签、图片关联和 anchor | 原文不参与 |
| 更新阅读位置 | 按 book_id + kind 先 UPDATE，0 行则 INSERT。按会话序列丢弃晚到的旧事件 | 失败提示进度未记住，保留阅读 |
| 恢复 | 所有文件可用后单事务写入空库，提交前运行关系检查 | 见 [06](06-backup.md) |

编辑草稿 flush 不得覆盖数据库中 draft_of 和 base_revision。收藏仅修改正式记录和匹配草稿的基准版号，无需改草稿正文版号。其余并发冲突走 [04](04-editor.md) 的另存流程。

## 5. 查询和性能

- 时间线首屏传三个 NULL，下一页传最后一行三元组。按 `ix_timeline` 倒序读取。月历传本月第一天和下月第一天，采用左闭右开。9999 年 12 月上界用专用 <= '9999-12-31' 查询。日历某日查询加 diary_date=:day。收藏列表固定 favorite=1。详情与标签图片组合读取使用 @Transaction。
- 按 `instr(lower(column),lower(:q))` 搜索字面串，参数绑定，百分号和下划线不作通配符。普通索引不会加速正文子串扫描。先量 1 万篇，若超出 08 预算，先缩小日期范围、缓存最近结果，再单独评估中文索引。不能在首版假设所有设备有同一种中文分词器。
- 选择标签用 DISTINCT tag 联结活动 ENTRY。地点候选只取活动 ENTRY 的非空地点。T07 将日期、精确地点、精确标签、心情和收藏作为可选的相交条件，和关键词共用 search 查询，按 30 行一页加载摘要。书架只读 book 和章节计数，目录只加载 ordinal、日期、标题或首句，阅读时按需读一章。禁止一次把全库图片或正文映射进列表。
- 回收站按 deleted_ms、id 倒序读取摘要。永久删除分两次读取确认范围，单篇传 sourceId，清空传 NULL。第一次返回 `trashVersions`、`retainedBooks` 供确认。第二次在写事务内比较有序结果，若为空或不符则中止。按 book.id 分组展示书名、收录篇数和第一处章节序号，展示时从 1 开始计数。记录候选图片摘要后删除，受影响行数须与确认篇数相同。
- 引用回收见 04。回收站、草稿、书籍章节全部计入图片引用。无需维护容易漂移的 ref_count。

## 6. 升级政策

正式数据库版本、备份格式版本、阅读排版版本分别演进。升级前保留历史 schema。每次表结构变更递增 Room 版本，编写 Migration，按新建表 → 明确列映射拷贝 → 校验计数与外键 → 切换表和索引的顺序执行。列数据回填要有可解释的默认值。首次发布后每次升级测试最老支持版本、上一个版本及逐级路径。

MigrationTestHelper 既验证结构，也要自行断言正文、图片摘要、草稿基准、书和锚点。迁移出错保留原库，提示重试或使用兼容版本。禁止 fallbackToDestructiveMigration，禁止降级时清空数据库。本机 Room 版本 2 与备份格式 V1 分开演进。T05.1 的 1→2 为数据迁移，六表结构不变，参考 DDL 保留为 V1 基线。

旧编辑器生成的 `draft-<UUID>` 在转为正式日记后仍带前缀。升级时复用可用的 UUID 后缀，遇到冲突或不合法的后缀则分配新的 UUID v4。迁移事务同步改写编辑来源、章节来源、标签和图片关联，保持章节序号、进度和书签。保留旧空草稿，交由用户明确放弃。新写入由 kind 判断类型。不得直接去前缀覆盖已存在的记录。
