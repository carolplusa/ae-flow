package com.aeflowmonitor.service;

import com.aeflowmonitor.data.LogicalAeKey;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 黑名单匹配器，带 AEKey 级缓存。
 *
 * 关键规则：
 * - 缓存失效唯一触发条件：黑名单配置被修改（reload / setEntries）。
 * - 匹配失败的规则语法不影响 AE2 原逻辑：记录日志后继续匹配其他规则。
 */
public final class BlacklistMatcher {

    private List<BlacklistEntry> entries = new ArrayList<>();
    private final Map<LogicalAeKey, Boolean> cache = new HashMap<>();
    private boolean cacheValid;
    private final Map<String, Pattern> regexCache = new HashMap<>();

    /** 热编辑黑名单后调用；这是唯一允许清空缓存的地方。 */
    public void reload(final List<BlacklistEntry> newEntries) {
        this.entries = new ArrayList<>(newEntries);
        invalidateCache();
    }

    public void invalidateCache() {
        cache.clear();
        regexCache.clear();
        cacheValid = true;
    }

    public boolean isBlacklisted(final LogicalAeKey key) {
        if (!cacheValid) {
            cache.clear();
            regexCache.clear();
            cacheValid = true;
        }
        return cache.computeIfAbsent(key, this::matchWithoutCache);
    }

    private boolean matchWithoutCache(final LogicalAeKey key) {
        for (final BlacklistEntry entry : entries) {
            switch (entry.getType()) {
                case ITEM_ID -> {
                    if (key.getRegistryName().equals(entry.getPattern())) {
                        return true;
                    }
                }
                case WILDCARD -> {
                    if (wildcardMatch(key.getRegistryName(), entry.getPattern())) {
                        return true;
                    }
                }
                case REGEX -> {
                    // 正则统一缓存编译结果（黑名单 reload / invalidate 时清空），避免每次匹配重编。
                    final Pattern p = regexCache.computeIfAbsent(entry.getPattern(), pat -> {
                        try {
                            return Pattern.compile(pat);
                        } catch (final PatternSyntaxException ex) {
                            return null;
                        }
                    });
                    if (p != null && p.matcher(key.getRegistryName()).find()) {
                        return true;
                    }
                }
                case TAG -> {
                    if (tagMatches(key, entry.getPattern())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 真实 TAG 匹配：按 Minecraft 注册表判断 item/fluid 是否属于该 tag，支持 #namespace:name 写法。 */
    private static boolean tagMatches(final LogicalAeKey key, final String patternRaw) {
        String pattern = patternRaw;
        if (pattern.startsWith("#")) {
            pattern = pattern.substring(1);
        }
        final ResourceLocation tagId = ResourceLocation.tryParse(pattern);
        final ResourceLocation registryId = ResourceLocation.tryParse(key.getRegistryName());
        if (tagId == null || registryId == null) {
            return false;
        }
        if (key.getType() == LogicalAeKey.KeyType.FLUID) {
            final Fluid fluid = BuiltInRegistries.FLUID.get(registryId);
            if (fluid == null) {
                return false;
            }
            return BuiltInRegistries.FLUID.getTag(TagKey.create(Registries.FLUID, tagId))
                    .map(tags -> tags.stream().anyMatch(holder -> holder.value() == fluid))
                    .orElse(false);
        }
        final net.minecraft.world.item.Item item = BuiltInRegistries.ITEM.get(registryId);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return false;
        }
        return BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, tagId))
                .map(tags -> tags.stream().anyMatch(holder -> holder.value() == item))
                .orElse(false);
    }

    private static boolean wildcardMatch(final String text, final String pattern) {
        final String regex = pattern.replace(".", "\\.").replace("*", ".*");
        return Pattern.compile("^" + regex + "$").matcher(text).find();
    }
}
