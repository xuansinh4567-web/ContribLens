package com.contriblens.core.git;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Tìm chương trình trên PATH và trả về đường dẫn tuyệt đối.
 * <p>
 * Không gọi thẳng {@code "git"}: Windows tìm ở thư mục đang đứng trước PATH, nên một file {@code git.exe} nằm trong
 * repo được nộp sẽ bị chạy khi người dùng đứng ở repo đó.
 */
public final class Executables {

    private static final boolean WINDOWS = File.separatorChar == '\\';

    private Executables() {
    }

    public static Optional<Path> find(String name) {
        return find(name, System.getenv("PATH"));
    }

    static Optional<Path> find(String name, String path) {
        String file = WINDOWS ? name + ".exe" : name;
        for (String entry : (path == null ? "" : path).split(File.pathSeparator)) {
            try {
                Path dir = Path.of(entry.replace("\"", ""));
                Path exe = dir.resolve(file);
                if (dir.isAbsolute() && Files.isRegularFile(exe) && Files.isExecutable(exe)) {
                    return Optional.of(exe);
                }
            } catch (InvalidPathException e) {
                // Mục hỏng trong PATH: bỏ qua, như hệ điều hành.
            }
        }
        return Optional.empty();
    }
}
