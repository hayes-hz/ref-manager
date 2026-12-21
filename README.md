# 文献管理助手

[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](https://github.com/the-shop/mitnc/blob/main/LICENSE)

> Java 程序课程设计（2026-2027-1）
> BibTeX 解析 · 条目去重 · 标签分组 · 引用格式化

## 一、项目简介

面向撰写论文与毕业设计的学生，提供本地文献库管理能力，对标开源文献管理器 JabRef 的核心功能：
解析与生成 BibTeX、条目增删改查、重复条目合并、标签与分组、全文检索、多格式引用导出。

## 二、技术栈

| 类别 | 技术选型 | 说明 |
|---|---|---|
| 开发语言 | **Java 21**（JDK 21 或更新） | 使用 record、文本块、switch 表达式 |
| 图形界面 | **Java Swing** | 主表格（JTable）、检索栏、标签树、编辑表单 |
| 解析器 | 自研递归下降解析器 | 手写 BibTeX 词法/语法分析，不依赖第三方库 |
| 数据库 | **MySQL 8.0** | 文献条目、标签、分组、自定义字段 |
| 数据访问 | **JDBC**（mysql-connector-j 8.x） | 手写 DAO，事务保证条目与标签的关联一致性 |
| 检索 | SQL 全文/模糊检索 + 内存倒排索引 | 支持标题、作者、年份、关键词组合检索 |
| 导出 | 自研导出器 | BibTeX / RIS / CSV / 纯文本参考列表 |
| 构建打包 | `javac` + `jar`（`build.bat` 一键脚本） | 不依赖 Maven / Gradle |
| 运行环境 | Windows + JDK 21 + MySQL 8.0 | 数据库存储文献库，`.bib` 文件可与库互导 |

## 三、功能模块

| 分类 | 功能 |
|---|---|
| 文献导入 | 解析 `.bib` 文件、批量导入目录、按 DOI/ISBN 规则补全字段（离线占位） |
| 文献管理 | 条目增删改查、字段校验、引用键自动生成 |
| 去重合并 | 按标题+年份、DOI 等规则识别重复条目，支持字段级合并 |
| 组织 | 多级分组（文件夹）、多标签、收藏夹 |
| 检索 | 全字段模糊检索、组合条件检索、排序与分页 |
| 引用导出 | 按 GB/T 7714、APA、IEEE 等样式生成参考列表，导出 BibTeX/RIS/CSV |
| PDF 关联 | 为条目绑定本地 PDF 路径，一键打开 |
| 统计 | 按年份、类型、标签统计文献分布并绘制柱状图 |

## 四、数据库设计

数据库名：`refmanager`，字符集 `utf8mb4`。

| 表名 | 字段要点 | 用途 |
|---|---|---|
| `tb_entry` | id, citation_key, entry_type, title, authors, year, journal, volume, pages, doi, url, abstract, file_path, note, created_at | 文献条目主表 |
| `tb_collection` | id, name, parent_id, sort_order | 多级分组（自关联） |
| `tb_entry_collection` | entry_id, collection_id | 条目与分组的多对多 |
| `tb_tag` | id, name, color | 标签 |
| `tb_entry_tag` | entry_id, tag_id | 条目与标签的多对多 |
| `tb_custom_field` | id, entry_id, field_name, field_value | 用户自定义字段 |
| `tb_import_log` | id, source_file, total, inserted, merged, created_at | 导入日志 |

## 五、目录结构

```
文献管理助手/
  RefManager/src/
    Main.java                  # 程序入口
    model/                     # BibEntry / Collection / Tag / Author
    parser/                    # BibTeX 词法分析、语法分析、格式化输出
    db/                        # 连接管理、DAO、事务封装
    search/                    # 检索条件构造与倒排索引
    export/                    # BibTeX / RIS / CSV / 参考列表导出
    view/                      # 主表格、标签树、检索栏、编辑表单
  lib/                         # mysql-connector-j 驱动
  sql/schema.sql               # 建库建表脚本
  sample/sample.bib            # 示例文献库
  tools/                       # SelfTest / DiagramTool / ShotTool
  docs/images/                 # 报告插图与运行截图
  build.bat / run.bat / run_tests.bat / diagram.bat / shot.bat
```

## 六、运行方式

```
1) 执行 sql/schema.sql 建库建表
2) 修改 db/DbConfig.java 中的连接地址、用户名、密码
3) build.bat        编译并打包
4) run.bat          启动界面
5) run_tests.bat    运行逻辑自测（解析器与去重规则测试）
```
