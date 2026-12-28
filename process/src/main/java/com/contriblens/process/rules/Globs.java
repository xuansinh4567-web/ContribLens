package com.contriblens.process.rules;

import java.util.List;
import java.util.regex.Pattern;

/** Glob kiểu {@code **}/{@code *}/{@code ?} trên đường dẫn và tên nhánh. */
public final class Globs {

    private Globs() {
    }

    public static Pattern compile(String glob) {
        StringBuilder re = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                    boolean slash = i + 2 < glob.length() && glob.charAt(i + 2) == '/';
                    re.append(slash ? "(?:.*/)?" : ".*");
                    i += slash ? 2 : 1;
                } else {
                    re.append("[^/]*");
                }
            } else if (c == '?') {
                re.append("[^/]");
            } else {
                re.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return Pattern.compile(re.toString());
    }

    public static List<Pattern> compile(List<String> globs) {
        return globs.stream().map(Globs::compile).toList();
    }

    public static boolean any(List<Pattern> globs, String path) {
        return globs.stream().anyMatch(g -> TeamPatterns.matches(g, path));
    }
}
