package com.aeflowmonitor.service;

/**
 * 黑名单条目：支持 ITEM_ID / TAG / WILDCARD / REGEX 四种匹配方式。
 *
 * 缓存规则：匹配结果按 LogicalAeKey 缓存；只有黑名单配置被修改后才允许清缓存。
 * 本类只负责保存一条规则，实际匹配由 BlacklistMatcher 完成。
 */
public final class BlacklistEntry {

    public enum MatchType {
        ITEM_ID,
        TAG,
        WILDCARD,
        REGEX
    }

    private final MatchType type;
    private final String pattern;

    public BlacklistEntry(final MatchType type, final String pattern) {
        this.type = type;
        this.pattern = pattern;
    }

    public MatchType getType() {
        return type;
    }

    public String getPattern() {
        return pattern;
    }

    @Override
    public String toString() {
        return type + ":" + pattern;
    }
}