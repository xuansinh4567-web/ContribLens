package com.contriblens.core.analysis;

import java.util.regex.Pattern;

/** Dòng nào được tính khi đo code còn sống ở bản cuối. */
final class Survival {

    /** Dòng trống, chỉ có dấu ngoặc/dấu chấm phẩy, hoặc chỉ là comment. */
    private static final Pattern TRIVIAL = Pattern.compile(
            "^\\s*(?:[{}()\\[\\];,]+\\s*)*(?:(?://|#|/\\*|\\*/|\\*|<!--|-->).*)?$");

    private Survival() {
    }

    static boolean counts(String line) {
        return !TRIVIAL.matcher(line).matches();
    }
}
