# 4  系统实现

## 4.1 开发环境

表 4-1  开发环境表

| 类别 | 配置 |
| --- | --- |
| 操作系统 | Windows 10 / 11 |
| 开发语言 | Java 21（编译参数 `--release 21 -encoding UTF-8`，使用 record、文本块、switch 表达式） |
| 图形界面 | Java Swing + Java 2D（系统外观，微软雅黑中文字体） |
| 数据库 | MySQL 8.x（本机 8.4.10，端口 3306，库名 refmanager，utf8mb4） |
| 数据库驱动 | mysql-connector-java-8.0.21（随项目附带于 lib/，编译期反射加载、不参与编译） |
| 构建工具 | JDK 自带 javac / jar，build.bat 一键编译打包 |
| 版本管理 | 本地目录管理（未引入 Maven / Gradle） |

## 4.2 项目结构

```
文献管理助手/
├─ RefManager/src/
│  ├─ Main.java                  程序入口（EDT 启动、数据库探测）
│  ├─ model/                     BibEntry、Author、Collection、Tag
│  ├─ parser/                    BibTeXParser、BibTeXWriter、CitationKeyGenerator、BibTeXParseException
│  ├─ search/                    SearchEngine、SearchCriteria、InvertedIndex、DuplicateFinder
│  ├─ export/                    ExportService、ReferenceFormatter
│  ├─ service/                   RefLibrary、SampleLibrary、StatsCollector
│  ├─ db/                        DbConfig、DatabaseManager、EntryDao、CollectionDao、TagDao、ImportLogDao
│  └─ view/                      MainFrame、SearchPanel、EntryTablePanel、CollectionTreePanel、
│                                TagListPanel、StatsPanel、EntryEditDialog、UITheme
├─ lib/                          mysql-connector-java-8.0.21.jar
├─ sql/schema.sql                建库建表脚本（可重复执行，含示例数据与自查语句）
├─ sample/sample.bib             示例文献库
├─ tools/                        SelfTest（9 组 145 项断言）、ReportShot（截图）、make_diagrams.py（配图）
├─ docs/                         报告插图（images/）与课程知识点对照
├─ build.bat / run.bat / run_tests.bat
├─ manifest.txt
└─ generate_report.py            本报告的生成脚本
```

## 4.3 核心代码

### 4.3.1 BibTeX 解析器的顶层切分

解析器最核心的复用点是 splitTopLevel：切条目体的逗号、切值拼接的 #、找字段名的等号，全部建立在它之上。它逐字符推进，用括号深度 depth 排除花括号内部的分隔符，用 inQuote 排除引号串内部的分隔符——注意只有「不在花括号里」的引号才算字符串边界，花括号内部的引号只是普通字符，否则 abstract = {他说 "你好" 就走了} 里一个落单的引号就会让后面所有括号全部错位。转义处理只用 isEscapable 白名单识别 BibTeX 元字符，这样 file = {C:\Users\me\paper.pdf} 这类 Windows 路径里的反斜杠不会被误当成转义符而吃掉后面的字符。

<<CODE>>
private static List<String> splitTopLevel(String text, char delimiter) {
    List<String> parts = new ArrayList<>();
    if (text == null) {
        parts.add("");
        return parts;
    }
    int depth = 0;
    boolean inQuote = false;
    int last = 0;
    for (int i = 0; i < text.length(); i++) {
        char c = text.charAt(i);
        if (c == '\\' && isEscapable(peek(text, i + 1))) {
            i++;
            continue;
        }
        // 只有「不在花括号里」的引号才是字符串边界；花括号内部的引号是普通字符。
        if (depth == 0 && c == '"') {
            inQuote = !inQuote;
            continue;
        }
        if (inQuote) {
            continue;
        }
        if (c == '{' || c == '(') {
            depth++;
        } else if (c == '}' || c == ')') {
            if (depth > 0) {
                depth--;
            }
        } else if (c == delimiter && depth == 0) {
            parts.add(text.substring(last, i));
            last = i + 1;
        }
    }
    parts.add(text.substring(last));
    return parts;
}

private static boolean isEscapable(char c) {
    return c == '{' || c == '}' || c == '(' || c == ')' || c == '"'
            || c == '#' || c == '%' || c == '\\' || c == ',' || c == '&'
            || c == '_' || c == '$' || c == '~' || c == '^';
}

private String evaluateValue(String raw, int line) {
    if (raw == null || raw.isEmpty()) {
        return "";
    }
    StringBuilder sb = new StringBuilder();
    for (String piece : splitTopLevel(raw, '#')) {
        sb.append(evaluateAtom(piece.trim(), line));
    }
    return sb.toString().trim();
}
<</CODE>>

### 4.3.2 倒排索引的中英混合切词

线性检索在几千条时毫无压力，但用户把整个课题组的 .bib 全部导入（上万条）后，每次敲字符都全量遍历就慢了。InvertedIndex 把「词 → 条目下标」预先建好，检索时只在候选集里求交。中文没有空格分隔且课程设计禁止第三方分词库，因此采用搜索引擎里最经典的 n-gram 方案：中日韩字符按 bigram 切分（「深度学习」切成「深度」「度学」「学习」），英文按连续字母数字整词切分，一个循环同时覆盖中英混排。多个查询词取交集（AND 语义），与线性检索的语义严格一致；数据变化后调用 invalidate，索引为空时检索自动退回线性扫描，功能完全等价。

<<CODE>>
public void build(List<BibEntry> entries) {
    index.clear();
    snapshot.clear();
    if (entries == null) {
        return;
    }
    snapshot.addAll(entries);
    for (int i = 0; i < entries.size(); i++) {
        for (String token : tokenize(entries.get(i).searchableText())) {
            index.computeIfAbsent(token, k -> new HashSet<>()).add(i);
        }
    }
}

public List<BibEntry> candidates(String keyword) {
    if (keyword == null || keyword.isBlank() || index.isEmpty()) {
        return new ArrayList<>(snapshot);
    }
    Set<Integer> result = null;
    for (String token : tokenize(keyword.toLowerCase(Locale.ROOT))) {
        Set<Integer> hit = index.get(token);
        if (hit == null) {
            return new ArrayList<>();
        }
        if (result == null) {
            result = new HashSet<>(hit);
        } else {
            result.retainAll(hit);
        }
        if (result.isEmpty()) {
            return new ArrayList<>();
        }
    }
    List<BibEntry> entries = new ArrayList<>();
    if (result != null) {
        List<Integer> sorted = new ArrayList<>(result);
        sorted.sort(Integer::compareTo);
        for (int i : sorted) {
            if (i >= 0 && i < snapshot.size()) {
                entries.add(snapshot.get(i));
            }
        }
    }
    return entries;
}

public static Set<String> tokenize(String text) {
    Set<String> tokens = new HashSet<>();
    if (text == null || text.isEmpty()) {
        return tokens;
    }
    String lower = text.toLowerCase(Locale.ROOT);
    StringBuilder word = new StringBuilder();
    List<Character> cjk = new ArrayList<>();
    for (int i = 0; i < lower.length(); i++) {
        char c = lower.charAt(i);
        if (isCjk(c)) {
            cjk.add(c);
            if (word.length() > 0) {
                tokens.add(word.toString());
                word.setLength(0);
            }
        } else if (Character.isLetterOrDigit(c)) {
            if (!cjk.isEmpty()) {
                addBigrams(tokens, cjk);
                cjk.clear();
            }
            word.append(c);
        } else {
            if (word.length() > 0) {
                tokens.add(word.toString());
                word.setLength(0);
            }
            if (!cjk.isEmpty()) {
                addBigrams(tokens, cjk);
                cjk.clear();
            }
        }
    }
    if (word.length() > 0) {
        tokens.add(word.toString());
    }
    if (!cjk.isEmpty()) {
        addBigrams(tokens, cjk);
    }
    return tokens;
}
<</CODE>>

### 4.3.3 数据库事务写入

保存一条条目要写 tb_entry、tb_entry_tag、tb_entry_collection、tb_custom_field 四张表，必须同生共死，否则一旦中途失败就会出现「有标签没有条目」的脏数据。DatabaseManager 把事务边界收口到 withTransaction 模板方法里：关闭自动提交，成功才 commit，异常则 rollback 并返回兜底值；EntryDao.insert 在这个模板里完成主表插入、关联表写入与自定义字段落库，DAO 里不再出现任何事务样板代码。

<<CODE>>
public <T> T withTransaction(SqlFunction<T> action, T fallback) {
    if (!isAvailable()) {
        return fallback;
    }
    Connection connection = null;
    try {
        connection = openConnection();
        connection.setAutoCommit(false);
        T result = action.apply(connection);
        connection.commit();
        return result;
    } catch (SQLException e) {
        lastError = e.getMessage();
        System.out.println("[数据库] 事务失败已回滚：" + e.getMessage());
        if (connection != null) {
            try {
                connection.rollback();
            } catch (SQLException ignored) {
                // 回滚失败通常意味着连接已断开，无需进一步处理
            }
        }
        return fallback;
    } finally {
        if (connection != null) {
            try {
                connection.setAutoCommit(true);
                connection.close();
            } catch (SQLException ignored) {
                // 关闭失败不影响业务结果
            }
        }
    }
}

public long insert(BibEntry entry) {
    Long id = DatabaseManager.getInstance().withTransaction(connection -> {
        long newId = insertRow(connection, entry);
        entry.setId(newId);
        saveTags(connection, newId, entry.getTags());
        saveCollections(connection, newId, entry.getCollectionIds());
        saveCustomFields(connection, newId, entry);
        return newId;
    }, -1L);
    return id == null ? -1 : id;
}
<</CODE>>

## 4.4 编译与运行

### 4.4.1 编译步骤

```
1) 建库建表（可选，未建库则运行于内置示例数据模式）
   mysql -u root -p --default-character-set=utf8mb4 < sql/schema.sql
2) 双击 build.bat（或手工执行）
   javac --release 21 -encoding UTF-8 -cp "lib/*" -d RefManager/out/production/RefManager <全部源文件>
   jar --create --file 文献管理助手.jar --manifest manifest.txt -C RefManager/out/production/RefManager .
3) 双击 run.bat 启动程序
4) 双击 run_tests.bat 运行 9 组 145 项逻辑自测（不依赖界面）
```

### 4.4.2 运行效果

程序启动后主窗口分为「顶部标题与检索栏、左侧分组/标签选项卡、中央文献列表、底部状态栏」四个区域，状态栏实时显示当前显示条数与数据库连接状态。检索栏第二行的「快速排序」是时间升序/时间降序/标题升序三档互斥单选，与右侧的排序字段下拉联动。

<<FIG:fig4-1_主界面.png|图 4-1  系统主界面（文献列表页）>>

「统计分析」页按年份/类型/标签/第一作者四个维度绘制柱状图：drawLine 画坐标轴与网格线，fillRect 画柱体，drawString 标注数值，超长分类名通过 Graphics2D.rotate 旋转 35° 斜排；下方明细区给出每档的条数、占比与文本条形。

<<FIG:fig4-2_统计分析.png|图 4-2  统计分析页（按年份分布柱状图）>>

「重复条目」页扫描出内置示例库中故意构造的一对重复（zhang2020survey 与 zhang2020survey2），判重依据显示「DOI 相同」；工具栏上的「相似度阈值」是严格 0.98 / 标准 0.92 / 宽松 0.85 三档互斥单选，切换后立即重扫，用户可以马上看到不同口径下检出结果的差异。

<<FIG:fig4-3_重复条目.png|图 4-3  重复条目页（三级判据与阈值三档单选）>>

## 4.5 关键技术点

表 4-2  关键技术点表

| 技术点 | 所在位置 | 说明 |
| --- | --- | --- |
| 两阶段 BibTeX 解析 | parser/BibTeXParser | 结构阶段括号配对找边界、语法阶段顶层切分解内容，每个函数只关心一件事 |
| 顶层切分复用 | parser/BibTeXParser.splitTopLevel | 逗号、#、等号三种切分共用同一实现，括号深度 + 引号状态双排除 |
| LinkedHashMap 字段表 | model/BibEntry | 字段开放集合按原始顺序保存，「导入→导出」往返不丢任何字段 |
| 三级判据去重 | search/DuplicateFinder | DOI → 标题+年份 → 相似度，逐级兜底；主条目按字段完整度打分挑选 |
| 滚动数组编辑距离 | search/SearchEngine.similarity | 空间压到 O(min(m,n))，衡量「合并阈值」的基础 |
| 中文 bigram 倒排索引 | search/InvertedIndex | 无分词库条件下让中文子串检索走索引，失效后自动回退线性扫描 |
| 探测降级数据库 | db/DatabaseManager | withConnection + fallback 与 withTransaction 双模板，无数据库模式为正常路径 |
| 固定列 + 键值表双轨 | db/EntryDao | 核心字段进 tb_entry、开放字段进 tb_custom_field，加字段不改表 |
| 自定义 TableModel | view/EntryTablePanel | 表格行直接映射 BibEntry 对象，选中行经视图/模型行号换算后取值 |
| ButtonGroup 互斥单选 | view/SearchPanel、MainFrame | 快速排序与去重阈值两处三档单选，切换即生效并立即重扫 |
| Graphics 手绘柱状图 | view/StatsPanel | drawLine 坐标轴、fillRect 柱体、drawString 数值、rotate 斜排标签 |
| 变更广播解耦视图 | service/RefLibrary | 单一数据源 + LibraryListener，面板之间永不直接通信 |

<<PAGEBREAK>>
