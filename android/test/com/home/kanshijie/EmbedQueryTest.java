package com.home.kanshijie;

public final class EmbedQueryTest {
    private static final String ID = "BV1234567890";
    private static final String SUFFIX = "&high_quality=1&danmaku=0&autoplay=1&as_wide=1";

    public static void main(String[] args) {
        String base = "bvid=" + ID;
        check(ID + ":1", base + SUFFIX);
        check(ID + ":2", base + "&p=2" + SUFFIX);
        check(ID + ":2", base + "&p=2" + SUFFIX.replace("autoplay=1", "autoplay=0") + "&t=21");
        check(null, base + "&p=2&p=3" + SUFFIX);
        check(null, base + "&p=2&%70=3" + SUFFIX);
        check(null, base + "&%70=2" + SUFFIX);
        check(null, base + "&p=%32" + SUFFIX);
        check(null, base + "&p=02" + SUFFIX);
        check(null, base + "&p=\u0662" + SUFFIX);
        check(null, base + "&p=0" + SUFFIX);
        check(null, base + "&page=2" + SUFFIX);
        check(null, base + "&cid=123" + SUFFIX);
        check(null, base + SUFFIX + "&bvid=" + ID);
        check(null, null);
    }

    private static void check(String expected, String input) {
        String actual = EmbedQuery.catalogKey(input);
        if ((expected == null && actual != null) || (expected != null && !expected.equals(actual))) {
            throw new AssertionError("播放器链接校验结果有误：" + input);
        }
    }

    private EmbedQueryTest() {}
}
