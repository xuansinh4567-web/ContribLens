# Kịch bản video giới thiệu (khoảng 4 phút)

Quay bằng repo mẫu, nên không lộ tên hay số liệu của nhóm thật.

## Chuẩn bị

```bash
mvn -B package -DskipTests
java -jar cli/target/contriblens.jar demo demo
```

Chạy thử hai lệnh `analyze` và `weekly` ở dưới một lần trước khi quay. Mở sẵn thư mục ở cửa sổ dòng lệnh, cỡ chữ lớn, và một cửa sổ trình duyệt.

## Các cảnh

| Thời gian | Trên màn hình | Lời nói |
|---|---|---|
| 0:00–0:25 | Trang GitHub Insights của một repo bất kỳ, biểu đồ dòng thêm và xóa | "Cuối kỳ, giảng viên nhìn vào đây để biết ai làm nhiều. Nhưng chỉ cần commit một file sinh tự động là đứng đầu." |
| 0:25–0:55 | `git -C demo shortlog -sn --no-merges HEAD`, rồi `git -C demo log --stat -1` ở commit "npm install" và "format code" | "Đây là một nhóm bốn người hư cấu. Chi có hai commit rất lớn: một file lock và một lần đổi thụt lề." |
| 0:55–1:20 | `java -jar cli/target/contriblens.jar analyze demo --with-process --out bao-cao` | "ContribLens so cây cú pháp của code trước và sau mỗi commit, thay vì đếm dòng." |
| 1:20–2:10 | `bao-cao/report.html`, bảng Tổng quan; bấm vào Vũ Chi | "Chi có 83% số dòng nhưng chỉ 3% khối lượng code. Bấm vào tên thì thấy từng commit và lý do bị loại." |
| 2:10–2:50 | Mục Quy trình làm việc trong cùng báo cáo, vi phạm lộ mật khẩu của Hồ Dũng | "Quy ước do nhóm tự viết. Dũng đẩy mật khẩu lên repo và commit thẳng vào main. Mỗi vi phạm đều chỉ ra commit." |
| 2:50–3:20 | `java -jar cli/target/contriblens.jar weekly demo --week 2026-W42 --out ban-tin`, mở `ban-tin/2026-W42.html` | "Mỗi tuần một bản tin. Dũng im lặng hai tuần, giảng viên biết ngay khi còn kịp hỏi." |
| 3:20–3:45 | Bảng trong `docs/benchmark.md` | "Tôi viết 17 chiêu gian lận để tự tấn công công cụ. Trên đồ án thật, kẻ gian kiếm được trung bình 0,08%, so với 1,47% khi đếm commit." |
| 3:45–4:00 | Mục "Chưa đo" trong `docs/ket-qua-danh-gia.md` | "Công cụ chưa được thử với giảng viên thật, và con số chỉ là bằng chứng để hỏi lại, không phải điểm." |

## Lưu ý khi quay

- Số trong lời nói lấy từ repo mẫu của bản 1.0.0. Đổi phiên bản thì chạy lại và sửa lời.
- Đừng bỏ cảnh cuối: nói trước giới hạn thì người xem tin phần còn lại hơn.
