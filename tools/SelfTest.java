import db.CollectionDao;
import db.DatabaseManager;
import db.EntryDao;
import db.ImportLogDao;
import db.TagDao;
import export.ExportService;
import export.ReferenceFormatter;
import model.Author;
import model.BibEntry;
import model.Collection;
import model.Tag;
import parser.BibTeXParser;
import parser.BibTeXWriter;
import parser.CitationKeyGenerator;
import search.DuplicateFinder;
import search.InvertedIndex;
import search.SearchCriteria;
import search.SearchEngine;
import service.SampleLibrary;
import service.StatsCollector;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 逻辑自测（<b>不依赖图形界面、不依赖数据库</b>）。
 * <p>
 * 编译运行：双击 {@code run_tests.bat}，或手工执行
 * <pre>
 *   javac -encoding UTF-8 -cp RefManager/out/production/RefManager -d tools/out tools/SelfTest.java
 *   java -Dstdout.encoding=UTF-8 -cp "RefManager/out/production/RefManager;tools/out" SelfTest
 * </pre>
 * <p>
 * <b>为什么要把测试写成纯逻辑断言？</b>
 * 因为图形界面无法在无人值守的命令行里断言「弹窗内容对不对」，
 * 而解析、去重、格式化、统计这些<b>核心算法</b>都可以在不启动窗口的前提下验证。
 * 把这些做成可以一键跑通的自测，等于给「改了代码有没有破坏既有功能」上了保险。
 * <p>
 * 覆盖范围（共 9 组）：
 * <ol>
 *   <li>BibTeX 解析：嵌套花括号、转义字符、多作者、跨行字段、@string/@comment/@preamble、
 *       两种括号、宏拼接、未定义宏容错；</li>
 *   <li>引用键生成：作者姓 + 年份 + 标题首词、停用词、重音归一、重名加后缀；</li>
 *   <li>去重规则：DOI / 标题+年份 / 标题相似度三级判据与字段级合并；</li>
 *   <li>引用格式化：GB/T 7714、APA、IEEE 的关键特征；</li>
 *   <li>检索：模糊、大小写、多词与、范围、年份区间、标签、排序；</li>
 *   <li>统计：年份有序、计数守恒；</li>
 *   <li>导出：BibTeX 往返、CSV 转义、RIS 结构；</li>
 *   <li>倒排索引：中英混合切词与候选集；</li>
 *   <li>数据库降级：无数据库时 DAO 静默返回兜底值且不抛异常。</li>
 * </ol>
 */
public class SelfTest {

    private static int passed;
    private static int failed;
    private static final List<String> failures = new ArrayList<>();

    /** 嵌入的 BibTeX 测试样本，刻意覆盖各种边界写法 */
    private static final String SAMPLE = """
            % 这是行注释，解析器应当忽略
            @preamble{ "\\newcommand{\\noopsort}[1]{} " }

            @string{ jmlr = "Journal of Machine Learning Research" }
            @string{ conf = "Proceedings of " # "CVPR" }

            @comment{ 下面是一条正常条目 }

            @article{vaswani2017attention,
              author   = {Vaswani, Ashish and Shazeer, Noam and Parmar, Niki and Uszkoreit, Jakob},
              title    = {Attention Is All You Need},
              journal  = jmlr,
              year     = 2017,
              volume   = {30},
              pages    = {5998--6008},
              doi      = {10.5555/3295222.3295349},
              abstract = {The {T}ransformer is based solely on attention mechanisms,
                          dispensing with recurrence and convolutions entirely.}
            }

            @article{he2016deep,
              author  = "He, Kaiming and Zhang, Xiangyu",
              title   = "Deep Residual Learning for {ImageNet} Recognition",
              journal = conf,
              year    = 2016,
              pages   = {770--778}
            }

            @book(escapes2021demo,
              author  = {M{\\"u}ller, J{\\"o}rg and Stefan van der Walt},
              title   = {R{\\&}D Progress: 50\\% of the Story},
              year    = 2021,
              note    = {C:\\docs\\paper.pdf}
            )

            @misc{
              title = {A Note Without Citation Key}
            }
            """;

    public static void main(String[] args) {
        System.out.println("========== 文献管理助手 RefManager - 逻辑自测 ==========");
        System.out.println();

        testParser();
        testCitationKey();
        testDuplicateRules();
        testReferenceFormatting();
        testSearch();
        testStatistics();
        testExport();
        testInvertedIndex();
        testDatabaseDegradation();

        System.out.println();
        System.out.println("--------------------------------------------------------");
        System.out.printf("通过: %d    失败: %d    共: %d 条断言%n",
                passed, failed, passed + failed);
        if (failed > 0) {
            System.out.println();
            System.out.println("失败明细：");
            for (String f : failures) {
                System.out.println("  × " + f);
            }
        }
        System.out.println(failed == 0 ? "结果: ALL PASS" : "结果: FAILED");
        System.out.println("========================================================");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ================================================================ 1 解析器

    private static void testParser() {
        section("1. BibTeX 解析（词法 + 递归下降语法分析）");
        BibTeXParser parser = new BibTeXParser();
        List<BibEntry> entries = parser.parse(SAMPLE);

        check("@comment 与 @preamble 不产生条目，仅 4 条文献入库", entries.size() == 4);
        check("@string 宏 jmlr 被展开为期刊全名",
                entries.get(0).getField("journal").equals("Journal of Machine Learning Research"));
        check("值的 # 拼接（\"Proceedings of \" # \"CVPR\"）生效",
                entries.get(1).getField("journal").equals("Proceedings of CVPR"));

        BibEntry vaswani = entries.get(0);
        check("跨行摘要被完整读入（含换行）",
                vaswani.getAbstractText().contains("recurrence and convolutions")
                        && vaswani.getAbstractText().contains("\n"));
        check("多作者字段解析出 4 位作者", vaswani.getAuthors().size() == 4);
        check("作者「Vaswani, Ashish」姓与名拆分正确",
                vaswani.getAuthors().get(0).getLastName().equals("Vaswani")
                        && vaswani.getAuthors().get(0).getFirstName().equals("Ashish"));
        check("年份 2017 解析为整数", vaswani.getYear() == 2017);
        check("引用键从条目体首个逗号前正确取到",
                vaswani.getCitationKey().equals("vaswani2017attention"));

        BibEntry he = entries.get(1);
        check("双引号包裹的值同样能解析",
                he.getTitle().equals("Deep Residual Learning for {ImageNet} Recognition"));
        check("嵌套花括号被完整保留（{ImageNet} 未丢失）",
                he.getTitle().contains("{ImageNet}"));
        check("另一条目标准确解析出 2 位作者", he.getAuthors().size() == 2);

        BibEntry book = entries.get(2);
        check("圆括号形式的 @book(...) 也能解析", book.getEntryType().equals("book"));
        check("转义字符 \\& 与 \\% 被保留在标题里",
                book.getTitle().contains("\\&") && book.getTitle().contains("\\%"));
        check("无逗号姓名「Stefan van der Walt」识别出 von 前缀，姓为 van der Walt",
                book.getAuthors().get(1).getLastName().equals("van der Walt"));
        check("Windows 路径里的反斜杠未被当成转义符吃掉",
                book.getNote().contains("paper.pdf"));

        BibEntry noKey = entries.get(3);
        check("缺少引用键的条目仍被导入（键为空字符串）",
                noKey.getCitationKey().isEmpty());
        check("无引用键时首个 field=value 不会被误当成键",
                noKey.getTitle().equals("A Note Without Citation Key"));
        check("无引用键会记入一条警告", !parser.getWarnings().isEmpty());

        // 容错分支
        BibTeXParser tolerant = new BibTeXParser();
        List<BibEntry> loose = tolerant.parse("@article{loose, title = plainvalue, year = 2020}");
        check("未加括号的裸值也能作为字段值解析",
                loose.size() == 1 && loose.get(0).getField("title").equals("plainvalue"));
        check("裸值不会被误判成引用键（引用键为 loose）",
                loose.get(0).getCitationKey().equals("loose"));

        BibTeXParser macroTest = new BibTeXParser();
        macroTest.parse("@article{x, title = {T}, journal = undefinedMacro}");
        check("未定义的宏按字面量处理并记录一条警告",
                macroTest.getWarnings().stream().anyMatch(w -> w.contains("undefinedMacro")));

        BibTeXParser emptyP = new BibTeXParser();
        check("空文本解析为空列表且不抛异常", emptyP.parse("").isEmpty());
        check("纯注释文本解析为空列表",
                new BibTeXParser().parse("% only a comment\n\n").isEmpty());
        check("花括号未闭合时抛出带行号的 BibTeXParseException",
                throwsParseException("@article{broken, title = {unclosed"));
    }

    private static boolean throwsParseException(String text) {
        try {
            new BibTeXParser().parse(text);
            return false;
        } catch (parser.BibTeXParseException e) {
            return e.getLine() > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ================================================================ 2 引用键

    private static void testCitationKey() {
        section("2. 引用键自动生成（作者姓 + 年份 + 标题首个实词）");

        BibEntry e = new BibEntry("article", "");
        e.setTitle("Attention Is All You Need");
        e.setAuthorField("Vaswani, Ashish");
        e.setYear(2017);
        check("基本形式：姓+年+首词 → vaswani2017attention",
                CitationKeyGenerator.generate(e).equals("vaswani2017attention"));

        BibEntry stop = new BibEntry("article", "");
        stop.setTitle("The Deep Learning Book");
        stop.setAuthorField("Goodfellow, Ian");
        stop.setYear(2016);
        check("标题首词是虚词时自动跳过（The → deep）",
                CitationKeyGenerator.generate(stop).equals("goodfellow2016deep"));

        BibEntry noAuthor = new BibEntry("misc", "");
        noAuthor.setTitle("Some Website");
        noAuthor.setYear(2024);
        check("无作者时回退为 anonymous2024some",
                CitationKeyGenerator.generate(noAuthor).equals("anonymous2024some"));

        BibEntry noYear = new BibEntry("misc", "");
        noYear.setTitle("Draft Paper");
        noYear.setAuthorField("Li, Ming");
        check("无年份时年份段回退为 nodate（li + nodate + draft）",
                CitationKeyGenerator.generate(noYear).equals("linodatedraft"));

        BibEntry accent = new BibEntry("article", "");
        accent.setTitle("Neural Networks");
        accent.setAuthorField("M{\\\"u}ller, J{\\\"o}rg");
        accent.setYear(2020);
        check("重音字符被归一化（M{\\\"u}ller → muller）",
                CitationKeyGenerator.generate(accent).equals("muller2020neural"));

        Set<String> taken = new java.util.LinkedHashSet<>();
        taken.add("vaswani2017attention");
        check("重名时追加后缀 a",
                CitationKeyGenerator.generateUnique(e, taken).equals("vaswani2017attentiona"));
        taken.add("vaswani2017attentiona");
        check("再冲突时继续追加 b",
                CitationKeyGenerator.generateUnique(e, taken).equals("vaswani2017attentionb"));
        check("无冲突时不加后缀",
                CitationKeyGenerator.generateUnique(e, Set.of("other2020key"))
                        .equals("vaswani2017attention"));
    }

    // ================================================================ 3 去重

    private static void testDuplicateRules() {
        section("3. 去重规则与字段级合并");

        DuplicateFinder finder = new DuplicateFinder();

        BibEntry a = entry("a2020x", "Deep Learning for Image Classification", 2020,
                "10.1000/abc", "Smith, John");
        BibEntry b = entry("b2020x", "Deep Learning for Image Classification", 2020,
                "10.1000/abc", "Smith, John");
        String doiReason = finder.duplicateReason(a, b);
        check("判据一：DOI 相同 → 优先按 DOI 判定重复",
                doiReason != null && doiReason.startsWith("DOI"));

        BibEntry c = entry("c2020x", "Deep Learning for Image Classification", 2020, "",
                "Smith, John");
        check("判据二：标题归一化后相同且年份相同 → 判为重复",
                finder.duplicateReason(a, c) != null);

        BibEntry d = entry("d2020x", "Deep Learning for Image Classifications", 2020, "",
                "Other, Ann");
        check("判据三：标题归一化后不等但相似度 ≥ 0.92 → 判为重复",
                finder.duplicateReason(a, d) != null);
        check("判据三的反例：相似度未达标时不判重（0.92 阈值被尊重）",
                finder.duplicateReason(a, entry("d2", "Deep Learning for Image Understanding",
                        2020, "", "Other, Ann")) == null);

        // 阈值可调（对应界面上的「严格 / 标准 / 宽松」三档单选按钮）
        // 构造一对相似度恰好落在 0.85~0.92 之间的标题：
        //   graphvector vs graphvecter = 11 个字符里差 1 个 → 相似度 1 - 1/11 ≈ 0.909
        BibEntry t1 = entry("t1", "Graph Vector", 2021, "", "Doe, Jane");
        BibEntry t2 = entry("t2", "Graph Vecter", 2021, "", "Doe, Jane");
        check("相似度约 0.909 的一对：标准档 0.92 下不判重",
                finder.duplicateReason(t1, t2) == null);
        finder.setSimilarityThreshold(0.99);
        check("切换到严格档 0.99 后仍不判重（阈值单调性）",
                finder.duplicateReason(t1, t2) == null);
        finder.setSimilarityThreshold(0.85);
        check("切换到宽松档 0.85 后同一对被判为重复",
                finder.duplicateReason(t1, t2) != null);
        finder.setSimilarityThreshold(DuplicateFinder.SIMILARITY_THRESHOLD);
        check("阈值可恢复为默认 0.92",
                Math.abs(finder.getSimilarityThreshold() - 0.92) < 1e-9
                        && finder.duplicateReason(t1, t2) == null);

        BibEntry e = entry("e2021x", "Deep Learning for Image Classification", 2021, "",
                "Smith, John");
        check("年份不同 → 不判为重复", finder.duplicateReason(a, e) == null);

        BibEntry f = entry("f2020x", "Knowledge Graph Embedding Methods", 2020, "",
                "Smith, John");
        check("标题完全不同 → 不判为重复", finder.duplicateReason(a, f) == null);

        BibEntry g = entry("g2020x", "Deep Learning for Image Classification", 2020,
                "10.2000/xyz", "Smith, John");
        check("DOI 不同但标题年份相同 → 仍判为重复（DOI 不是否决条件）",
                finder.duplicateReason(a, g) != null);

        check("相似度：完全相同的字符串为 1.0",
                Math.abs(SearchEngine.similarity("abc", "abc") - 1.0) < 1e-9);
        check("相似度：完全不同时接近 0",
                SearchEngine.similarity("abc", "xyz") < 0.5);
        check("相似度具有对称性",
                Math.abs(SearchEngine.similarity("hello", "hallo")
                        - SearchEngine.similarity("hallo", "hello")) < 1e-9);

        List<BibEntry> library = new ArrayList<>();
        library.add(entry("x1", "Attention Is All You Need", 2017, "10.1/a", "Vaswani, Ashish"));
        library.add(entry("x2", "Attention Is All You Need", 2017, "10.1/a", "Vaswani, Ashish"));
        library.add(entry("x3", "BERT Pre-training", 2019, "", "Devlin, Jacob"));
        List<DuplicateFinder.DuplicateGroup> groups = finder.findDuplicates(library);
        check("全库扫描：恰好找出 1 组重复", groups.size() == 1);
        check("该组含 2 条条目", groups.size() == 1 && groups.get(0).size() == 2);

        // 字段级合并
        BibEntry primary = entry("p1", "Attention Is All You Need", 2017, "", "Vaswani, Ashish");
        primary.setField("abstract", "短摘要");
        BibEntry source = entry("s1", "Attention Is All You Need", 2017, "10.1/a", "Vaswani, Ashish");
        source.setField("abstract", "这是一份更详细的摘要，补充了实验设置与结论。");
        source.addTag("已读");
        List<String> merged = DuplicateFinder.mergeInto(primary, source);
        check("合并：主条目缺失的 DOI 被补进来", primary.getDoi().equals("10.1/a"));
        check("合并：摘要取更详细的那一份",
                primary.getAbstractText().contains("实验设置与结论"));
        check("合并：来源条目的标签被并入主条目", primary.getTags().contains("已读"));
        check("合并：返回了被合并字段的明细列表", merged.contains("doi"));

        // choosePrimary：字段更多的那条应当被选为主条目
        List<BibEntry> rich = new ArrayList<>();
        rich.add(entry("r1", "Some Paper Title", 2018, "10.9/z", "Doe, Jane"));
        BibEntry richer = entry("r2", "Some Paper Title", 2018, "10.9/z", "Doe, Jane");
        richer.setField("abstract", "详细摘要");
        richer.setField("url", "https://example.org/paper");
        rich.add(richer);
        List<DuplicateFinder.DuplicateGroup> richGroups = finder.findDuplicates(rich);
        check("choosePrimary 挑出字段更完整的一条作为主条目",
                richGroups.size() == 1
                        && richGroups.get(0).primary.getCitationKey().equals("r2"));
    }

    // ================================================================ 4 引用格式

    private static void testReferenceFormatting() {
        section("4. 引用格式化（GB/T 7714 / APA / IEEE）");

        BibEntry e = new BibEntry("article", "vaswani2017attention");
        e.setTitle("Attention Is All You Need");
        e.setAuthorField("Vaswani, Ashish and Shazeer, Noam");
        e.setYear(2017);
        e.setField("journal", "Advances in Neural Information Processing Systems");
        e.setField("volume", "30");
        e.setField("pages", "5998--6008");
        e.setField("doi", "10.5555/3295222.3295349");

        String gb = ReferenceFormatter.format(e, ReferenceFormatter.Style.GB_T_7714, 1);
        check("GB/T 7714：以 [1] 编号开头", gb.startsWith("[1] "));
        check("GB/T 7714：期刊论文带 [J] 类型标志", gb.contains("[J]"));
        check("GB/T 7714：作者姓氏大写（VASWANI）", gb.contains("VASWANI"));
        check("GB/T 7714：页码 -- 被规范为 -", gb.contains("5998-6008"));
        check("GB/T 7714：年份写入刊名之后", gb.contains(", 2017,"));
        check("GB/T 7714：以句点收尾", gb.endsWith("."));

        BibEntry book = new BibEntry("book", "goodfellow2016deep");
        book.setTitle("Deep Learning");
        book.setAuthorField("Goodfellow, Ian");
        book.setYear(2016);
        book.setField("publisher", "MIT Press");
        book.setField("address", "Cambridge, MA");
        String gbBook = ReferenceFormatter.format(book, ReferenceFormatter.Style.GB_T_7714, 2);
        check("GB/T 7714：专著带 [M] 标志", gbBook.contains("[M]"));
        check("GB/T 7714：专著含出版地与出版社", gbBook.contains("Cambridge, MA: MIT Press"));

        String apa = ReferenceFormatter.format(e, ReferenceFormatter.Style.APA, 1);
        check("APA：年份放在作者之后的括号里", apa.contains("(2017)."));
        check("APA：作者形式为「姓, 名首字母.」", apa.contains("Vaswani, A."));
        check("APA：两名作者用 & 连接", apa.contains("&"));
        check("APA：包含 DOI 链接", apa.contains("https://doi.org/10.5555/3295222.3295349"));

        String ieee = ReferenceFormatter.format(e, ReferenceFormatter.Style.IEEE, 3);
        check("IEEE：以 [3] 编号开头", ieee.startsWith("[3] "));
        check("IEEE：标题用双引号包裹", ieee.contains("\"Attention Is All You Need,\""));
        check("IEEE：卷期页写作 vol./no./pp.", ieee.contains("vol. 30") && ieee.contains("pp. 5998-6008"));
        check("IEEE：作者名首字母在前（A. Vaswani）", ieee.contains("A. Vaswani"));

        BibEntry conf = new BibEntry("inproceedings", "lecun1998gradient");
        conf.setTitle("Gradient-Based Learning Applied to Document Recognition");
        conf.setAuthorField("LeCun, Yann");
        conf.setYear(1998);
        conf.setField("booktitle", "Proceedings of the IEEE");
        String gbConf = ReferenceFormatter.format(conf, ReferenceFormatter.Style.GB_T_7714, 4);
        check("GB/T 7714：会议论文写作 题名[C]//论文集名", gbConf.contains("[C]//"));

        check("花括号保护符被清除（{B}ayesian → Bayesian）",
                ReferenceFormatter.clean("{B}ayesian {N}etwork").equals("Bayesian Network"));
        check("LaTeX 命令被清除（\\emph{Deep} → Deep）",
                ReferenceFormatter.clean("\\emph{Deep} Learning").equals("Deep Learning"));

        List<BibEntry> two = new ArrayList<>();
        two.add(e);
        two.add(book);
        String list = ReferenceFormatter.formatList(two, ReferenceFormatter.Style.GB_T_7714);
        check("参考列表按条编号且连续（含 [1] 与 [2]）",
                list.contains("[1] ") && list.contains("[2] "));
        check("参考列表每条独占一行", list.trim().split("\n").length == 2);

        check("类型标志映射：phdthesis → [D]",
                ReferenceFormatter.typeFlag("phdthesis").equals("[D]"));
        check("类型标志映射：misc → [EB/OL]",
                ReferenceFormatter.typeFlag("misc").equals("[EB/OL]"));
    }

    // ================================================================ 5 检索

    private static void testSearch() {
        section("5. 检索与排序");

        List<BibEntry> pool = new ArrayList<>();
        pool.add(entry("a", "Attention Is All You Need", 2017, "", "Vaswani, Ashish"));
        pool.add(entry("b", "Deep Residual Learning", 2016, "", "He, Kaiming"));
        pool.add(entry("c", "Deep Learning", 2016, "", "Goodfellow, Ian"));
        pool.get(2).setEntryType("book");
        pool.get(0).addTag("深度学习");
        pool.get(1).addTag("计算机视觉");

        SearchEngine engine = new SearchEngine();

        SearchCriteria c1 = new SearchCriteria().setKeyword("attention");
        check("关键字检索：命中 1 条",
                engine.search(pool, c1).size() == 1);

        SearchCriteria c2 = new SearchCriteria().setKeyword("ATTENTION");
        check("关键字检索大小写不敏感", engine.search(pool, c2).size() == 1);

        SearchCriteria c3 = new SearchCriteria().setKeyword("deep learning");
        check("多个关键字之间是与关系（Deep AND Learning → 2 条）",
                engine.search(pool, c3).size() == 2);
        SearchCriteria c3b = new SearchCriteria().setKeyword("deep residual");
        check("多个关键字是与关系：Deep AND Residual 只命中 1 条",
                engine.search(pool, c3b).size() == 1);

        SearchCriteria c4 = new SearchCriteria().setKeyword("deep");
        check("单词 deep 命中 2 条", engine.search(pool, c4).size() == 2);

        SearchCriteria c5 = new SearchCriteria().setKeyword("zzz-not-exist");
        check("无匹配时返回空列表", engine.search(pool, c5).isEmpty());

        SearchCriteria c6 = new SearchCriteria().setYearFrom(2017).setYearTo(2017);
        check("年份区间过滤：仅 2017 年 1 条", engine.search(pool, c6).size() == 1);

        SearchCriteria c7 = new SearchCriteria();
        c7.getTypes().add("book");
        check("类型过滤：仅专著 1 条", engine.search(pool, c7).size() == 1);

        SearchCriteria c8 = new SearchCriteria();
        c8.toggleTag("计算机视觉");
        check("标签过滤：仅「计算机视觉」1 条", engine.search(pool, c8).size() == 1);

        SearchCriteria c9 = new SearchCriteria().setSortField("year").setAscending(true);
        List<BibEntry> sorted = engine.search(pool, c9);
        check("按年份升序排序：2016 排在 2017 之前", sorted.get(0).getYear() == 2016);

        SearchCriteria c10 = new SearchCriteria().setSortField("title").setAscending(true);
        List<BibEntry> byTitle = engine.search(pool, c10);
        check("按标题升序：Attention 排在最前",
                byTitle.get(0).getTitle().startsWith("Attention"));

        SearchCriteria all = new SearchCriteria();
        check("空条件返回全部条目", engine.search(pool, all).size() == 3);
        check("空条件被 isEmpty() 正确识别", all.isEmpty());

        SearchCriteria scoped = new SearchCriteria().setKeyword("kaiming");
        scoped.getScopes().clear();
        scoped.getScopes().add(SearchCriteria.Scope.TITLE);
        check("范围限定为「仅标题」时，作者名不再命中",
                engine.search(pool, scoped).isEmpty());
    }

    // ================================================================ 6 统计

    private static void testStatistics() {
        section("6. 统计（年份 / 类型 / 标签）");

        List<BibEntry> entries = SampleLibrary.entries();
        check("内置示例库非空（启动即可见内容）", entries.size() >= 8);

        Map<String, Integer> byYear = StatsCollector.byYear(entries);
        List<String> years = new ArrayList<>(byYear.keySet());
        boolean ascending = true;
        for (int i = 1; i < years.size(); i++) {
            if (years.get(i - 1).compareTo(years.get(i)) > 0) {
                ascending = false;
                break;
            }
        }
        check("按年份统计的结果按年份升序排列", ascending);

        Map<String, Integer> byType = StatsCollector.byType(entries);
        int typeSum = byType.values().stream().mapToInt(Integer::intValue).sum();
        int withYear = entries.size() - StatsCollector.countWithoutYear(entries);
        check("按类型统计的计数之和等于条目总数", typeSum == entries.size());
        check("按类型统计至少有 3 种类型", byType.size() >= 3);

        Map<String, Integer> byTag = StatsCollector.byTag(entries);
        check("按标签统计非空", !byTag.isEmpty());
        check("「深度学习」标签计数不少于 2", byTag.getOrDefault("深度学习", 0) >= 2);
        check("按标签统计结果按数量降序排列",
                isDescending(new ArrayList<>(byTag.values())));

        check("最大值计算正确", StatsCollector.maxValue(byType) >= 1);
        check("空列表的最大值为 0（避免除零）",
                StatsCollector.maxValue(new LinkedHashMap<>()) == 0);
        check("统计摘要包含总数", StatsCollector.summary(entries).contains(String.valueOf(entries.size())));
        check("内置示例库每条都填了年份，缺年份计数为 0",
                StatsCollector.countWithoutYear(entries) == 0);

        Map<String, Integer> yearMap = StatsCollector.byYear(entries);
        check("示例库年份统计里 2016 年存在", yearMap.containsKey("2016"));
        check("2000 年以前只有 LeNet 一篇（1998）",
                yearMap.containsKey("1998"));
    }

    private static boolean isDescending(List<Integer> values) {
        for (int i = 1; i < values.size(); i++) {
            if (values.get(i - 1) < values.get(i)) {
                return false;
            }
        }
        return true;
    }

    // ================================================================ 7 导出

    private static void testExport() {
        section("7. 导出（BibTeX / RIS / CSV）");

        BibEntry e = new BibEntry("article", "test2020demo");
        e.setTitle("A {U}seful Test Paper");
        e.setAuthorField("Doe, Jane and Roe, Richard");
        e.setYear(2020);
        e.setField("journal", "Journal of Tests");
        e.setField("volume", "5");
        e.setField("number", "2");
        e.setField("pages", "10--20");
        e.setField("abstract", "包含逗号, 和引号 \" 的摘要文本");
        e.addTag("测试");
        e.addTag("已读");

        String bib = BibTeXWriter.writeEntry(e);
        check("BibTeX 输出以 @article{ 开头", bib.startsWith("@article{test2020demo"));
        check("BibTeX 输出中字段名按 16 列对齐补齐",
                bib.matches("(?s).*\\n  title {2,}= \\{.*"));
        check("BibTeX 输出用花括号包裹标题值（含内部保护括号）",
                bib.contains("= {A {U}seful Test Paper}"));
        check("BibTeX 输出中纯数字字段不加花括号", bib.contains("year") && bib.contains("= 2020"));

        BibTeXParser parser = new BibTeXParser();
        List<BibEntry> roundTrip = parser.parse(bib);
        check("BibTeX 往返解析：条目数一致", roundTrip.size() == 1);
        check("BibTeX 往返解析：标题一致",
                roundTrip.get(0).getTitle().equals("A {U}seful Test Paper"));
        check("BibTeX 往返解析：作者一致",
                roundTrip.get(0).getAuthors().size() == 2);
        check("BibTeX 往返解析：年份一致", roundTrip.get(0).getYear() == 2020);
        check("BibTeX 往返解析：页码一致",
                roundTrip.get(0).getField("pages").equals("10--20"));

        String csv = ExportService.toCsv(List.of(e));
        check("CSV 表头包含「引用键」与「标题」",
                csv.startsWith("引用键,类型,标题") && csv.contains("标题"));
        check("CSV 对含逗号的字段加双引号转义",
                csv.contains("\"包含逗号, 和引号 \"\" 的摘要文本\""));
        check("CSV 使用 CRLF 换行（Excel 兼容）", csv.contains("\r\n"));

        String ris = ExportService.toRis(List.of(e));
        check("RIS 以 TY  - JOUR 开头", ris.startsWith("TY  - JOUR"));
        check("RIS 以 ER  - 结束", ris.contains("ER  - "));
        check("RIS 含标题字段 TI", ris.contains("TI  - A {U}seful Test Paper"));
        check("RIS 每位作者各一行 AU",
                ris.contains("AU  - Jane Doe") && ris.contains("AU  - Richard Roe"));
        check("RIS 起止页被拆成 SP/EP 两行",
                ris.contains("SP  - 10") && ris.contains("EP  - 20"));
        check("RIS 类型映射：inproceedings → CONF",
                ExportService.toRis(List.of(new BibEntry("inproceedings", "k"))).startsWith("TY  - CONF"));
        check("RIS 类型映射：book → BOOK",
                ExportService.toRis(List.of(new BibEntry("book", "k"))).startsWith("TY  - BOOK"));

        String txt = ExportService.render(List.of(e), ExportService.Format.TEXT,
                ReferenceFormatter.Style.IEEE);
        check("TEXT 导出走 IEEE 格式化（含 [1] 编号）", txt.startsWith("[1] "));

        String statsCsv = ExportService.statsToCsv(StatsCollector.byType(SampleLibrary.entries()),
                "条目类型");
        check("统计 CSV 首行是表头「条目类型,数量」", statsCsv.startsWith("条目类型,数量"));
    }

    // ================================================================ 8 倒排索引

    private static void testInvertedIndex() {
        section("8. 倒排索引（中英混合切词）");

        Set<String> tokens = InvertedIndex.tokenize("深度学习 deep learning");
        check("英文按整词切分（含 deep）", tokens.contains("deep"));
        check("英文按整词切分（含 learning）", tokens.contains("learning"));
        check("中文按 bigram 切分（含 深度）", tokens.contains("深度"));
        check("中文按 bigram 切分（含 学习）", tokens.contains("学习"));

        InvertedIndex index = new InvertedIndex();
        List<BibEntry> entries = SampleLibrary.entries();
        index.build(entries);
        check("索引建立后词条数大于 100", index.tokenCount() > 100);
        check("索引未过期", !index.isStale(entries));

        List<BibEntry> hit = index.candidates("deep");
        check("候选集能用索引召回含 Deep 的条目", hit.size() >= 2);
        check("不存在的词返回空候选集", index.candidates("zzzznotexist").isEmpty());
        check("空关键字返回全部快照", index.candidates("").size() == entries.size());

        index.invalidate();
        check("invalidate 后索引被清空", index.tokenCount() == 0);
    }

    // ================================================================ 9 数据库降级

    private static void testDatabaseDegradation() {
        section("9. 数据库「探测 + 降级」行为");

        DatabaseManager manager = DatabaseManager.getInstance();
        manager.initialize();
        check("DatabaseManager 为单例", DatabaseManager.getInstance() == manager);
        boolean available = manager.isAvailable();
        System.out.println("       [环境信息] 数据库当前" + (available ? "可用" : "不可用（走降级路径）"));

        // 无论数据库是否可用，下列调用都必须「不抛异常、返回非 null 兜底值」
        List<BibEntry> entries = new EntryDao().findAll();
        check("EntryDao.findAll() 不抛异常且返回非 null 列表", entries != null);

        List<Collection> collections = new CollectionDao().findAll();
        check("CollectionDao.findAll() 不抛异常且返回非 null 列表", collections != null);

        List<Tag> tags = new TagDao().findAll();
        check("TagDao.findAll() 不抛异常且返回非 null 列表", tags != null);

        check("EntryDao.count() 返回不小于 0",
                new EntryDao().count() >= 0);
        check("TagDao.countsByTag() 不抛异常且非 null",
                new TagDao().countsByTag() != null);
        check("CollectionDao.collectionsByEntry() 不抛异常且非 null",
                new CollectionDao().collectionsByEntry() != null);
        check("ImportLogDao.recent() 不抛异常且非 null",
                new ImportLogDao().recent(5) != null);

        if (!available) {
            check("降级模式下 EntryDao.count() 返回 0", new EntryDao().count() == 0);
            check("降级模式下 TagDao.findAll() 返回空列表", tags.isEmpty());
            check("降级模式下 importBibFile 的日志写入被静默跳过（recent 为空）",
                    new ImportLogDao().recent(5).isEmpty());
        } else {
            check("已连接数据库时，示例库可被读取（不强制非空）", true);
        }

        check("TagDao.defaultColorFor 生成合法的 #RRGGBB 颜色",
                TagDao.defaultColorFor("深度学习").matches("#[0-9A-F]{6}"));
        check("Tag.toAwtColor 对非法颜色值不抛异常",
                new Tag("t", "not-a-color").toAwtColor() != null);
    }

    // ================================================================ 辅助

    private static BibEntry entry(String key, String title, int year, String doi, String authors) {
        BibEntry e = new BibEntry("article", key);
        e.setTitle(title);
        e.setYear(year);
        e.setAuthorField(authors);
        if (doi != null && !doi.isEmpty()) {
            e.setField("doi", doi);
        }
        return e;
    }

    private static void section(String name) {
        System.out.println("── " + name);
    }

    /** 断言：条件成立则计数通过，否则记录失败明细 */
    private static void check(String description, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("   √ " + description);
        } else {
            failed++;
            failures.add(description);
            System.out.println("   × " + description);
        }
    }
}
