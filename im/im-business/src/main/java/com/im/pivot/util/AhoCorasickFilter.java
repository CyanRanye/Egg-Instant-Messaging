package com.im.pivot.util;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Aho-Corasick 多模式匹配敏感词过滤器
 * 将敏感词集合构建成一棵 Trie，并在其上补充 fail 指针（失配指针）。
 * 匹配时单次扫描文本即可命中全部敏感词，时间复杂度 O(n + m)（n=文本长度，m=命中数），
 * 远优于对每个敏感词逐个做子串匹配的 O(n * k)（k=词数）朴素方案
 * 实现要点：
 *   Trie 节点用 {@link HashMap} 存储子边，天然适配中文字符（按字符级匹配，无需分词）
 *   根节点 fail 指向自身；BFS 逐层构造 fail 指针，保证对任意前缀都能回退到最长可匹配后缀
 *   扫描时一旦某字符失配，沿 fail 链逐级回退，可复用在已有匹配上追加字符，实现单趟匹配全部敏感词
 *   命中词整体遮盖，重叠/嵌套时优先取最长词，避免遮盖后二次产生可读内容
 *
 */
public class AhoCorasickFilter {

    /** Trie 节点 */
    private static final class Node {
        /** 子节点表：字符 -> 节点 */
        final Map<Character, Node> children = new HashMap<>();
        /** 失配指针：当前节点分支匹配失败时跳转的节点 */
        Node fail;
        /**
         * 以该节点为终点时能命中的最长敏感词长度；0 表示该位置无命中。
         * 注意不能直接用「路径长度」：经 fail 链命中时，命中的是后缀词，
         * 其长度与当前节点的路径长度无关（否则会多遮前缀）。
         */
        int matchedLength;
    }

    private final Node root = new Node();

    public AhoCorasickFilter() {
        // 根节点 fail 指向自身
        root.fail = root;
    }

    /**
     * 构建基于给定敏感词集合的自动机（须在匹配前调用）。
     * 支持增量追加：重复调用会在已有 Trie 上继续插入并重建 fail 指针。
     */
    public void build(List<String> words) {
        if (words == null || words.isEmpty()) {
            return;
        }
        for (String word : words) {
            if (word == null || word.isEmpty()) {
                continue;
            }
            insert(word);
        }
        buildFailPointers();
    }

    private void insert(String word) {
        Node cur = root;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            cur = cur.children.computeIfAbsent(c, k -> new Node());
        }
        cur.matchedLength = word.length();
    }

    /**
     * BFS 构造 fail 指针：
     * 对每个节点，failsNode = fail(父节点) 沿链回溯，跳到第一个拥有相同子边的节点。
     * 根节点的直接子节点 fail 指向根（因为单字符前缀无真后缀）。
     */
    private void buildFailPointers() {
        Deque<Node> queue = new ArrayDeque<>();
        for (Node child : root.children.values()) {
            child.fail = root;
            queue.offer(child);
        }
        while (!queue.isEmpty()) {
            Node cur = queue.poll();
            cur.children.forEach((c, next) -> {
                Node f = cur.fail;
                while (f != root && !f.children.containsKey(c)) {
                    f = f.fail;
                }
                Node target = f.children.get(c);
                next.fail = (target != null && target != next) ? target : root;
                // fail 链上有命中时，继承命中词「自身长度」，而不是当前节点的 depth，
                // 否则会把不属于该词的前缀一起遮掉（如 ["bc","abcd"] + "abc" 误遮成 "***"）
                if (next.fail.matchedLength > 0) {
                    next.matchedLength = Math.max(next.matchedLength, next.fail.matchedLength);
                }
                queue.offer(next);
            });
        }
    }

    /**
     * 扫描文本，将所有命中的敏感词替换为等长 '*'(mask)。
     * 重叠/嵌套命中统一按最长词回填，避免二次扫描产生新的可读内容。
     *
     * @return 过滤后的文本
     */
    public String filter(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        char[] chars = text.toCharArray();
        boolean[] mask = new boolean[chars.length];
        Node state = root;
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            // 沿 fail 链找到能匹配 c 的状态（或回到根）
            while (state != root && !state.children.containsKey(c)) {
                state = state.fail;
            }
            Node next = state.children.get(c);
            if (next != null) {
                state = next;
                // 从当前匹配终点沿 fail 链冒泡，把最长词整体遮盖
                Node hit = state;
                while (hit != root) {
                    if (hit.matchedLength > 0) {
                        int len = hit.matchedLength;
                        for (int j = i - len + 1; j <= i; j++) {
                            mask[j] = true;
                        }
                    }
                    hit = hit.fail;
                }
            } else {
                state = root;
            }
        }
        for (int i = 0; i < chars.length; i++) {
            if (mask[i]) {
                chars[i] = '*';
            }
        }
        return new String(chars);
    }

    /**
     * 判断文本是否包含任意敏感词。
     */
    public boolean contains(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        Node state = root;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            while (state != root && !state.children.containsKey(c)) {
                state = state.fail;
            }
            Node next = state.children.get(c);
            if (next != null) {
                state = next;
                Node hit = state;
                while (hit != root) {
                    if (hit.matchedLength > 0) {
                        return true;
                    }
                    hit = hit.fail;
                }
            } else {
                state = root;
            }
        }
        return false;
    }
}