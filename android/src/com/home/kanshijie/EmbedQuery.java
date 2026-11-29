package com.home.kanshijie;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 校验 web/tv.html 生成的原始查询串，避免两套 URL 解析对分集的理解不一致。 */
final class EmbedQuery {
    private static final Pattern QUERY = Pattern.compile(
            "bvid=(BV[0-9A-Za-z]{10})(?:&p=([1-9][0-9]{0,8}))?"
            + "&high_quality=1&danmaku=0&autoplay=[01]&as_wide=1(?:&t=[0-9]{1,9})?");

    static String catalogKey(String bvid, int page) {
        return bvid + ":" + page;
    }

    static String catalogKey(String rawQuery) {
        if (rawQuery == null) return null;
        Matcher match = QUERY.matcher(rawQuery);
        if (!match.matches()) return null;
        return catalogKey(match.group(1), match.group(2) == null ? 1 : Integer.parseInt(match.group(2)));
    }

    private EmbedQuery() {}
}
