# ContribLens

Đo đóng góp thật của từng thành viên trong đồ án nhóm phần mềm: **khó thổi phồng, giải thích được bằng bằng chứng, và cảnh báo sớm khi còn kịp sửa.**

Thay vì đếm commit hay đếm dòng, ContribLens so cây cú pháp (AST) của code trước và sau mỗi commit, lọc bỏ những thay đổi không có ý nghĩa (định dạng lại code, file sinh tự động, đổi tên hàng loạt…) và chỉ ra commit cụ thể làm bằng chứng cho mọi con số.

> **Trạng thái:** đang ở giai đoạn 0, thử kỹ thuật (spike). Chưa dùng được.

## Tài liệu

- [Kế hoạch triển khai](docs/KE_HOACH_TRIEN_KHAI.md): vấn đề, các công trình đã có, cách đo, thí nghiệm, kiến trúc, lộ trình.

## Cấu trúc

```
core/   Lõi phân tích, Java thuần (không Spring)
docs/   Kế hoạch và kết quả thử nghiệm
```

## Build

Cần JDK 21 và Maven 3.9 trở lên.

```bash
mvn -B verify
```
