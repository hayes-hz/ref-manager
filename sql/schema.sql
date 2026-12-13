-- ============================================================================
--  文献管理助手 RefManager —— 建库建表脚本
--  数据库：refmanager    字符集：utf8mb4    引擎：InnoDB
--
--  执行方式（命令提示符 / PowerShell / Git Bash 均可）：
--    mysql -u root -p --default-character-set=utf8mb4 < sql/schema.sql
--
--  说明：
--    1. 本脚本可重复执行：先 DROP 再 CREATE，适合课程设计验收时反复重置环境；
--    2. 全部关联表都带 ON DELETE CASCADE，删除条目时标签/分组/自定义字段
--       的关联记录会自动清理，不会留下孤儿数据；
--    3. tb_collection 用 parent_id 自关联表达多级分组；
--    4. tb_entry 只放会被检索与排序的「核心字段」，其余字段（含用户自定义字段）
--       进 tb_custom_field，这样加字段不需要改表结构。
-- ============================================================================

DROP DATABASE IF EXISTS `refmanager`;
CREATE DATABASE `refmanager`
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_general_ci;
USE `refmanager`;

-- ---------------------------------------------------------------------------
-- 1. 文献条目主表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `tb_entry`;
CREATE TABLE `tb_entry` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `citation_key` VARCHAR(160) NOT NULL                COMMENT '引用键，如 knuth1984texbook',
    `entry_type`   VARCHAR(32)  NOT NULL DEFAULT 'article' COMMENT '条目类型：article/book/inproceedings/...',
    `title`        VARCHAR(512) NOT NULL DEFAULT ''     COMMENT '标题',
    `authors`      VARCHAR(512)          DEFAULT ''     COMMENT '作者，多个作者用 and 连接',
    `year`         INT                   DEFAULT NULL   COMMENT '发表年份',
    `journal`      VARCHAR(255)          DEFAULT ''     COMMENT '期刊名或会议名',
    `volume`       VARCHAR(32)           DEFAULT ''     COMMENT '卷',
    `number`       VARCHAR(32)           DEFAULT ''     COMMENT '期',
    `pages`        VARCHAR(64)           DEFAULT ''     COMMENT '页码，形如 100--120',
    `doi`          VARCHAR(160)          DEFAULT ''     COMMENT 'DOI',
    `url`          VARCHAR(512)          DEFAULT ''     COMMENT '链接',
    `abstract`     TEXT                                  COMMENT '摘要',
    `file_path`    VARCHAR(512)          DEFAULT ''     COMMENT '关联的本地 PDF 路径',
    `note`         TEXT                                  COMMENT '阅读笔记',
    `publisher`    VARCHAR(255)          DEFAULT ''     COMMENT '出版社',
    `keywords`     VARCHAR(512)          DEFAULT ''     COMMENT '关键词',
    `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入库时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_entry_citation_key` (`citation_key`),
    KEY `idx_entry_title` (`title`(191)),
    KEY `idx_entry_year` (`year`),
    KEY `idx_entry_type` (`entry_type`),
    KEY `idx_entry_doi` (`doi`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文献条目主表';

-- ---------------------------------------------------------------------------
-- 2. 分组表（自关联，多级文件夹）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `tb_collection`;
CREATE TABLE `tb_collection` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    `name`       VARCHAR(128) NOT NULL               COMMENT '分组名',
    `parent_id`  BIGINT               DEFAULT NULL   COMMENT '父分组 id，顶层为 NULL',
    `sort_order` INT         NOT NULL DEFAULT 0      COMMENT '同级排序',
    PRIMARY KEY (`id`),
    KEY `idx_collection_parent` (`parent_id`),
    CONSTRAINT `fk_collection_parent` FOREIGN KEY (`parent_id`)
        REFERENCES `tb_collection` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分组（多级文件夹）';

-- ---------------------------------------------------------------------------
-- 3. 条目 ←→ 分组（多对多）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `tb_entry_collection`;
CREATE TABLE `tb_entry_collection` (
    `entry_id`      BIGINT NOT NULL,
    `collection_id` BIGINT NOT NULL,
    PRIMARY KEY (`entry_id`, `collection_id`),
    KEY `idx_ec_collection` (`collection_id`),
    CONSTRAINT `fk_ec_entry` FOREIGN KEY (`entry_id`)
        REFERENCES `tb_entry` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_ec_collection` FOREIGN KEY (`collection_id`)
        REFERENCES `tb_collection` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='条目与分组的多对多关联';

-- ---------------------------------------------------------------------------
-- 4. 标签表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `tb_tag`;
CREATE TABLE `tb_tag` (
    `id`    BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `name`  VARCHAR(64)  NOT NULL                COMMENT '标签名',
    `color` VARCHAR(16)  NOT NULL DEFAULT '#607D8B' COMMENT '颜色 #RRGGBB',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_tag_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='标签';

-- ---------------------------------------------------------------------------
-- 5. 条目 ←→ 标签（多对多）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `tb_entry_tag`;
CREATE TABLE `tb_entry_tag` (
    `entry_id` BIGINT NOT NULL,
    `tag_id`   BIGINT NOT NULL,
    PRIMARY KEY (`entry_id`, `tag_id`),
    KEY `idx_et_tag` (`tag_id`),
    CONSTRAINT `fk_et_entry` FOREIGN KEY (`entry_id`)
        REFERENCES `tb_entry` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_et_tag` FOREIGN KEY (`tag_id`)
        REFERENCES `tb_tag` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='条目与标签的多对多关联';

-- ---------------------------------------------------------------------------
-- 6. 自定义字段表（承载 tb_entry 固定列之外的键值对）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `tb_custom_field`;
CREATE TABLE `tb_custom_field` (
    `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    `entry_id`    BIGINT      NOT NULL                COMMENT '所属条目',
    `field_name`  VARCHAR(64) NOT NULL                COMMENT '字段名（小写）',
    `field_value` TEXT                                COMMENT '字段值',
    PRIMARY KEY (`id`),
    KEY `idx_cf_entry` (`entry_id`),
    CONSTRAINT `fk_cf_entry` FOREIGN KEY (`entry_id`)
        REFERENCES `tb_entry` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='条目的自定义字段（键值对）';

-- ---------------------------------------------------------------------------
-- 7. 导入日志表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `tb_import_log`;
CREATE TABLE `tb_import_log` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `source_file` VARCHAR(255) NOT NULL DEFAULT ''     COMMENT '源文件名',
    `total`       INT          NOT NULL DEFAULT 0      COMMENT '解析到的条目总数',
    `inserted`    INT          NOT NULL DEFAULT 0      COMMENT '新增条数',
    `merged`      INT          NOT NULL DEFAULT 0      COMMENT '合并（重复）条数',
    `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '导入时间',
    PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='BibTeX 导入日志';

-- ============================================================================
--  示例数据
--  与程序内置的 service.SampleLibrary 保持一致，便于对照验证。
-- ============================================================================

INSERT INTO `tb_collection` (`id`, `name`, `parent_id`, `sort_order`) VALUES
    (1, '人工智能',   NULL, 1),
    (2, '计算机视觉', NULL, 2),
    (3, '自然语言处理', NULL, 3),
    (4, '工具与教程', NULL, 4);

INSERT INTO `tb_tag` (`id`, `name`, `color`) VALUES
    (1,  '深度学习',   '#2E7D32'),
    (2,  '计算机视觉', '#1565C0'),
    (3,  '自然语言处理', '#6A1B9A'),
    (4,  '综述',       '#EF6C00'),
    (5,  '教材',       '#00838F'),
    (6,  '已读',       '#558B2F'),
    (7,  '经典论文',   '#C62828'),
    (8,  '知识图谱',   '#4527A0'),
    (9,  '学位论文',   '#AD1457'),
    (10, '预训练模型', '#0277BD'),
    (11, '工具',       '#5D4037');

INSERT INTO `tb_entry`
    (`id`, `citation_key`, `entry_type`, `title`, `authors`, `year`, `journal`,
     `volume`, `number`, `pages`, `doi`, `url`, `abstract`, `file_path`, `note`,
     `publisher`, `keywords`) VALUES
    (1, 'vaswani2017attention', 'article',
     'Attention Is All You Need',
     'Ashish Vaswani and Noam Shazeer and Niki Parmar and Jakob Uszkoreit',
     2017, 'Advances in Neural Information Processing Systems', '30', '', '5998--6008',
     '10.5555/3295222.3295349', 'https://arxiv.org/abs/1706.03762',
     '我们提出一种全新的网络结构 Transformer，完全基于注意力机制，摒弃了循环与卷积，在机器翻译任务上取得了当时最好的效果，并且训练并行度更高。',
     '', '', '', 'Transformer; attention; neural machine translation'),

    (2, 'he2016deep', 'article',
     'Deep Residual Learning for Image Recognition',
     'Kaiming He and Xiangyu Zhang and Shaoqing Ren and Jian Sun',
     2016, 'Proceedings of the IEEE Conference on Computer Vision and Pattern Recognition',
     '', '', '770--778', '10.1109/CVPR.2016.90', '',
     '提出残差学习框架，使得训练上百层的深度网络成为可能，在 ImageNet 上取得 3.57% 的 top-5 错误率。',
     '', '', '', 'ResNet; residual learning; image classification'),

    (3, 'goodfellow2016deep', 'book',
     'Deep Learning',
     'Ian Goodfellow and Yoshua Bengio and Aaron Courville',
     2016, '', '', '', '', '10.1007/978-3-319-24574-4', '',
     '深度学习领域的权威教材，系统介绍了线性代数基础、前馈网络、正则化、优化、卷积网络、循环网络与生成模型。',
     '', '', 'MIT Press', ''),

    (4, 'lecun1998gradient', 'inproceedings',
     'Gradient-Based Learning Applied to Document Recognition',
     'Yann LeCun and Leon Bottou and Yoshua Bengio and Patrick Haffner',
     1998, 'Proceedings of the IEEE', '86', '11', '2278--2324', '10.1109/5.726791', '',
     '提出 LeNet-5 卷积神经网络，用于手写数字识别，奠定了现代卷积网络的基本结构：卷积层、池化层与全连接层。',
     '', '', '', ''),

    (5, 'zhang2020survey', 'article',
     'A Survey on Deep Learning for Natural Language Processing',
     'San Zhang and Si Li and Wu Wang',
     2020, 'Journal of Computer Science and Technology', '35', '3', '521--540',
     '10.1007/s11390-020-0001-1', '',
     '本文综述了深度学习在自然语言处理中的研究进展，涵盖词表示、序列建模、预训练语言模型与下游任务迁移。',
     '', '', '', ''),

    (6, 'zhang2020survey2', 'article',
     'A Survey on Deep Learning for Natural Language Processing.',
     'San Zhang and Si Li and Wu Wang and Liu Chen',
     2020, 'Journal of Computer Science and Technology', '35', '3', '521--540',
     '10.1007/s11390-020-0001-1',
     'https://link.springer.com/article/10.1007/s11390-020-0001-1',
     '', '', '', '', ''),

    (7, 'wang2019thesis', 'phdthesis',
     'Research on Knowledge Graph Construction for Chinese Academic Papers',
     'Xiaoming Wang',
     2019, '', '', '', '', '', '',
     '博士学位论文，研究面向中文学术论文的知识图谱自动构建方法，包括实体识别、关系抽取与知识融合三个关键环节。',
     '', '', '', ''),

    (8, 'devlin2019bert', 'article',
     'BERT: Pre-training of Deep Bidirectional Transformers for Language Understanding',
     'Jacob Devlin and Ming-Wei Chang and Kenton Lee and Kristina Toutanova',
     2019, 'Proceedings of NAACL-HLT', '', '', '4171--4186',
     '10.18653/v1/N19-1423', '',
     '提出 BERT 预训练模型，通过双向 Transformer 与掩码语言模型，在 11 项自然语言理解任务上刷新了最好成绩。',
     '', '', '', ''),

    (9, 'harris2020array', 'article',
     'Array Programming with NumPy',
     'Charles R. Harris and K. Jarrod Millman and Stefan van der Walt',
     2020, 'Nature', '585', '7825', '357--362', '10.1038/s41586-020-2649-2', '',
     '介绍 NumPy 的数组编程模型及其在科学计算生态中的核心地位。',
     '', '', '', ''),

    (10, 'site2024jabref', 'misc',
     'JabRef - Free Reference Manager',
     'JabRef Developers',
     2024, '', '', '', '', '', 'https://www.jabref.org/', '',
     '', '本项目的对标开源软件', '', '');

-- 条目 → 标签
INSERT INTO `tb_entry_tag` (`entry_id`, `tag_id`) VALUES
    (1, 1), (1, 6),
    (2, 1), (2, 2),
    (3, 5),
    (4, 1), (4, 2), (4, 7),
    (5, 4), (5, 3),
    (6, 4),
    (7, 8), (7, 9),
    (8, 3), (8, 10), (8, 6),
    (9, 11),
    (10, 11);

-- 条目 → 分组
INSERT INTO `tb_entry_collection` (`entry_id`, `collection_id`) VALUES
    (1, 1), (1, 3),
    (2, 1), (2, 2),
    (3, 1),
    (4, 1), (4, 2),
    (5, 3),
    (6, 3),
    (7, 1),
    (8, 3),
    (9, 4),
    (10, 4);

-- 自定义字段（演示「固定列之外的字段也能持久化」）
INSERT INTO `tb_custom_field` (`entry_id`, `field_name`, `field_value`) VALUES
    (3, 'isbn', '978-0262035613'),
    (3, 'address', 'Cambridge, MA'),
    (7, 'school', 'Tsinghua University'),
    (7, 'address', 'Beijing'),
    (1, 'keywords', 'Transformer; attention; neural machine translation');

-- 导入日志示例
INSERT INTO `tb_import_log` (`source_file`, `total`, `inserted`, `merged`) VALUES
    ('sample.bib', 10, 9, 1);

-- ============================================================================
--  验收自查语句（执行后可看到各表数据量）
-- ============================================================================
SELECT 'tb_entry' AS 表名, COUNT(*) AS 行数 FROM `tb_entry`
UNION ALL SELECT 'tb_collection',   COUNT(*) FROM `tb_collection`
UNION ALL SELECT 'tb_entry_collection', COUNT(*) FROM `tb_entry_collection`
UNION ALL SELECT 'tb_tag',          COUNT(*) FROM `tb_tag`
UNION ALL SELECT 'tb_entry_tag',    COUNT(*) FROM `tb_entry_tag`
UNION ALL SELECT 'tb_custom_field', COUNT(*) FROM `tb_custom_field`
UNION ALL SELECT 'tb_import_log',   COUNT(*) FROM `tb_import_log`;
