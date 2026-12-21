package com.contriblens.forge;

/** Lỗi khi đọc dữ liệu từ GitHub. Thông báo không bao giờ chứa token. */
public class ForgeException extends RuntimeException {

    private final int status;

    public ForgeException(String message) {
        this(message, 0);
    }

    public ForgeException(String message, int status) {
        super(message);
        this.status = status;
    }

    /** Mã HTTP, 0 nếu lỗi không đến từ phản hồi HTTP. */
    public int status() {
        return status;
    }
}
