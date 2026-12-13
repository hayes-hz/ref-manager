package model;

import java.awt.Color;
import java.util.Objects;

/**
 * 文献标签（多对多）。
 * <p>
 * 标签与分组的分工：<b>分组</b>表达「这篇文献属于哪个文件夹」，一篇文献原则上
 * 只归一个分组，是树形结构；<b>标签</b>表达「这篇文献有什么特征」（如「深度学习」
 * 「已读」「待复现」），一篇文献可以有任意多个标签，是扁平的集合。
 * 两种组织方式互补，因此数据库里是两张独立的关联表。
 * <p>
 * 颜色用于在表格与标签树中做视觉区分，存成 {@code #RRGGBB} 字符串，便于直接写库。
 */
public class Tag {

    private Long id;
    private String name;
    /** {@code #RRGGBB} 形式的颜色，默认灰色 */
    private String color = "#607D8B";

    public Tag() {
    }

    public Tag(String name) {
        this.name = name;
    }

    public Tag(String name, String color) {
        this.name = name;
        this.color = color;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = color;
    }

    /** 把 {@code #RRGGBB} 解析为 Color；非法值退回灰色而不是抛异常 */
    public Color toAwtColor() {
        try {
            return Color.decode(color == null ? "#607D8B" : color);
        } catch (NumberFormatException e) {
            return new Color(0x60, 0x7D, 0x8B);
        }
    }

    @Override
    public String toString() {
        return name == null ? "" : name;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Tag other)) {
            return false;
        }
        return Objects.equals(name, other.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name);
    }
}
