# -*- coding: utf-8 -*-
"""
生成《文献管理助手 RefManager》课程设计报告的全部配图。

用法（在项目根目录执行）：
    "D:\\System\\Python314\\python.exe" tools/make_diagrams.py

输出：docs/images/*.png（6 张）
    fig1-1_系统用例图.png
    fig2-1_系统架构图.png
    fig2-2_系统功能结构图.png
    fig2-3_系统类图.png
    fig2-4_BibTeX解析流程图.png
    fig3-1_条目状态转换图.png

图中出现的类名、模块名一律取自 RefManager/src 的真实代码。
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import diagram_lib as D

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(BASE, "docs", "images")


def fig1_use_case():
    D.build_use_case(os.path.join(OUT, "fig1-1_系统用例图.png"), {
        "title": "文献管理助手 RefManager 系统用例图",
        "system": "文献管理助手 RefManager",
        "actors": ["普通用户\n（撰写论文的学生）"],
        "cases": [
            "导入 BibTeX 文件",
            "新增 / 编辑条目",
            "组合条件检索与排序",
            "重复条目识别与合并",
            "多级分组与多标签管理",
            "自动生成引用键",
            "按样式生成参考列表",
            "导出 BibTeX / RIS / CSV",
            "文献统计与柱状图",
            "关联并打开本地 PDF",
        ],
    })


def fig2_architecture():
    D.build_architecture(os.path.join(OUT, "fig2-1_系统架构图.png"), {
        "title": "文献管理助手分层架构图",
        "layers": [
            {"name": "视图层（view 包 · Swing / Java 2D）",
             "items": ["MainFrame", "SearchPanel", "EntryTablePanel", "CollectionTreePanel",
                       "TagListPanel", "StatsPanel", "EntryEditDialog", "UITheme"]},
            {"name": "服务层（service 包 · 数据门面与变更广播）",
             "items": ["RefLibrary", "SampleLibrary", "StatsCollector"]},
            {"name": "业务层（parser / search / export 包）",
             "items": ["BibTeXParser", "BibTeXWriter", "CitationKeyGenerator",
                       "SearchEngine", "InvertedIndex", "DuplicateFinder",
                       "ExportService", "ReferenceFormatter"]},
            {"name": "模型层（model 包）",
             "items": ["BibEntry", "Author", "Collection", "Tag"]},
            {"name": "数据层（db 包 · JDBC 探测 + 事务）",
             "items": ["DatabaseManager", "DbConfig", "EntryDao",
                       "CollectionDao", "TagDao", "ImportLogDao"]},
        ],
    })


def fig2_function_tree():
    """六个功能模块一排、叶子纵向堆叠的紧凑功能结构图。

    diagram_lib.build_function_tree 的宽度按「叶子横排」估算，本项目 6 组 × 4 叶
    会得到 4164×560 的超宽图，插入 docx 后无法辨认，因此这里直接用 Diagram
    图元绘制等价的紧凑版（叶子仍是纵向堆叠，宽度只取决于一个叶子的宽度）。
    """
    groups = [
        ("文献导入", ["解析 .bib 文件", "批量导入目录", "粘贴文本导入", "解析告警提示"]),
        ("文献管理", ["新增条目", "编辑条目", "删除条目", "字段校验"]),
        ("去重合并", ["扫描重复条目", "字段级合并", "一键合并全部", "相似度阈值三档"]),
        ("组织管理", ["多级分组", "多标签管理", "关联本地 PDF", "标记已读"]),
        ("检索导出", ["组合条件检索", "多字段排序", "引用格式化", "BibTeX/RIS/CSV 导出"]),
        ("统计分析", ["按年份统计", "按类型统计", "按标签统计", "手绘柱状图"]),
    ]
    n = len(groups)
    gw, gap = 212, 26
    W = 60 + n * gw + (n - 1) * gap
    H = 560
    d = D.Diagram(W, H)
    d.title("文献管理助手功能结构图")

    # 根节点
    root_w, root_h = 280, 56
    rx = W / 2 - root_w / 2
    d.box(rx, 76, root_w, root_h, "文献管理助手 RefManager", size=16, bold=True,
          fill=D.C_ROOT_FILL)

    trunk_y = 160
    group_y = 190
    group_h = 48
    leaf_h, leaf_gap = 44, 14
    d.line(W / 2, 76 + root_h, W / 2, trunk_y, color=D.C_LINE, width=2)
    first_cx = 30 + gw / 2
    last_cx = 30 + (n - 1) * (gw + gap) + gw / 2
    d.line(first_cx, trunk_y, last_cx, trunk_y, color=D.C_LINE, width=2)
    for i, (name, leaves) in enumerate(groups):
        cx = 30 + i * (gw + gap) + gw / 2
        d.line(cx, trunk_y, cx, group_y, color=D.C_LINE, width=2)
        d.box(cx - gw / 2, group_y, gw, group_h, name, size=14, bold=True,
              fill="#DCEAF7")
        ly = group_y + group_h + 26
        prev_bottom = group_y + group_h
        for leaf in leaves:
            d.line(cx, prev_bottom, cx, ly, color="#9AAFBF", width=1)
            d.box(cx - gw / 2 + 10, ly, gw - 20, leaf_h, leaf, size=12,
                  fill="#F5F9FD", edge=D.C_MUTED, width=1, radius=6)
            prev_bottom = ly + leaf_h
            ly += leaf_h + leaf_gap
    d.save(os.path.join(OUT, "fig2-2_系统功能结构图.png"))


def fig2_class_diagram():
    D.build_class_diagram(os.path.join(OUT, "fig2-3_系统类图.png"), {
        "title": "文献管理助手核心类图",
        "classes": [
            {"name": "BibEntry", "stereo": "model",
             "fields": ["- fields: Map<String,String>", "- tags: Set<String>",
                        "- collectionIds: Set<Long>"],
             "methods": ["+ getField(name): String", "+ getAuthors(): List<Author>",
                         "+ normalizedTitle(): String", "+ copy(): BibEntry"]},
            {"name": "Author", "stereo": "model",
             "fields": ["- firstName, lastName", "- suffix, prefix"],
             "methods": ["+ parse(raw): Author", "+ parseList(field): List<Author>",
                         "+ initials(): String", "+ normalizedLastName(): String"]},
            {"name": "Collection", "stereo": "model",
             "fields": ["- id, name", "- parentId: Long", "- sortOrder: int"],
             "methods": ["+ buildTree(flat): List<TreeNode>"]},
            {"name": "Tag", "stereo": "model",
             "fields": ["- id, name", "- color: String"],
             "methods": ["+ toAwtColor(): Color"]},

            {"name": "BibTeXParser", "stereo": "parser",
             "fields": ["- src: String", "- pos: int", "- macros: Map"],
             "methods": ["+ parse(text): List<BibEntry>", "+ parseFile(path)",
                         "+ getWarnings(): List<String>"]},
            {"name": "BibTeXWriter", "stereo": "parser",
             "fields": ["- PAD = 16"],
             "methods": ["+ write(entries): String", "+ writeEntry(e): String",
                         "+ encodeValue(v): String"]},
            {"name": "CitationKeyGenerator", "stereo": "parser",
             "fields": ["- STOP_WORDS: Set<String>"],
             "methods": ["+ generate(e): String", "+ generateUnique(e, taken): String"]},
            {"name": "BibTeXParseException", "stereo": "parser",
             "fields": ["- line: int"],
             "methods": ["+ getLine(): int"]},

            {"name": "SearchEngine", "stereo": "search",
             "fields": [],
             "methods": ["+ search(entries, c)", "+ matches(e, c): boolean",
                         "+ sort(list, c): void", "+ similarity(a, b): double"]},
            {"name": "SearchCriteria", "stereo": "search",
             "fields": ["- keyword, scopes, types", "- yearFrom, yearTo, sortField"],
             "methods": ["+ setKeyword(...): SearchCriteria", "+ isEmpty(): boolean"]},
            {"name": "InvertedIndex", "stereo": "search",
             "fields": ["- index: Map<String,Set<Integer>>"],
             "methods": ["+ build(entries): void", "+ candidates(kw)",
                         "+ tokenize(text): Set<String>"]},
            {"name": "DuplicateFinder", "stereo": "search",
             "fields": ["- similarityThreshold: double"],
             "methods": ["+ findDuplicates(entries)", "+ duplicateReason(a, b)",
                         "+ mergeInto(primary, src)"]},

            {"name": "ReferenceFormatter", "stereo": "export",
             "fields": ["- enum Style {GB, APA, IEEE}"],
             "methods": ["+ formatList(entries, s)", "+ formatGb(e, i)",
                         "+ formatApa(e)", "+ formatIeee(e, i)"]},
            {"name": "ExportService", "stereo": "export",
             "fields": ["- enum Format {BIBTEX,RIS,CSV,TEXT}"],
             "methods": ["+ render(entries, f, s)", "+ exportToFile(...)",
                         "+ toRis(entries)", "+ toCsv(entries)"]},
            {"name": "RefLibrary", "stereo": "service",
             "fields": ["- entries: List<BibEntry>", "- entryDao, tagDao, ..."],
             "methods": ["+ importBibFile(path)", "+ mergeAllDuplicates(): int",
                         "+ findDuplicates()", "+ fireChanged(): void"]},
            {"name": "StatsCollector", "stereo": "service",
             "fields": [],
             "methods": ["+ byYear(entries): Map", "+ byType(entries): Map",
                         "+ byTag(entries): Map", "+ summary(entries): String"]},

            {"name": "DatabaseManager", "stereo": "db",
             "fields": ["- INSTANCE: DatabaseManager", "- available: boolean"],
             "methods": ["+ getInstance()", "+ withConnection(action, fb)",
                         "+ withTransaction(action, fb)"]},
            {"name": "EntryDao", "stereo": "db",
             "fields": ["- COLUMN_MAP, FIXED_FIELDS"],
             "methods": ["+ findAll(): List<BibEntry>", "+ insert(e): long",
                         "+ insertAll(list): int", "+ update(e): boolean"]},

            {"name": "MainFrame", "stereo": "view",
             "fields": ["- library: RefLibrary", "- searchPanel, tablePanel, ..."],
             "methods": ["+ actionPerformed(e)", "+ onLibraryChanged()",
                         "+ refreshAll(): void"]},
            {"name": "StatsPanel", "stereo": "view",
             "fields": ["- canvas: BarChartCanvas"],
             "methods": ["+ refresh(): void", "+ setEntries(list): void"]},
        ],
        "relations": [
            {"from": "RefLibrary", "to": "BibTeXParser", "label": "解析"},
            {"from": "RefLibrary", "to": "DuplicateFinder", "label": "去重"},
            {"from": "RefLibrary", "to": "EntryDao", "label": "持久化"},
            {"from": "RefLibrary", "to": "BibEntry", "label": "持有"},
            {"from": "BibEntry", "to": "Author", "label": "解析作者"},
            {"from": "DuplicateFinder", "to": "SearchEngine", "label": "相似度"},
            {"from": "ExportService", "to": "ReferenceFormatter", "label": "格式化"},
            {"from": "EntryDao", "to": "DatabaseManager", "label": "事务"},
            {"from": "MainFrame", "to": "RefLibrary", "label": "调用"},
            {"from": "StatsPanel", "to": "StatsCollector", "label": "统计"},
        ],
    })


def fig2_flow():
    D.build_flow(os.path.join(OUT, "fig2-4_BibTeX解析流程图.png"), {
        "title": "BibTeX 解析流程图（词法 + 递归下降）",
        "width": 900,
        "nodes": [
            {"id": "s", "text": "开始", "type": "start", "x": 250, "y": 96, "w": 300},
            {"id": "a", "text": "读取 .bib 文件全文（UTF-8）", "x": 230, "y": 180, "w": 340},
            {"id": "b", "text": "跳过空白与 % 注释，定位到 '@'", "x": 230, "y": 248, "w": 340},
            {"id": "c", "text": "递归下降读取条目类型标识符", "x": 230, "y": 316, "w": 340},
            {"id": "d", "text": "类型为 @string / @comment / @preamble？", "type": "cond",
             "x": 200, "y": 384, "w": 400},
            {"id": "e", "text": "登记 @string 宏 / 忽略该块", "x": 670, "y": 384, "w": 210},
            {"id": "f", "text": "括号配对扫描，原样切出条目体", "x": 230, "y": 470, "w": 340},
            {"id": "g", "text": "按顶层逗号切分为字段片段", "x": 230, "y": 538, "w": 340},
            {"id": "h", "text": "首段之前没有顶层 '=' ？", "type": "cond",
             "x": 210, "y": 606, "w": 380},
            {"id": "i", "text": "该段识别为引用键", "x": 670, "y": 606, "w": 210},
            {"id": "j", "text": "解析 字段名 = 值", "x": 230, "y": 692, "w": 340},
            {"id": "k", "text": "按顶层 '#' 拼接并展开宏，剥最外层括号", "x": 210, "y": 760, "w": 380},
            {"id": "l", "text": "写入 LinkedHashMap（保持原始字段顺序）", "x": 205, "y": 828, "w": 390},
            {"id": "m", "text": "构建 BibEntry 对象", "x": 230, "y": 896, "w": 340},
            {"id": "n", "text": "引用键为空则按「作者+年份+标题首词」生成", "x": 195, "y": 964, "w": 410},
            {"id": "z", "text": "结束", "type": "end", "x": 250, "y": 1048, "w": 300},
        ],
        "edges": [
            {"from": "s", "to": "a"},
            {"from": "a", "to": "b"},
            {"from": "b", "to": "c"},
            {"from": "c", "to": "d"},
            {"from": "d", "to": "e", "label": "是"},
            {"from": "d", "to": "f", "label": "否"},
            {"from": "f", "to": "g"},
            {"from": "g", "to": "h"},
            {"from": "h", "to": "i", "label": "是"},
            {"from": "h", "to": "j", "label": "否"},
            {"from": "j", "to": "k"},
            {"from": "k", "to": "l"},
            {"from": "l", "to": "m"},
            {"from": "m", "to": "n"},
            {"from": "n", "to": "z"},
        ],
    })


def fig3_state():
    D.build_state(os.path.join(OUT, "fig3-1_条目状态转换图.png"), {
        "title": "文献条目状态转换图",
        "states": ["已导入", "已编辑", "已归组", "待去重确认", "已去重", "已导出"],
        "transitions": [
            ("已导入", "已编辑", "修改字段"),
            ("已编辑", "已归组", "分配分组/标签"),
            ("已归组", "待去重确认", "扫描重复条目"),
            ("待去重确认", "已去重", "合并或保留主条目"),
            ("已去重", "已导出", "按样式导出"),
            ("已归组", "已导出", "直接导出"),
            ("已编辑", "待去重确认", "重新检测"),
        ],
    })


def main():
    os.makedirs(OUT, exist_ok=True)
    fig1_use_case()
    fig2_architecture()
    fig2_function_tree()
    fig2_class_diagram()
    fig2_flow()
    fig3_state()
    print("配图生成完成，输出目录：%s" % OUT)


if __name__ == "__main__":
    main()
