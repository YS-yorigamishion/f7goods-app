package com.f7goods.agg;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 视频屏蔽规则模型（item 24）。
 *
 * <p>所有规则都存在 {@code SharedPreferences("agg")} 里，键名保持向后兼容：
 * 老版本只有 {@code blockWords / blockTitleWords / blockAi}，这里用版本化迁移把
 * 老的「单机,破解」默认词拆成独立的「默认屏蔽」开关，其余关键词原样保留。</p>
 *
 * <p>过滤只作用于「已加载的完整列表」，不重新请求；同一个 {@link #evaluate(Video)}
 * 同时供列表过滤和「查看已屏蔽」使用，保证两处判定一致。命中优先级：
 * 作者 &gt; 标签 &gt; 关键词 &gt; AI &gt; 默认规则；临时白名单优先于所有规则。</p>
 */
final class BlockRules {

    static final String KEY_ANY = "blockWords";
    static final String KEY_TITLE = "blockTitleWords";
    static final String KEY_AI = "blockAi";
    static final String KEY_DEFAULTS = "blockDefaults";
    static final String KEY_TAGS = "blockTags";
    static final String KEY_AUTHORS = "blockAuthors";
    static final String KEY_WHITELIST = "blockWhitelist";
    static final String KEY_TIP_SHOWN = "blockTipShown";
    static final String KEY_SCHEMA = "blockSchemaVersion";
    static final int SCHEMA = 2;

    private static final String[] DEFAULT_WORDS = {"单机", "破解"};
    private static final String AUTHOR_SEP = "\u0001";

    static final int NONE = 0;
    static final int TYPE_AUTHOR = 1;
    static final int TYPE_TAG = 2;
    static final int TYPE_KEYWORD_ANY = 3;
    static final int TYPE_KEYWORD_TITLE = 4;
    static final int TYPE_AI = 5;
    static final int TYPE_DEFAULT = 6;

    static final class Author {
        final String mid;
        final String name;

        Author(String mid, String name) {
            String m = mid == null ? "" : mid.trim();
            // B 站接口在个别条目上会给 mid=0，当成「没有 mid」，避免误匹配
            this.mid = "0".equals(m) || "null".equalsIgnoreCase(m) ? "" : m;
            this.name = name == null ? "" : name.trim();
        }

        String key() {
            return mid + AUTHOR_SEP + name;
        }

        String display() {
            if (name.isEmpty()) return mid.isEmpty() ? "未知作者" : "mid " + mid;
            if (mid.isEmpty()) return name;
            return name + "（mid " + mid + "）";
        }

        boolean sameAs(Author other) {
            return other != null && mid.equals(other.mid) && name.equals(other.name);
        }
    }

    /** 一次判定结果：被屏蔽时带原因，供「查看已屏蔽」直接展示。 */
    static final class Decision {
        final MainActivity.Video video;
        final int type;
        final String detail;
        final Author author;

        Decision(MainActivity.Video video, int type, String detail, Author author) {
            this.video = video;
            this.type = type;
            this.detail = detail == null ? "" : detail;
            this.author = author;
        }

        boolean blocked() {
            return type != NONE;
        }

        String reason() {
            switch (type) {
                case TYPE_AUTHOR:
                    return "作者 " + (author == null ? detail : author.display());
                case TYPE_TAG:
                    return "标签 " + detail;
                case TYPE_KEYWORD_ANY:
                    return "关键词 " + detail;
                case TYPE_KEYWORD_TITLE:
                    return "关键词（仅标题） " + detail;
                case TYPE_AI:
                    return "AI 内容";
                case TYPE_DEFAULT:
                    return "默认规则 " + detail;
                default:
                    return "";
            }
        }
    }

    private final SharedPreferences sp;
    private boolean blockAi = true;
    private boolean blockDefaults = true;
    private boolean tipShown = false;
    private String[] keywordsAny = new String[0];
    private String[] keywordsTitle = new String[0];
    private final Set<String> tags = new LinkedHashSet<>();
    private final List<Author> authors = new ArrayList<>();
    private final Set<String> whitelist = new LinkedHashSet<>();

    BlockRules(SharedPreferences sp) {
        this.sp = sp;
    }

    /** 老配置迁移：只在第一次运行时执行，读不到老值就用老键兜底。 */
    void ensureMigrated() {
        if (sp.getInt(KEY_SCHEMA, 0) >= SCHEMA) {
            reload();
            return;
        }
        boolean legacyHas = sp.contains(KEY_ANY);
        String legacyAny = sp.getString(KEY_ANY, "");
        boolean hadSingle = false;
        boolean hadCrack = false;
        List<String> kept = new ArrayList<>();
        for (String word : split(legacyAny)) {
            if ("单机".equals(word)) {
                hadSingle = true;
            } else if ("破解".equals(word)) {
                hadCrack = true;
            } else {
                kept.add(word);
            }
        }
        // 老版本首启会自动写入「单机,破解」；只有这两词都在（或压根没有老键）时才认为
        // 「默认屏蔽」是开着的，用户手动删过的保持关闭，避免迁移后凭空多屏蔽内容。
        boolean defaults = !legacyHas || (hadSingle && hadCrack);
        SharedPreferences.Editor e = sp.edit();
        e.putString(KEY_ANY, join(kept, ","));
        if (!sp.contains(KEY_TITLE)) e.putString(KEY_TITLE, "");
        if (!sp.contains(KEY_AI)) e.putBoolean(KEY_AI, true);
        if (!sp.contains(KEY_DEFAULTS)) e.putBoolean(KEY_DEFAULTS, defaults);
        if (!sp.contains(KEY_TAGS)) e.putString(KEY_TAGS, "");
        if (!sp.contains(KEY_AUTHORS)) e.putString(KEY_AUTHORS, "");
        if (!sp.contains(KEY_WHITELIST)) e.putString(KEY_WHITELIST, "");
        if (!sp.contains(KEY_TIP_SHOWN)) e.putBoolean(KEY_TIP_SHOWN, false);
        e.putInt(KEY_SCHEMA, SCHEMA);
        e.apply();
        reload();
    }

    void reload() {
        blockAi = sp.getBoolean(KEY_AI, true);
        blockDefaults = sp.getBoolean(KEY_DEFAULTS, true);
        tipShown = sp.getBoolean(KEY_TIP_SHOWN, false);
        keywordsAny = split(sp.getString(KEY_ANY, ""));
        keywordsTitle = split(sp.getString(KEY_TITLE, ""));
        tags.clear();
        for (String tag : splitLines(sp.getString(KEY_TAGS, ""))) tags.add(tag);
        authors.clear();
        for (String line : splitLines(sp.getString(KEY_AUTHORS, ""))) {
            int at = line.indexOf(AUTHOR_SEP);
            Author a = at >= 0
                    ? new Author(line.substring(0, at), line.substring(at + 1))
                    : new Author("", line);
            if (!a.mid.isEmpty() || !a.name.isEmpty()) authors.add(a);
        }
        whitelist.clear();
        for (String id : splitLines(sp.getString(KEY_WHITELIST, ""))) {
            if (!id.isEmpty()) whitelist.add(id);
        }
    }

    // ================= 开关 / 增删 =================

    boolean isBlockAi() {
        return blockAi;
    }

    void setBlockAi(boolean value) {
        blockAi = value;
        sp.edit().putBoolean(KEY_AI, value).apply();
    }

    boolean isBlockDefaults() {
        return blockDefaults;
    }

    void setBlockDefaults(boolean value) {
        blockDefaults = value;
        sp.edit().putBoolean(KEY_DEFAULTS, value).apply();
    }

    boolean isTipShown() {
        return tipShown;
    }

    void markTipShown() {
        tipShown = true;
        sp.edit().putBoolean(KEY_TIP_SHOWN, true).apply();
    }

    Set<String> tags() {
        return tags;
    }

    List<Author> authors() {
        return authors;
    }

    String[] keywordsAny() {
        return keywordsAny.clone();
    }

    String[] keywordsTitle() {
        return keywordsTitle.clone();
    }

    String keywordsAnyText() {
        return join(keywordsAnyAsList(), ",");
    }

    String keywordsTitleText() {
        return join(keywordsTitleAsList(), ",");
    }

    private List<String> keywordsAnyAsList() {
        List<String> out = new ArrayList<>();
        for (String w : keywordsAny) out.add(w);
        return out;
    }

    private List<String> keywordsTitleAsList() {
        List<String> out = new ArrayList<>();
        for (String w : keywordsTitle) out.add(w);
        return out;
    }

    void saveKeywords(String any, String titleOnly) {
        sp.edit()
                .putString(KEY_ANY, any == null ? "" : any.trim())
                .putString(KEY_TITLE, titleOnly == null ? "" : titleOnly.trim())
                .apply();
        reload();
    }

    void addTag(String tag) {
        String t = clean(tag);
        if (t.isEmpty()) return;
        for (String existing : tags) {
            if (existing.equalsIgnoreCase(t)) return;
        }
        tags.add(t);
        persistTags();
    }

    void removeTag(String tag) {
        String t = clean(tag);
        for (String existing : new ArrayList<>(tags)) {
            if (existing.equalsIgnoreCase(t)) {
                tags.remove(existing);
                persistTags();
                return;
            }
        }
    }

    private void persistTags() {
        sp.edit().putString(KEY_TAGS, join(new ArrayList<>(tags), "\n")).apply();
    }

    void addAuthor(String mid, String name) {
        Author a = new Author(mid, name);
        if (a.mid.isEmpty() && a.name.isEmpty()) return;
        for (Author existing : authors) {
            if (existing.sameAs(a)) return;
        }
        authors.add(a);
        persistAuthors();
    }

    void removeAuthor(Author author) {
        if (author == null) return;
        for (Author existing : new ArrayList<>(authors)) {
            if (existing.sameAs(author) || existing.key().equalsIgnoreCase(author.key())) {
                authors.remove(existing);
                persistAuthors();
                return;
            }
        }
    }

    void removeAuthorByName(String name) {
        String n = clean(name);
        for (Author existing : new ArrayList<>(authors)) {
            if (existing.name.equalsIgnoreCase(n)) {
                authors.remove(existing);
                persistAuthors();
                return;
            }
        }
    }

    private void persistAuthors() {
        List<String> lines = new ArrayList<>();
        for (Author a : authors) lines.add(a.key());
        sp.edit().putString(KEY_AUTHORS, join(lines, "\n")).apply();
    }

    int whitelistSize() {
        return whitelist.size();
    }

    void addWhitelist(String id) {
        if (id == null || id.trim().isEmpty()) return;
        if (whitelist.add(id)) persistWhitelist();
    }

    void clearWhitelist() {
        whitelist.clear();
        persistWhitelist();
    }

    private void persistWhitelist() {
        sp.edit().putString(KEY_WHITELIST, join(new ArrayList<>(whitelist), "\n")).apply();
    }

    /** 清空全部规则：AI / 默认恢复默认开启，其余清空。 */
    void clearAll() {
        blockAi = true;
        blockDefaults = true;
        keywordsAny = new String[0];
        keywordsTitle = new String[0];
        tags.clear();
        authors.clear();
        whitelist.clear();
        sp.edit()
                .putBoolean(KEY_AI, true)
                .putBoolean(KEY_DEFAULTS, true)
                .putString(KEY_ANY, "")
                .putString(KEY_TITLE, "")
                .putString(KEY_TAGS, "")
                .putString(KEY_AUTHORS, "")
                .putString(KEY_WHITELIST, "")
                .apply();
    }

    /** 取消「查看已屏蔽」里那条命中规则（只取消命中的那一条，不动其它规则）。 */
    void removeRuleFor(Decision d) {
        if (d == null) return;
        switch (d.type) {
            case TYPE_AUTHOR:
                removeAuthor(d.author);
                break;
            case TYPE_TAG:
                removeTag(d.detail);
                break;
            case TYPE_KEYWORD_ANY:
                removeKeyword(KEY_ANY, d.detail);
                break;
            case TYPE_KEYWORD_TITLE:
                removeKeyword(KEY_TITLE, d.detail);
                break;
            case TYPE_AI:
                setBlockAi(false);
                break;
            case TYPE_DEFAULT:
                setBlockDefaults(false);
                break;
            default:
                break;
        }
    }

    private void removeKeyword(String key, String word) {
        List<String> left = new ArrayList<>();
        for (String w : split(sp.getString(key, ""))) {
            if (!w.equals(word)) left.add(w);
        }
        sp.edit().putString(key, join(left, ",")).apply();
        reload();
    }

    // ================= 判定 =================

    /** 单一判定入口：列表过滤与「查看已屏蔽」共用。 */
    Decision evaluate(MainActivity.Video v) {
        if (v == null) return new Decision(null, NONE, "", null);
        String id = v.id == null ? "" : v.id;
        if (!id.isEmpty() && whitelist.contains(id)) {
            return new Decision(v, NONE, "", null);
        }
        String title = v.title == null ? "" : v.title;
        String tagsText = v.tags == null ? "" : v.tags;
        String authorText = v.author == null ? "" : v.author;
        String typename = v.typename == null ? "" : v.typename;
        String titleTags = title + " " + tagsText;
        String full = titleTags + " " + authorText + " " + typename;

        for (Author a : authors) {
            if (matchesAuthor(a, v)) {
                return new Decision(v, TYPE_AUTHOR, a.display(), a);
            }
        }
        for (String tag : splitTags(tagsText)) {
            for (String stored : tags) {
                if (stored.equalsIgnoreCase(tag)) {
                    return new Decision(v, TYPE_TAG, tag, null);
                }
            }
        }
        for (String word : keywordsAny) {
            if (contains(full, word)) {
                return new Decision(v, TYPE_KEYWORD_ANY, word, null);
            }
        }
        for (String word : keywordsTitle) {
            if (contains(title, word)) {
                return new Decision(v, TYPE_KEYWORD_TITLE, word, null);
            }
        }
        if (blockAi && (isAiLike(full) || hasAiWord(titleTags))) {
            return new Decision(v, TYPE_AI, "AI", null);
        }
        if (blockDefaults) {
            for (String word : DEFAULT_WORDS) {
                if (contains(full, word)) {
                    return new Decision(v, TYPE_DEFAULT, word, null);
                }
            }
        }
        return new Decision(v, NONE, "", null);
    }

    private static boolean matchesAuthor(Author stored, MainActivity.Video v) {
        String mid = v.mid == null ? "" : v.mid.trim();
        if ("0".equals(mid) || "null".equalsIgnoreCase(mid)) mid = "";
        String name = v.author == null ? "" : v.author.trim();
        if (!stored.mid.isEmpty() && !mid.isEmpty()) {
            return stored.mid.equals(mid);
        }
        if (!stored.name.isEmpty() && !name.isEmpty()) {
            return stored.name.equalsIgnoreCase(name);
        }
        return false;
    }

    // ================= 工具 =================

    static String[] splitTags(String tags) {
        if (tags == null || tags.trim().isEmpty()) return new String[0];
        String[] parts = tags.split("[,，]");
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            String t = clean(p);
            if (!t.isEmpty()) out.add(t);
        }
        return out.toArray(new String[0]);
    }

    private static String[] split(String value) {
        if (value == null || value.trim().isEmpty()) return new String[0];
        String[] raw = value.split("[,\\s，、;；\\n]+");
        List<String> out = new ArrayList<>();
        for (String r : raw) {
            String t = clean(r);
            if (!t.isEmpty()) out.add(t);
        }
        return out.toArray(new String[0]);
    }

    /** 标签 / 作者 / 白名单按行存，行内允许有空格，不能用关键词的分隔符拆。 */
    private static String[] splitLines(String value) {
        if (value == null || value.trim().isEmpty()) return new String[0];
        String[] raw = value.split("\\r?\\n");
        List<String> out = new ArrayList<>();
        for (String r : raw) {
            String t = clean(r);
            if (!t.isEmpty()) out.add(t);
        }
        return out.toArray(new String[0]);
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }

    private static String join(List<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(s);
        }
        return sb.toString();
    }

    private static boolean contains(String haystack, String word) {
        if (haystack == null || word == null || word.isEmpty()) return false;
        return haystack.toLowerCase(Locale.ROOT).contains(word.toLowerCase(Locale.ROOT));
    }

    private static boolean hasAiWord(String text) {
        String s = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return java.util.regex.Pattern.compile("(^|[^a-z])ai([^a-z]|$)").matcher(s).find();
    }

    private static boolean isAiLike(String text) {
        String s = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return s.contains("ai绘画") || s.contains("ai画") || s.contains("ai翻唱")
                || s.contains("ai生成") || s.contains("ai视频") || s.contains("ai作画")
                || s.contains("ai配音") || s.contains("ai cover") || s.contains("suno")
                || s.contains("aigc") || s.contains("人工智能");
    }
}
