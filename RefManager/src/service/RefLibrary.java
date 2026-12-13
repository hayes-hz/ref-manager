package service;

import db.CollectionDao;
import db.DatabaseManager;
import db.EntryDao;
import db.ImportLogDao;
import db.TagDao;
import model.BibEntry;
import model.Collection;
import model.Tag;
import parser.BibTeXParser;
import parser.CitationKeyGenerator;
import search.DuplicateFinder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文献库（内存中的数据源，MVC 里的 Model 层门面）。
 * <p>
 * <b>核心设计：内存为主、数据库为辅。</b>
 * 界面操作（新增、编辑、删除、导入）永远先改内存里的 {@code List<BibEntry>}，
 * 再尽力同步到数据库；同步失败只在状态栏提示，不阻断操作。这样做换来两个好处：
 * <ol>
 *   <li><b>响应快</b>：表格刷新、检索、排序全部在内存完成，没有网络往返；</li>
 *   <li><b>可用性强</b>：没有数据库时，导入 .bib、编辑条目、生成引用、画统计图
 *       这些功能一个都不少——数据库只是「让数据活到下次启动」的增强项。</li>
 * </ol>
 * <p>
 * <b>为什么要有这个门面？</b> 如果让每个 Swing 面板自己去调 DAO、自己去维护列表，
 * 很快就会出现「A 面板删了条目、B 面板还在显示它」这类不一致。
 * 把全部状态收口到 RefLibrary，界面只通过它读写，再配合
 * {@code RefLibrary.LibraryListener} 做变更广播，视图之间就不会走散。
 */
public class RefLibrary {

    /** 数据变更监听器：界面注册后，任何增删改都会得到通知并刷新 */
    public interface LibraryListener {
        void onLibraryChanged();
    }

    /** 导入结果统计 */
    public record ImportResult(String source, int total, int inserted, int merged, int failed) {
        /** 生成给用户看的一句话摘要 */
        public String describe() {
            return String.format("导入 %s：解析 %d 条，新增 %d 条，合并重复 %d 条，失败 %d 条",
                    source, total, inserted, merged, failed);
        }
    }

    /** 字段名 → 中文名，用于把合并明细翻译成用户看得懂的提示 */
    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("title", "标题"), Map.entry("author", "作者"), Map.entry("year", "年份"),
            Map.entry("journal", "期刊"), Map.entry("booktitle", "会议名"),
            Map.entry("volume", "卷"), Map.entry("number", "期"), Map.entry("pages", "页码"),
            Map.entry("doi", "DOI"), Map.entry("url", "URL"), Map.entry("abstract", "摘要"),
            Map.entry("keywords", "关键词"), Map.entry("publisher", "出版社"),
            Map.entry("school", "学校"), Map.entry("file", "PDF 路径"), Map.entry("note", "笔记"));

    private final EntryDao entryDao = new EntryDao();
    private final CollectionDao collectionDao = new CollectionDao();
    private final TagDao tagDao = new TagDao();
    private final ImportLogDao importLogDao = new ImportLogDao();
    private final DuplicateFinder duplicateFinder = new DuplicateFinder();

    private final List<BibEntry> entries = new ArrayList<>();
    private final List<Collection> collections = new ArrayList<>();
    private final List<Tag> tags = new ArrayList<>();
    private final List<LibraryListener> listeners = new ArrayList<>();

    private boolean usingSampleData;
    private String statusMessage = "";

    public RefLibrary() {
        load();
    }

    // ================================================================= 载入

    /**
     * 载入数据。
     * <p>
     * 决策链：<b>数据库可用且已有数据</b> → 用库里的；<b>数据库可用但表是空的</b> →
     * 把内置示例写进去再读回（这样用户一启动就有东西可玩，第二次启动数据还在）；
     * <b>数据库不可用</b> → 直接用内置示例，并置 {@code usingSampleData} 标志，
     * 界面上会提示「当前为示例数据（未连接数据库）」。
     */
    public void load() {
        entries.clear();
        collections.clear();
        tags.clear();
        usingSampleData = false;

        DatabaseManager.getInstance().initialize();

        if (DatabaseManager.getInstance().isAvailable()) {
            List<BibEntry> dbEntries = entryDao.findAll();
            if (dbEntries.isEmpty()) {
                seedDatabase();
                dbEntries = entryDao.findAll();
            }
            if (collectionDao.findAll().isEmpty()) {
                seedCollectionRows();
            }
            if (tagDao.findAll().isEmpty()) {
                seedTagRows();
            }
            entries.addAll(dbEntries);
            collections.addAll(collectionDao.findAll());
            tags.addAll(tagDao.findAll());
            statusMessage = "已连接数据库 refmanager，共 " + entries.size() + " 条文献";
            if (entries.isEmpty()) {
                // 建库成功但写入失败（权限等）时，仍退回示例数据，保证界面不空
                loadSample();
            }
        } else {
            loadSample();
            statusMessage = "未连接数据库，当前为内置示例数据（功能均可正常使用）";
        }
        fireChanged();
    }

    private void loadSample() {
        usingSampleData = true;
        entries.addAll(SampleLibrary.entries());
        collections.addAll(SampleLibrary.collections());
        tags.addAll(SampleLibrary.tags());
        assignCitationKeys();
    }

    /**
     * 首次连接数据库时把示例数据落库。
     * <p>
     * 注意这里<b>只写库、不碰内存列表</b>：内存列表统一由 {@link #load()} 读取后填充，
     * 避免出现「种子数据被加了两遍」这种重复条目。
     */
    private void seedDatabase() {
        List<BibEntry> sample = SampleLibrary.entries();
        entryDao.insertAll(sample);
        seedCollectionRows();
        seedTagRows();
        System.out.println("[数据] 首次运行，已写入 " + sample.size() + " 条示例文献");
    }

    private void seedCollectionRows() {
        for (Collection c : SampleLibrary.collections()) {
            collectionDao.insert(c);
        }
    }

    private void seedTagRows() {
        for (Tag tag : SampleLibrary.tags()) {
            tagDao.create(tag.getName(), tag.getColor());
        }
    }

    // ================================================================= 条目操作

    public List<BibEntry> getEntries() {
        return entries;
    }

    public List<Collection> getCollections() {
        return collections;
    }

    public List<Tag> getTags() {
        return tags;
    }

    public boolean isUsingSampleData() {
        return usingSampleData;
    }

    public boolean isDatabaseAvailable() {
        return DatabaseManager.getInstance().isAvailable();
    }

    public String getStatusMessage() {
        return statusMessage;
    }

    public void setStatusMessage(String statusMessage) {
        this.statusMessage = statusMessage;
    }

    /** 新增条目：补全引用键后入库 */
    public boolean addEntry(BibEntry entry) {
        ensureCitationKey(entry);
        entries.add(entry);
        if (DatabaseManager.getInstance().isAvailable()) {
            long id = entryDao.insert(entry);
            if (id < 0) {
                statusMessage = "警告：条目已加入界面，但写入数据库失败";
            }
        }
        syncTags(entry);
        fireChanged();
        return true;
    }

    /** 批量新增（导入用），一次事务写库 */
    public int addEntries(List<BibEntry> newEntries) {
        if (newEntries.isEmpty()) {
            return 0;
        }
        Set<String> keys = allCitationKeys();
        for (BibEntry entry : newEntries) {
            if (entry.getCitationKey().isBlank()) {
                entry.setCitationKey(CitationKeyGenerator.generateUnique(entry, keys));
            }
            keys.add(entry.getCitationKey());
        }
        entries.addAll(newEntries);
        if (DatabaseManager.getInstance().isAvailable()) {
            int written = entryDao.insertAll(newEntries);
            if (written < newEntries.size()) {
                statusMessage = "警告：部分条目写入数据库失败（" + written + "/"
                        + newEntries.size() + "）";
            }
        }
        for (BibEntry entry : newEntries) {
            syncTags(entry);
        }
        fireChanged();
        return newEntries.size();
    }

    /** 更新条目：内存里替换同一位置的副本，再写库 */
    public boolean updateEntry(BibEntry entry) {
        if (entry.getCitationKey().isBlank()) {
            ensureCitationKey(entry);
        }
        int index = indexOf(entry);
        if (index >= 0) {
            entries.set(index, entry);
        }
        if (DatabaseManager.getInstance().isAvailable() && entry.getId() != null) {
            if (!entryDao.update(entry)) {
                statusMessage = "警告：条目已更新界面显示，但写回数据库失败";
            }
        } else if (DatabaseManager.getInstance().isAvailable()) {
            entryDao.insert(entry);
        }
        syncTags(entry);
        fireChanged();
        return true;
    }

    /** 删除条目 */
    public boolean deleteEntry(BibEntry entry) {
        entries.remove(entry);
        if (DatabaseManager.getInstance().isAvailable() && entry.getId() != null) {
            entryDao.delete(entry.getId());
        }
        fireChanged();
        return true;
    }

    /** 批量删除 */
    public int deleteEntries(List<BibEntry> targets) {
        int n = 0;
        for (BibEntry entry : targets) {
            if (entries.remove(entry)) {
                n++;
                if (DatabaseManager.getInstance().isAvailable() && entry.getId() != null) {
                    entryDao.delete(entry.getId());
                }
            }
        }
        fireChanged();
        return n;
    }

    /** 清空并恢复内置示例（「重置示例库」菜单项） */
    public void resetToSample() {
        entries.clear();
        if (DatabaseManager.getInstance().isAvailable()) {
            entryDao.deleteAll();
        }
        loadSample();
        statusMessage = "已重置为内置示例数据";
        fireChanged();
    }

    // ================================================================= 导入

    /**
     * 导入一个 .bib 文件。
     * <p>
     * 流程：解析 → 逐条补引用键 → 与现有条目做重复检测 → 重复的走字段合并、
     * 不重复的进新增列表 → 一次性写库 → 记导入日志。
     * 解析过程中单条出错不影响其它条目（解析器把它记进 warnings）。
     */
    public ImportResult importBibFile(Path file) throws IOException {
        BibTeXParser parser = new BibTeXParser();
        List<BibEntry> parsed = parser.parseFile(file);
        int failed = Math.max(0, parser.getWarnings().size() - parsed.size());
        int inserted = 0;
        int merged = 0;

        Set<String> keys = allCitationKeys();
        List<BibEntry> toInsert = new ArrayList<>();
        for (BibEntry candidate : parsed) {
            if (candidate.getCitationKey().isBlank()) {
                candidate.setCitationKey(CitationKeyGenerator.generateUnique(candidate, keys));
            }
            keys.add(candidate.getCitationKey());

            BibEntry existing = findDuplicateOf(candidate);
            if (existing != null) {
                DuplicateFinder.mergeInto(existing, candidate);
                if (DatabaseManager.getInstance().isAvailable() && existing.getId() != null) {
                    entryDao.update(existing);
                }
                merged++;
            } else {
                toInsert.add(candidate);
            }
        }
        inserted = addEntries(toInsert);
        importLogDao.record(file.getFileName().toString(), parsed.size(), inserted, merged);
        statusMessage = String.format("导入完成：新增 %d 条，合并 %d 条", inserted, merged);
        fireChanged();
        return new ImportResult(file.getFileName().toString(), parsed.size(), inserted, merged, failed);
    }

    /** 直接解析一段 BibTeX 文本（界面上「粘贴文本导入」用） */
    public List<BibEntry> parseText(String bibTeX) {
        BibTeXParser parser = new BibTeXParser();
        return parser.parse(bibTeX);
    }

    // ================================================================= 去重

    public List<DuplicateFinder.DuplicateGroup> findDuplicates() {
        return duplicateFinder.findDuplicates(entries);
    }

    /** 调整去重时的标题相似度阈值（严格 0.98 / 标准 0.92 / 宽松 0.85） */
    public void setDuplicateThreshold(double threshold) {
        duplicateFinder.setSimilarityThreshold(threshold);
    }

    public double getDuplicateThreshold() {
        return duplicateFinder.getSimilarityThreshold();
    }

    /**
     * 合并一组重复条目：把重复项的信息并进主条目，然后删除重复项。
     *
     * @return 合并了哪些字段的描述文本
     */
    public String mergeGroup(DuplicateFinder.DuplicateGroup group) {
        List<String> details = new ArrayList<>();
        for (BibEntry duplicate : group.duplicates) {
            List<String> merged = DuplicateFinder.mergeInto(group.primary, duplicate);
            if (!merged.isEmpty()) {
                details.addAll(merged);
            }
        }
        updateEntry(group.primary);
        deleteEntries(group.duplicates);
        String description = DuplicateFinder.describeMerge(FIELD_LABELS, details);
        statusMessage = "已合并 " + group.size() + " 条重复文献，补充字段：" + description;
        fireChanged();
        return description;
    }

    /** 一键合并全部重复组 */
    public int mergeAllDuplicates() {
        List<DuplicateFinder.DuplicateGroup> groups = findDuplicates();
        int removed = 0;
        for (DuplicateFinder.DuplicateGroup group : groups) {
            mergeGroupWithoutFire(group);
            removed += group.duplicates.size();
        }
        statusMessage = "已合并 " + groups.size() + " 组重复，共删除 " + removed + " 条冗余记录";
        fireChanged();
        return removed;
    }

    private void mergeGroupWithoutFire(DuplicateFinder.DuplicateGroup group) {
        for (BibEntry duplicate : group.duplicates) {
            DuplicateFinder.mergeInto(group.primary, duplicate);
        }
        updateEntryWithoutFire(group.primary);
        for (BibEntry duplicate : group.duplicates) {
            entries.remove(duplicate);
            if (DatabaseManager.getInstance().isAvailable() && duplicate.getId() != null) {
                entryDao.delete(duplicate.getId());
            }
        }
    }

    private void updateEntryWithoutFire(BibEntry entry) {
        int index = indexOf(entry);
        if (index >= 0) {
            entries.set(index, entry);
        }
        if (DatabaseManager.getInstance().isAvailable() && entry.getId() != null) {
            entryDao.update(entry);
        }
    }

    /** 找出与给定条目重复的已有条目；没有返回 null */
    public BibEntry findDuplicateOf(BibEntry candidate) {
        for (BibEntry existing : entries) {
            if (duplicateFinder.duplicateReason(existing, candidate) != null) {
                return existing;
            }
        }
        return null;
    }

    // ================================================================= 分组与标签

    public long createCollection(String name, Long parentId) {
        Collection c = new Collection(name, parentId);
        c.setSortOrder(collections.size() + 1);
        long id = -1;
        if (DatabaseManager.getInstance().isAvailable()) {
            id = collectionDao.insert(c);
            c.setId(id);
            collections.add(c);
        } else {
            c.setId((long) (collections.size() + 1));
            collections.add(c);
        }
        fireChanged();
        return id;
    }

    public boolean deleteCollection(Collection collection) {
        collections.remove(collection);
        if (DatabaseManager.getInstance().isAvailable() && collection.getId() != null) {
            collectionDao.delete(collection.getId());
        }
        for (BibEntry entry : entries) {
            entry.getCollectionIds().remove(collection.getId());
        }
        fireChanged();
        return true;
    }

    public void createTag(String name) {
        if (name == null || name.isBlank()) {
            return;
        }
        for (Tag t : tags) {
            if (t.getName().equalsIgnoreCase(name.trim())) {
                return;
            }
        }
        Tag tag = new Tag(name.trim(), TagDao.defaultColorFor(name.trim()));
        if (DatabaseManager.getInstance().isAvailable()) {
            long id = tagDao.create(tag.getName(), tag.getColor());
            tag.setId(id);
        }
        tags.add(tag);
        fireChanged();
    }

    public void deleteTag(Tag tag) {
        tags.remove(tag);
        for (BibEntry entry : entries) {
            entry.removeTag(tag.getName());
            if (DatabaseManager.getInstance().isAvailable() && entry.getId() != null) {
                entryDao.update(entry);
            }
        }
        if (DatabaseManager.getInstance().isAvailable()) {
            tagDao.delete(tag.getName());
        }
        fireChanged();
    }

    /** 把标签集合同步进「标签字典」，保证界面上新增标签能立刻出现 */
    private void syncTags(BibEntry entry) {
        for (String name : entry.getTags()) {
            boolean found = false;
            for (Tag t : tags) {
                if (t.getName().equalsIgnoreCase(name)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                tags.add(new Tag(name, TagDao.defaultColorFor(name)));
            }
        }
    }

    // ================================================================= 引用键

    /** 为一个或多个条目补全空的引用键（界面上的「生成引用键」按钮） */
    public int assignCitationKeys() {
        Set<String> keys = allCitationKeys();
        int n = 0;
        for (BibEntry entry : entries) {
            if (entry.getCitationKey().isBlank()) {
                entry.setCitationKey(CitationKeyGenerator.generateUnique(entry, keys));
                keys.add(entry.getCitationKey());
                n++;
            }
        }
        return n;
    }

    /** 强制为指定条目重新生成引用键 */
    public String regenerateCitationKey(BibEntry entry) {
        Set<String> keys = allCitationKeys();
        keys.remove(entry.getCitationKey());
        String key = CitationKeyGenerator.generateUnique(entry, keys);
        entry.setCitationKey(key);
        return key;
    }

    private void ensureCitationKey(BibEntry entry) {
        if (entry.getCitationKey() == null || entry.getCitationKey().isBlank()) {
            entry.setCitationKey(CitationKeyGenerator.generateUnique(entry, allCitationKeys()));
        }
    }

    private Set<String> allCitationKeys() {
        Set<String> keys = new LinkedHashSet<>();
        for (BibEntry entry : entries) {
            if (!entry.getCitationKey().isBlank()) {
                keys.add(entry.getCitationKey());
            }
        }
        return keys;
    }

    // ================================================================= 监听

    public void addListener(LibraryListener listener) {
        listeners.add(listener);
    }

    public void fireChanged() {
        for (LibraryListener listener : listeners) {
            listener.onLibraryChanged();
        }
    }

    private int indexOf(BibEntry entry) {
        for (int i = 0; i < entries.size(); i++) {
            BibEntry current = entries.get(i);
            if (current == entry) {
                return i;
            }
            if (entry.getId() != null && entry.getId().equals(current.getId())) {
                return i;
            }
        }
        return -1;
    }
}
