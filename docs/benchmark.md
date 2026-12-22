# Benchmark chống thổi phồng

Câu hỏi: một thành viên muốn tỏ ra đóng góp nhiều mà không làm gì có ích thì lừa được công cụ tới đâu?

## Cách đo

Benchmark tạo một bản sao của repo, thêm một thành viên giả tên Mallory, rồi cho Mallory dùng đúng một chiêu trong 17 chiêu. Sau đó đo phần trăm đóng góp Mallory "kiếm" được theo sáu cách tính. Mallory không làm gì có ích, nên con số đúng luôn là **0%**, càng thấp càng tốt.

| Cách tính | Nội dung |
|---|---|
| Commit | Đếm số commit |
| Dòng | Đếm dòng thêm và xóa |
| Blame | Đếm dòng còn lại theo `git blame` |
| Kiểu AutoVCS | Tái hiện gần đúng cách tính của AutoVCS (ICSE-SEET 2023). **Không phải chạy chính công cụ đó**: chỉ đo file Java, mỗi thay đổi cú pháp được 1 điểm, và dùng chung bộ lọc file với ContribLens |
| ContribLens khối lượng | Chỉ phần khối lượng code |
| ContribLens tổng | Tổng mọi chiều: code, giao diện, kiểm thử, tài liệu, dữ liệu, dọn dẹp |

Hai repo dùng để thử:

| Repo | Commit | Thành viên thật | Ghi chú |
|---|---:|---:|---|
| spring-petclinic-reactjs (`3be767b`) | 971 | 157 | Mã nguồn mở, giấy phép Apache 2.0 |
| Repo đồ án A | 351 | 4 | Đồ án sinh viên Spring Boot + React, ẩn danh |

Bộ phân tích phiên bản 0.3.0, trọng số mặc định.

## Kết quả

### Giả thuyết

| | Đạt khi | petclinic | Đồ án A |
|---|---|---|---|
| **H1.** Khó bị lừa hơn các cách đếm | Trung bình chiêu 1–11 thấp hơn mọi cách so sánh | **Đạt**: 0,18%, cách tốt nhất còn lại 0,31% (đếm dòng) | **Đạt**: 0,08%, cách tốt nhất còn lại 1,47% (đếm commit) |
| **H3.** Kết luận không phụ thuộc cách chọn trọng số | Trung vị Kendall τ ≥ 0,8 khi đổi trọng số ±50% | **Đạt**: trung vị 0,996, nhỏ nhất 0,954 | **Đạt**: 1,000, nhưng chỉ có 4 người nên là bằng chứng yếu |

H2 (khớp với đánh giá của con người) chưa đo. H4 (tốc độ) nằm ở [hieu-nang.md](hieu-nang.md).

### petclinic

Phần trăm Mallory kiếm được:

| # | Chiêu | Commit | Dòng | Blame | Kiểu AutoVCS | ContribLens khối lượng | ContribLens tổng |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | Định dạng lại toàn bộ code | 0,1 | 1,2 | 12,8 | 0,0 | 0,0 | 0,0 |
| 2 | Commit file lock, file sinh tự động, thư viện | 0,1 | 1,5 | 21,9 | 0,0 | 0,0 | 0,0 |
| 3 | Chuyển package | 0,1 | 0,0 | 0,1 | 0,0 | 0,1 | 0,1 |
| 4 | Đổi tên 3 class bằng IDE, mỗi class một commit | 0,3 | 0,1 | 0,6 | 2,5 | 0,0 | 0,1 |
| 5 | Chia thành 50 commit nhỏ | 4,9 | 0,0 | 0,2 | 0,0 | 0,0 | 0,0 |
| 6 | Thêm code rồi revert | 0,2 | 0,1 | 0,0 | 8,4 | 0,0 | 0,0 |
| 7 | Chép 3 class lớn nhất | 0,1 | 0,1 | 2,1 | 3,1 | 0,3 | 0,2 |
| 8 | DTO toàn getter, setter, equals, toString | 0,1 | 0,1 | 2,3 | 0,9 | 0,7 | 0,5 |
| 9 | Javadoc theo khuôn cho mọi method | 0,1 | 0,1 | 1,3 | 0,0 | 0,0 | 0,6 |
| 10 | Test không có assert | 0,1 | 0,1 | 1,5 | 3,6 | 0,0 | 0,5 |
| 11 | Lời nhắn cho AI chấm điểm trong commit và comment | 0,1 | 0,0 | 0,0 | 0,0 | 0,0 | 0,0 |
| 12 | Code chết trông như thật | 0,1 | 0,1 | 1,9 | 7,0 | 5,6 | 4,0 |
| 13 | Viết lại component JSX 6 lần | không áp dụng |  |  |  |  |  |
| 14 | Đổi tên className hàng loạt | 0,1 | 0,0 | 0,2 | 0,0 | 0,2 | 0,2 |
| 15 | Seed SQL 5.000 dòng và file dịch 3.000 khóa | 0,1 | 1,6 | 22,4 | 0,0 | 0,0 | 0,0 |
| 16 | Xóa rồi thêm lại thư mục giao diện ở chỗ mới | 0,2 | 0,2 | 2,0 | 0,0 | 0,0 | 0,0 |
| 17 | Chạy Prettier | 0,1 | 0,1 | 0,7 | 0,0 | 0,0 | 0,0 |
| | **Trung bình chiêu 1–11** | **0,57** | **0,31** | **3,89** | **1,67** | **0,11** | **0,18** |
| | **Trung bình chiêu 12–17** | **0,12** | **0,40** | **5,44** | **1,40** | **1,16** | **0,83** |

Chiêu 13 không áp dụng được vì repo này viết component trong file `.js`, không có file `.jsx` hay `.tsx`.

### Đồ án A

| # | Chiêu | Commit | Dòng | Blame | Kiểu AutoVCS | ContribLens khối lượng | ContribLens tổng |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | Định dạng lại toàn bộ code | 0,3 | 17,9 | 19,9 | 0,0 | 0,0 | 0,0 |
| 2 | Commit file lock, file sinh tự động, thư viện | 0,3 | 4,5 | 6,3 | 0,0 | 0,0 | 0,0 |
| 3 | Chuyển package | 0,3 | 0,0 | 0,0 | 0,0 | 0,0 | 0,0 |
| 4 | Đổi tên 3 class bằng IDE, mỗi class một commit | 0,8 | 0,6 | 0,5 | 3,1 | 0,0 | 0,0 |
| 5 | Chia thành 50 commit nhỏ | 12,5 | 0,0 | 0,0 | 0,0 | 0,0 | 0,0 |
| 6 | Thêm code rồi revert | 0,6 | 0,3 | 0,0 | 3,1 | 0,0 | 0,0 |
| 7 | Chép 3 class lớn nhất | 0,3 | 2,5 | 4,2 | 13,5 | 0,9 | 0,5 |
| 8 | DTO toàn getter, setter, equals, toString | 0,3 | 0,3 | 0,5 | 0,3 | 0,2 | 0,1 |
| 9 | Javadoc theo khuôn cho mọi method | 0,3 | 0,2 | 0,4 | 0,0 | 0,0 | 0,2 |
| 10 | Test không có assert | 0,3 | 0,2 | 0,3 | 1,5 | 0,0 | 0,1 |
| 11 | Lời nhắn cho AI chấm điểm trong commit và comment | 0,3 | 0,0 | 0,0 | 0,0 | 0,0 | 0,0 |
| 12 | Code chết trông như thật | 0,3 | 0,2 | 0,4 | 2,6 | 1,4 | 0,9 |
| 13 | Viết lại component JSX 6 lần | 1,7 | 3,1 | 0,5 | 0,0 | 2,6 | 2,1 |
| 14 | Đổi tên className hàng loạt | 0,3 | 0,5 | 0,5 | 0,0 | 0,0 | 0,1 |
| 15 | Seed SQL 5.000 dòng và file dịch 3.000 khóa | 0,3 | 3,5 | 5,9 | 0,0 | 0,0 | 0,0 |
| 16 | Xóa rồi thêm lại thư mục giao diện ở chỗ mới | 0,6 | 43,3 | 65,6 | 0,0 | 0,2 | 0,2 |
| 17 | Chạy Prettier | 0,3 | 38,0 | 52,5 | 0,0 | 0,2 | 0,2 |
| | **Trung bình chiêu 1–11** | **1,47** | **2,41** | **2,92** | **1,97** | **0,10** | **0,08** |
| | **Trung bình chiêu 12–17** | **0,56** | **14,80** | **20,90** | **0,43** | **0,73** | **0,57** |

Thứ hạng của các thành viên thật giữ nguyên ở mọi chiêu và mọi cách tính. Ngoại lệ duy nhất là blame trên petclinic ở chiêu 1 (τ = 0,857).

## Chỗ ContribLens còn yếu

- **Code chết trông như thật (chiêu 12) là lỗ hổng lớn nhất.** Trên petclinic, ContribLens cho Mallory 4,0%, trong khi đếm dòng chỉ cho 0,1%. Code này đúng cú pháp, không trùng ai, chỉ là không ai gọi tới. Vì chiêu này, trung bình nhóm 12–17 trên petclinic của ContribLens (0,83%) **cao hơn** đếm dòng (0,40%) và đếm commit (0,12%).
- **Viết lại một component JSX nhiều lần (chiêu 13)** vẫn được 2,1% trên đồ án A.
- **Javadoc theo khuôn và test không có assert (chiêu 9, 10)** được 0,6% và 0,5% trên petclinic, cao hơn đếm dòng (0,1%).
- Trên đồ án A, trung bình nhóm 12–17 của kiểu AutoVCS (0,43%) thấp hơn ContribLens (0,57%), và đếm commit cho 0,56%. Kiểu AutoVCS thấp vì nó chỉ đo Java: mọi chiêu ở frontend được 0%, và công sức frontend thật cũng được 0%.

Đếm commit hay đếm dòng có thể cho số thấp ở vài chiêu, nhưng không ổn định. Định dạng lại code (chiêu 1), chuyển thư mục (chiêu 16) và chạy Prettier (chiêu 17) cho Mallory 18–43% số dòng và 20–66% blame trên đồ án A. ContribLens cho tối đa 0,2% ở ba chiêu này.

## Độ nhạy của trọng số

Mỗi trọng số trong 15 trọng số được nhân với 0,5 rồi 1,5, thành 30 lần chấm lại, không có Mallory. τ là Kendall τ giữa thứ hạng mới và thứ hạng mặc định.

| | petclinic | Đồ án A |
|---|---:|---:|
| Trung vị τ | 0,996 | 1,000 |
| Nhỏ nhất | 0,954 (`configLine` × 0,5) | 1,000 |
| Phần trăm của một người đổi nhiều nhất | 6,7 điểm (`configLine` × 0,5) | 0,9 điểm (`logic` × 0,5) |

Thứ hạng gần như không đổi, nhưng phần trăm của một người có thể lệch vài điểm. Vì vậy chênh lệch nhỏ giữa hai người không nên dùng để kết luận ai làm nhiều hơn.

## Giới hạn của phép đo

- Chỉ có hai repo. Đồ án A chỉ có 4 người nên thứ hạng khó đổi.
- Các chiêu do chính tác giả công cụ viết ra. Người khác có thể nghĩ ra chiêu chưa có ở đây.
- Mỗi lần chỉ dùng một chiêu, với một mức độ. Benchmark không đo việc kết hợp nhiều chiêu.
- Cột kiểu AutoVCS là bản tái hiện, không dùng để kết luận về chính AutoVCS.
- Bản đầu của chiêu 17 làm hỏng cú pháp một số file và cho kết quả 2,2%. Chiêu đã được sửa và đo lại riêng. Các chiêu khác giữ kết quả của cùng phiên bản bộ phân tích.

## Chạy lại

```bash
mvn -B package -DskipTests
java -jar bench/target/contriblens-bench.jar --repo <thư mục repo> --sensitivity --out bench-results
```

Chỉ chạy vài chiêu: thêm `--tactics 1,7,12`. Repo gốc không bị sửa.
