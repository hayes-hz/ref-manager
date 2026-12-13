package service;

import model.BibEntry;
import model.Collection;
import model.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置示例文献库。
 * <p>
 * <b>为什么程序里要硬编码一份示例数据？</b>
 * 课程设计验收时最常见的情况是：老师在自己的机器上直接双击 jar，
 * 既没有建库、也没有 sample/sample.bib。如果此时界面是空的，演示效果等于零。
 * 因此程序在「数据库不可用且没有旧数据」时自动装载这份内置样库，
 * 保证<b>启动即可见内容</b>，所有功能都能现场演示。
 * <p>
 * 示例内容刻意覆盖了不同条目类型（article / book / inproceedings / phdthesis）、
 * 多种作者写法（{@code Last, First} 与 {@code First Last}）、跨行摘要、
 * 以及一对<b>故意写重复</b>的条目，方便现场演示「去重合并」。
 */
public final class SampleLibrary {

    private SampleLibrary() {
    }

    /** 内置条目 */
    public static List<BibEntry> entries() {
        List<BibEntry> list = new ArrayList<>();

        BibEntry e1 = entry("article", "vaswani2017attention",
                "Attention Is All You Need",
                "Vaswani, Ashish and Shazeer, Noam and Parmar, Niki and Uszkoreit, Jakob",
                2017, "Advances in Neural Information Processing Systems",
                "30", "", "5998--6008", "10.5555/3295222.3295349");
        e1.setField("abstract", "我们提出一种全新的网络结构 Transformer，完全基于注意力机制，"
                + "摒弃了循环与卷积，在机器翻译任务上取得了当时最好的效果，并且训练并行度更高。");
        e1.setField("keywords", "Transformer; attention; neural machine translation");
        e1.setField("url", "https://arxiv.org/abs/1706.03762");
        e1.addTag("深度学习");
        e1.addTag("已读");
        list.add(e1);

        BibEntry e2 = entry("article", "he2016deep",
                "Deep Residual Learning for Image Recognition",
                "He, Kaiming and Zhang, Xiangyu and Ren, Shaoqing and Sun, Jian",
                2016, "Proceedings of the IEEE Conference on Computer Vision and Pattern Recognition",
                "", "", "770--778", "10.1109/CVPR.2016.90");
        e2.setField("abstract", "提出残差学习框架，使得训练上百层的深度网络成为可能，"
                + "在 ImageNet 上取得 3.57% 的 top-5 错误率。");
        e2.setField("keywords", "ResNet; residual learning; image classification");
        e2.addTag("深度学习");
        e2.addTag("计算机视觉");
        list.add(e2);

        BibEntry e3 = entry("book", "goodfellow2016deep",
                "Deep Learning",
                "Goodfellow, Ian and Bengio, Yoshua and Courville, Aaron",
                2016, "", "", "", "",
                "978-0262035613");
        e3.setField("publisher", "MIT Press");
        e3.setField("address", "Cambridge, MA");
        e3.setField("abstract", "深度学习领域的权威教材，系统介绍了线性代数基础、"
                + "前馈网络、正则化、优化、卷积网络、循环网络与生成模型。");
        e3.setField("isbn", "978-0262035613");
        e3.addTag("教材");
        list.add(e3);

        BibEntry e4 = entry("inproceedings", "lecun1998gradient",
                "Gradient-Based Learning Applied to Document Recognition",
                "LeCun, Yann and Bottou, Leon and Bengio, Yoshua and Haffner, Patrick",
                1998, "Proceedings of the IEEE", "86", "11", "2278--2324",
                "10.1109/5.726791");
        e4.setField("abstract", "提出 LeNet-5 卷积神经网络，用于手写数字识别，"
                + "奠定了现代卷积网络的基本结构：卷积层、池化层与全连接层。");
        e4.addTag("深度学习");
        e4.addTag("计算机视觉");
        e4.addTag("经典论文");
        list.add(e4);

        BibEntry e5 = entry("article", "zhang2020survey",
                "A Survey on Deep Learning for Natural Language Processing",
                "Zhang, San and Li, Si and Wang, Wu",
                2020, "Journal of Computer Science and Technology", "35", "3", "521--540",
                "10.1007/s11390-020-0001-1");
        e5.setField("abstract", "本文综述了深度学习在自然语言处理中的研究进展，"
                + "涵盖词表示、序列建模、预训练语言模型与下游任务迁移。");
        e5.addTag("综述");
        e5.addTag("自然语言处理");
        list.add(e5);

        // 故意与 e5 重复：标题只差一个词、年份相同，用于演示「重复识别 + 字段合并」
        BibEntry e6 = entry("article", "zhang2020survey2",
                "A Survey on Deep Learning for Natural Language Processing.",
                "Zhang, San and Li, Si and Wang, Wu and Chen, Liu",
                2020, "Journal of Computer Science and Technology", "35", "3", "521--540",
                "10.1007/s11390-020-0001-1");
        e6.setField("url", "https://link.springer.com/article/10.1007/s11390-020-0001-1");
        e6.addTag("综述");
        list.add(e6);

        BibEntry e7 = entry("phdthesis", "wang2019thesis",
                "Research on Knowledge Graph Construction for Chinese Academic Papers",
                "Wang, Xiaoming",
                2019, "", "", "", "",
                "");
        e7.setField("school", "Tsinghua University");
        e7.setField("address", "Beijing");
        e7.setField("abstract", "博士学位论文，研究面向中文学术论文的知识图谱自动构建方法，"
                + "包括实体识别、关系抽取与知识融合三个关键环节。");
        e7.addTag("知识图谱");
        e7.addTag("学位论文");
        list.add(e7);

        BibEntry e8 = entry("article", "devlin2019bert",
                "BERT: Pre-training of Deep Bidirectional Transformers for Language Understanding",
                "Devlin, Jacob and Chang, Ming-Wei and Lee, Kenton and Toutanova, Kristina",
                2019, "Proceedings of NAACL-HLT", "", "", "4171--4186",
                "10.18653/v1/N19-1423");
        e8.setField("abstract", "提出 BERT 预训练模型，通过双向 Transformer 与掩码语言模型，"
                + "在 11 项自然语言理解任务上刷新了最好成绩。");
        e8.addTag("自然语言处理");
        e8.addTag("预训练模型");
        e8.addTag("已读");
        list.add(e8);

        BibEntry e9 = entry("article", "harris2020array",
                "Array Programming with NumPy",
                "Harris, Charles R. and Millman, K. Jarrod and van der Walt, Stefan",
                2020, "Nature", "585", "7825", "357--362", "10.1038/s41586-020-2649-2");
        e9.setField("abstract", "介绍 NumPy 的数组编程模型及其在科学计算生态中的核心地位。");
        e9.addTag("工具");
        list.add(e9);

        BibEntry e10 = entry("misc", "site2024jabref",
                "JabRef - Free Reference Manager",
                "JabRef Developers",
                2024, "", "", "", "", "");
        e10.setField("url", "https://www.jabref.org/");
        e10.setField("note", "本项目的对标开源软件");
        e10.addTag("工具");
        list.add(e10);

        return list;
    }

    /** 内置分组（两级：顶层 4 个，其中「计算机视觉」下挂 1 个子分组） */
    public static List<Collection> collections() {
        List<Collection> list = new ArrayList<>();
        Collection ai = new Collection("人工智能", null);
        ai.setSortOrder(1);
        Collection cv = new Collection("计算机视觉", null);
        cv.setSortOrder(2);
        Collection nlp = new Collection("自然语言处理", null);
        nlp.setSortOrder(3);
        Collection tools = new Collection("工具与教程", null);
        tools.setSortOrder(4);
        list.add(ai);
        list.add(cv);
        list.add(nlp);
        list.add(tools);
        return list;
    }

    /** 内置标签 */
    public static List<Tag> tags() {
        List<Tag> list = new ArrayList<>();
        for (String name : new String[]{"深度学习", "计算机视觉", "自然语言处理", "综述",
                "教材", "已读", "经典论文", "知识图谱", "学位论文", "预训练模型", "工具"}) {
            list.add(new Tag(name, db.TagDao.defaultColorFor(name)));
        }
        return list;
    }

    /** 示例条目构造小工具，减少重复代码 */
    private static BibEntry entry(String type, String key, String title, String authors,
                                  int year, String journal, String volume, String number,
                                  String pages, String doi) {
        BibEntry e = new BibEntry(type, key);
        e.setTitle(title);
        e.setAuthorField(authors);
        e.setYear(year);
        if (journal != null && !journal.isEmpty()) {
            e.setField("journal", journal);
        }
        if (volume != null && !volume.isEmpty()) {
            e.setField("volume", volume);
        }
        if (number != null && !number.isEmpty()) {
            e.setField("number", number);
        }
        if (pages != null && !pages.isEmpty()) {
            e.setField("pages", pages);
        }
        if (doi != null && !doi.isEmpty()) {
            e.setField("doi", doi);
        }
        return e;
    }
}
