# 2  系统设计

## 2.1 架构模式

### 2.1.1 架构模式选择

系统采用 MVC 分层架构，并把 MVC 扩展为「视图层 — 服务层 — 业务层 — 模型层 — 数据层」五个包（view / service / parser·search·export / model / db）。选择这一架构的理由是：

（1）BibTeX 解析、去重、格式化这些核心算法与 Swing 界面是两类变化原因完全不同的代码。分层后业务层可以在不启动任何窗口的环境下被 SelfTest 直接调用，这正是 145 项断言能够脱离图形界面运行的前提。

（2）系统必须兼容「有数据库」与「无数据库」两种运行形态。把 JDBC 访问收敛到独立的数据层后，「探测 + 降级」逻辑只需在 DatabaseManager 一处处理，服务层与视图层完全不感知；服务层 RefLibrary 再以「内存列表为主、数据库尽力同步」的门面模式统一状态，任何界面操作都先改内存再写库，数据库故障只体现为状态栏的一行警告。

（3）四个面板（表格、分组树、标签列表、统计）共享同一份数据。若让面板各自调 DAO，很快会出现「A 面板删了条目、B 面板还在显示」的不一致。因此由 RefLibrary 充当唯一数据源，配合 LibraryListener 监听器做变更广播：任何增删改触发 fireChanged()，主窗口 refreshAll() 统一刷新，视图之间永远不直接通信。

### 2.1.2 架构图

<<FIG:fig2-1_系统架构图.png|图 2-1  系统架构图>>

各层职责如下：

（1）视图层（view 包）：MainFrame 负责窗口布局（BorderLayout 五区）、六个菜单与全部事件分派；SearchPanel 提供两行检索条件；EntryTablePanel 是自定义 TableModel 的主表格；CollectionTreePanel 与 TagListPanel 分别以 JTree、JList 呈现分组与标签；StatsPanel 用 Graphics 手绘统计柱状图；EntryEditDialog 是三页表单的模态编辑对话框；UITheme 统一配色与中文字体。视图层不包含任何解析与 SQL 代码。

（2）服务层（service 包）：RefLibrary 是 Model 层门面，持有内存中的条目、分组、标签列表，负责导入编排、去重合并、引用键补全与变更广播；SampleLibrary 提供内置示例库；StatsCollector 提供纯计算的统计函数。

（3）业务层（parser / search / export 包）：BibTeXParser、BibTeXWriter、CitationKeyGenerator 构成 BibTeX 的读、写、键生成三件套；SearchEngine、SearchCriteria、InvertedIndex、DuplicateFinder 构成检索与去重；ExportService 与 ReferenceFormatter 负责多格式导出与三种引用样式。

（4）模型层（model 包）：BibEntry 是中心数据结构——字段用 LinkedHashMap 保存以保证往返不丢字段；Author 把 BibTeX 的作者串解析成结构化对象；Collection 与 Tag 是分组与标签的行对象。

（5）数据层（db 包）：DbConfig 集中连接参数；DatabaseManager 提供探测、降级与事务模板；四个 DAO 分别对应条目（含关联表与自定义字段）、分组、标签与导入日志。

## 2.2 功能结构设计

系统的功能结构分为六个模块，如下图所示。

<<FIG:fig2-2_系统功能结构图.png|图 2-2  系统功能结构图>>

（1）文献导入模块：解析 .bib 文件（另支持批量导入目录与粘贴文本导入），解析过程中的非致命问题以告警列表返回，不中断导入。

（2）文献管理模块：条目的增删改查与字段校验，编辑采用「工作副本」策略，取消即丢弃。

（3）去重合并模块：全库扫描重复组，支持字段级合并、一键合并全部，相似度阈值三档可选。

（4）组织管理模块：多级分组、多标签、关联本地 PDF 与一键标记已读。

（5）检索导出模块：组合条件检索与多字段排序；引用格式化（GB/T 7714 / APA / IEEE）与 BibTeX / RIS / CSV 导出。

（6）统计分析模块：四个统计维度、手绘柱状图与占比明细。

## 2.3 类设计

### 2.3.1 类图

系统共 32 个类与接口（不含工具与自测类）。下图按包分行展示 20 个核心类及其协作关系。

<<FIG:fig2-3_系统类图.png|图 2-3  系统核心类图>>

### 2.3.2 类说明表

表 2-1  类说明表

| 类名 | 所属包 | 职责描述 |
| --- | --- | --- |
| Main | 默认包 | 程序入口：先装外观与字体，再探测数据库，最后在 EDT 上创建主窗口 |
| BibEntry | model | 中心数据结构：LinkedHashMap 保存全部字段（保证往返不丢），标签与分组 id 集合，标题归一化供去重比较 |
| Author | model | 结构化作者：支持「姓, 名」与「名 姓」两种写法、von 前缀、重音归一、名首字母缩写 |
| Collection | model | 分组行对象；buildTree 把扁平列表两趟装配成树，孤儿节点提升为顶层 |
| Tag | model | 标签行对象：#RRGGBB 颜色，非法颜色解析时退回灰色而不抛异常 |
| BibTeXParser | parser | 词法 + 递归下降解析器：括号配对扫描、顶层切分、@string 宏、告警收集 |
| BibTeXParseException | parser | 解析异常，携带出错行号，供界面提示「第 n 行附近」 |
| BibTeXWriter | parser | BibTeX 序列化：字段名 16 列对齐、纯数字不加括号、配对花括号保护 |
| CitationKeyGenerator | parser | 引用键生成：姓氏+年份+标题首个实词（跳过 26 个虚词），冲突追加 a/b/c 后缀 |
| SearchEngine | search | 内存检索引擎：多关键字与、范围/类型/年份过滤、多字段排序、归一化编辑距离相似度 |
| SearchCriteria | search | 检索条件值对象：关键字、范围、类型、年份区间、排序字段，界面与引擎靠它解耦 |
| InvertedIndex | search | 可选加速：中文 bigram + 英文整词的混合切词倒排索引，数据变化后失效回退线性扫描 |
| DuplicateFinder | search | 三级判据去重与字段级合并：DOI → 标题+年份 → 相似度阈值；主条目按信息完整度打分挑选 |
| ReferenceFormatter | export | GB/T 7714 / APA / IEEE 三种样式的参考列表格式化，清理花括号保护符与 LaTeX 命令 |
| ExportService | export | BibTeX / RIS / CSV / 参考列表四格式导出；CSV 写 UTF-8 BOM 并按 RFC 4180 转义 |
| RefLibrary | service | Model 门面：内存列表 + 数据库尽力同步 + 导入编排 + 变更广播（LibraryListener） |
| StatsCollector | service | 按年份（TreeMap 升序）/类型/标签/第一作者的纯计算统计 |
| DatabaseManager | db | 连接管理单例：启动探测、失败降级、withConnection / withTransaction 模板方法 |
| DbConfig | db | 连接参数集中地：主机、端口、账号与含时区/编码/批量改写参数的 JDBC URL |
| EntryDao | db | 条目 DAO：固定列 + 自定义字段双轨映射，插入/更新在三表事务中完成 |
| TagDao | db | 标签 DAO：ensureTag 先查后插保证同名同 id；按名称哈希稳定配色 |
| CollectionDao | db | 分组 DAO：一次全取内存建树；删除时先上提子分组再删自身（事务） |
| ImportLogDao | db | 导入日志 DAO：每次导入记录源文件、总数、新增数、合并数 |
| MainFrame | view | 主窗口：BorderLayout 五区布局、六菜单、四页签、全部事件分派与刷新编排 |

## 2.4 关键流程设计

系统的核心流程是「BibTeX 导入」：从读取文件到条目落库，贯穿解析器、去重器、DAO 与日志四层。其中解析器的内部流程如下图所示。

<<FIG:fig2-4_BibTeX解析流程图.png|图 2-4  BibTeX 解析流程图>>

流程说明：

（1）读取阶段把整个 .bib 文件按 UTF-8 读成一个字符串，之后的所有扫描都基于下标推进，不依赖正则表达式——因为字段值里可以再套花括号（`title = {A {B} C}`）、双引号串里可以出现逗号，这些都是上下文相关的结构；

（2）结构阶段跳过条目之间的空白与 % 注释，读到 @ 后用递归下降读出条目类型；@string / @comment / @preamble 不产生条目，@string 的宏登记进宏表；

（3）用括号配对扫描（matchBracket）从 { 出发找配对的 }，反斜杠转义的括号不计深度，花括号内部的引号不当字符串边界，正确切出整条条目的体；

（4）语法阶段把条目体按顶层逗号切成片段：第一个不含顶层 = 的片段是引用键，其余片段解析为「字段名 = 值」；值再按顶层 # 做宏拼接，花括号串、引号串、纯数字与宏名四种原子求值后拼接；

（5）字段写入 LinkedHashMap 保持原始顺序，最终构建 BibEntry；引用键为空的条目仍然导入，由上层按「作者+年份+标题首词」补全。

导入的整体编排由 RefLibrary.importBibFile 完成：解析 → 逐条补引用键 → 与库中条目做重复检测 → 重复的执行字段级合并并更新、不重复的收集后一次性事务写库 → 写入 tb_import_log 导入日志 → 广播变更刷新界面。解析条数、新增数、合并数以 ImportResult record 返回，弹窗向用户汇报。

# 3  数据设计

## 3.1 数据模型说明

系统使用 MySQL 存储文献数据，数据库名 refmanager，字符集 utf8mb4，引擎 InnoDB，共 7 张表。表间关系围绕「条目」这一中心展开：tb_entry 与 tb_collection、tb_tag 分别通过 tb_entry_collection、tb_entry_tag 两张关联表构成多对多；tb_collection 用 parent_id 自关联表达多级文件夹；tb_custom_field 以「键值对」承载 tb_entry 固定列之外的字段；tb_import_log 是独立的日志表，不设外键——日志属于「写了就很少读」的数据，即使关联条目被删除，历史记录依然完整。

这一模型有两个有意为之的设计。其一，「固定列 + 自定义字段」双轨制：tb_entry 只放会被 SQL 检索与排序的核心字段（标题、作者、年份、期刊、DOI 等 17 列），其余字段（含用户自造字段与 booktitle）进 tb_custom_field，加字段不需要改表结构；booktitle 特意不列入固定字段集合，它合并进 journal 列的同时以自定义字段保留一份，保证 @inproceedings 条目「导入→导出」往返后会议名不丢失。其二，全部关联表带 ON DELETE CASCADE，删除条目时标签、分组、自定义字段的关联行自动清理，不留孤儿数据；tb_collection 的 parent_id 外键则用 ON DELETE SET NULL，配合 DAO 的「子分组上提」策略避免误删子树。

表 3-1  数据表结构表

| 表名 | 字段 | 类型 | 说明 |
| --- | --- | --- | --- |
| tb_entry | id | BIGINT 自增主键 | 条目编号 |
| tb_entry | citation_key | VARCHAR(160) 唯一 | 引用键，如 vaswani2017attention |
| tb_entry | entry_type | VARCHAR(32) | 条目类型：article/book/inproceedings/... |
| tb_entry | title | VARCHAR(512) | 标题 |
| tb_entry | authors | VARCHAR(512) | 作者，多作者用 and 连接 |
| tb_entry | year | INT | 发表年份 |
| tb_entry | journal | VARCHAR(255) | 期刊名或会议名 |
| tb_entry | volume / number / pages | VARCHAR(32/32/64) | 卷、期、页码（形如 100--120） |
| tb_entry | doi / url | VARCHAR(160/512) | DOI 与链接 |
| tb_entry | abstract / note | TEXT | 摘要与阅读笔记 |
| tb_entry | file_path | VARCHAR(512) | 关联的本地 PDF 路径 |
| tb_entry | publisher / keywords | VARCHAR(255/512) | 出版社与关键词 |
| tb_entry | created_at | DATETIME | 入库时间（默认当前时间） |
| tb_collection | id / name | BIGINT / VARCHAR(128) | 主键与分组名 |
| tb_collection | parent_id | BIGINT，外键自关联 | 父分组 id，顶层为 NULL，删除置 NULL |
| tb_collection | sort_order | INT | 同级排序 |
| tb_entry_collection | entry_id, collection_id | BIGINT 联合主键 | 条目↔分组多对多，双外键级联删除 |
| tb_tag | id / name / color | BIGINT / VARCHAR(64) 唯一 / VARCHAR(16) | 标签、标签名与 #RRGGBB 颜色 |
| tb_entry_tag | entry_id, tag_id | BIGINT 联合主键 | 条目↔标签多对多，双外键级联删除 |
| tb_custom_field | id / entry_id | BIGINT / BIGINT 外键 | 自定义字段主键与所属条目 |
| tb_custom_field | field_name / field_value | VARCHAR(64) / TEXT | 字段名（小写）与字段值 |
| tb_import_log | id / source_file | BIGINT / VARCHAR(255) | 日志主键与源文件名 |
| tb_import_log | total / inserted / merged | INT | 解析总数、新增数、合并数 |
| tb_import_log | created_at | DATETIME | 导入时间 |

数据库访问的统一模式是：DAO 不自行管理连接，而是调用 DatabaseManager 的 withConnection(action, fallback)——连接不可用或执行异常时返回兜底值（空列表、false、-1），因此数据库故障永远不会中断界面流程。涉及多表写入的场景（保存条目要同时写 tb_entry、tb_entry_tag、tb_entry_collection 与 tb_custom_field）统一走 withTransaction：关闭自动提交，成功才 commit，异常则 rollback，把事务边界收口到一处。数据库落库后的验收自查结果为：tb_entry 10 行、tb_collection 4 行、tb_tag 11 行、tb_entry_tag 18 行、tb_entry_collection 13 行、tb_custom_field 5 行、tb_import_log 1 行，与内置示例库一一对应。

## 3.2 状态转换图

一条文献条目在其生命周期内经历「已导入—已编辑—已归组—待去重确认—已去重—已导出」的状态迁移：解析入库后进入已导入态；任何字段修改（编辑对话框或合并补字段）使其进入已编辑态；分配分组与标签后进入已归组态；切到重复条目页执行扫描后进入待去重确认态；确认合并（或保留主条目）后进入已去重态；最终按所需样式或格式导出。已归组的条目也可以跳过去重直接导出；对已编辑条目再次扫描会重新进入待去重确认态，保证新增的重复总能被发现。

<<FIG:fig3-1_条目状态转换图.png|图 3-1  条目状态转换图>>

<<PAGEBREAK>>
