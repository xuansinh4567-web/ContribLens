# ContribLens

Đo đóng góp thật của từng thành viên trong đồ án nhóm phần mềm: **khó thổi phồng, giải thích được bằng bằng chứng, và cảnh báo sớm khi còn kịp sửa.**

Thay vì đếm commit hay đếm dòng, ContribLens so cây cú pháp (AST) của code trước và sau mỗi commit, bỏ những thay đổi không có ý nghĩa (định dạng lại code, file sinh tự động, đổi tên hàng loạt…) và chỉ ra commit cụ thể làm bằng chứng cho mọi con số.

![Báo cáo đóng góp của một nhóm hư cấu: Vũ Chi có 82,7% số dòng nhưng chỉ 3,2% khối lượng code, kèm cảnh báo nghi thổi phồng](docs/images/bao-cao.png)

Đây là nhóm hư cấu trong repo mẫu. Vũ Chi có 82,7% số dòng vì commit một file lock và đổi thụt lề toàn bộ code. ContribLens tính 3,2%.

## Thử ngay với repo mẫu

Cần JDK 21, Maven 3.9 và `git` trên PATH.

```bash
mvn -B package -DskipTests
java -jar cli/target/contriblens.jar demo demo
java -jar cli/target/contriblens.jar analyze demo --with-process --out bao-cao
java -jar cli/target/contriblens.jar weekly demo --week 2026-W42 --out ban-tin
```

Mở `bao-cao/report.html` và `ban-tin/2026-W42.html` bằng trình duyệt.

### Chạy bằng Docker

Không cần cài JDK hay Maven:

```bash
docker build -t contriblens .
docker run --rm -v "${PWD}:/work" contriblens demo demo
docker run --rm -v "${PWD}:/work" contriblens analyze demo --with-process --out bao-cao
```

Trên Linux, thêm `--user "$(id -u):$(id -g)"` sau `--rm` nếu tài khoản của bạn không phải số 1000.

## Dùng cho giảng viên

1. Lấy repo của nhóm về máy, đủ lịch sử (không dùng `--depth`).
2. Chạy `analyze <thư mục repo> --out bao-cao`. Email của cùng một người chưa được gộp thì ghi vào file rồi thêm `--aliases nhom3.txt`.
3. Đọc bảng Tổng quan, rồi bấm vào tên từng người để xem commit và lý do của mỗi con số.
4. Muốn theo dõi trong kỳ thì mỗi tuần chạy `weekly` một lần. [Cách đặt lịch tự động](docs/hang-tuan.md).

Con số là bằng chứng để hỏi lại nhóm, **không phải điểm**. Thiết kế, họp và quản lý không nằm trong git nên không được đo.

Repo do người khác nộp có thể chứa thứ gây hại. ContribLens không chạy code, hook hay cấu hình git của repo đó, và chỉ gửi dữ liệu ra ngoài khi bạn bật `--github` hoặc `--allow-llm`.

## Dùng cho nhóm sinh viên

1. Tạo quy ước: `policy init --preset do-an-sinh-vien`, sửa file `.contriblens.yml` cho hợp với nhóm rồi commit.
2. Chạy `process <thư mục repo> --out bao-cao` để xem ai làm sai quy ước nào, ở commit nào.
3. Đưa vào CI với `--fail-on major` để chặn sớm. [Repo này cũng tự kiểm tra như vậy](.github/workflows/ci.yml).

![Báo cáo quy trình: từng quy tắc với số lần xét, số vi phạm và tỉ lệ tuân thủ, kèm một vi phạm lộ mật khẩu](docs/images/quy-trinh.png)

## Các lệnh

| Lệnh | Để làm gì | Chi tiết |
|---|---|---|
| `analyze` | Đo đóng góp, ghi `report.html` và `report.json` | [Đo những gì](docs/cach-do.md) |
| `process` | Kiểm tra lịch sử git theo quy ước của nhóm: 37 loại quy tắc, không hồi tố | [Quy trình](docs/quy-trinh.md) |
| `policy` | Tạo và kiểm tra file quy ước, hoặc nhờ AI dịch từ văn bản | [Dùng AI](docs/ai.md) |
| `weekly` | Bản tin một tuần với chín loại cờ | [Hằng tuần](docs/hang-tuan.md) |
| `ai` | Người xác nhận hoặc bác kết luận của AI | [Dùng AI](docs/ai.md) |
| `demo` | Tạo repo mẫu của một nhóm hư cấu | |

Thêm `--github` để dùng pull request, review, CI và issue, và để chia điểm commit squash cho đúng người viết ([chi tiết](docs/github.md)). Phần dùng AI tắt mặc định, báo chi phí trước khi gửi, và không bao giờ ảnh hưởng tới phần trăm đóng góp.

Tùy chọn hay dùng của `analyze`:

| Tùy chọn | Ý nghĩa |
|---|---|
| `--branch develop` | Phân tích nhánh này thay cho nhánh mặc định của remote, không cần checkout |
| `--aliases nhom3.txt` | Ghép các email của cùng một người. Mỗi dòng: `Nguyễn Văn An = an@fpt.edu.vn, an@gmail.com, @annguyen` |
| `--ignore "src/main/webapp/template/**"` | Bỏ qua thêm file (vd. template mua về), dùng nhiều lần được |
| `--since 2026-09-07 --until 2026-12-20` | Chỉ tính commit trong học kỳ |
| `--no-refactorings` | Không chạy RefactoringMiner: nhanh hơn, kém chính xác hơn |
| `--no-blame` | Không chạy git blame: nhanh hơn, bỏ cột Blame và Sống sót |
| `--no-cache` | Không dùng và không lưu kết quả của lần chạy trước |

Thêm `--help` sau mỗi lệnh để xem đủ. Cần PDF thì mở báo cáo bằng trình duyệt rồi in (Ctrl+P).

## Đáng tin tới đâu

- **Chống thổi phồng:** một thành viên giả chỉ dùng mánh khóe kiếm được trung bình 0,18% và 0,08% đóng góp trên hai repo thật, so với 0,31% và 1,47% ở cách đếm tốt nhất còn lại. Chỗ yếu nhất là code chết viết như thật (4%).
- **Tốc độ:** repo 463 commit mất 1,5 đến 2,5 phút lần đầu, vài giây khi chạy lại.
- **Chưa kiểm chứng:** chưa so với đánh giá của người thật, và chưa thử với giảng viên hay nhóm sinh viên.

Số liệu, giới hạn và những gì chưa đo: [Kết quả đánh giá](docs/ket-qua-danh-gia.md).

## Cấu trúc

```
core/     Lõi phân tích, Java thuần (không Spring): git, danh tính, lọc file, diff AST, chấm điểm
forge/    Lấy pull request, review, CI, issue từ GitHub: cache, chạy ngoại tuyến, bản chụp để đối chứng
process/  Kiểm tra quy trình: file quy ước, 37 loại quy tắc, tỉ lệ tuân thủ
llm/      Phần dùng AI, tắt mặc định: dịch quy ước thành quy tắc, đánh giá quy tắc cần đọc hiểu
cli/      Lệnh analyze, process, policy, ai, weekly; báo cáo JSON, HTML và Markdown
bench/    Benchmark chống thổi phồng: 17 chiêu, so với các cách đếm khác, phân tích độ nhạy trọng số
spike/    Mã thử kỹ thuật tuần 1 (dùng một lần)
docs/     Kế hoạch và kết quả thử nghiệm
```

## Build và test

```bash
mvn -B verify
```

CI chia thành từng phần để job đỏ nào cũng nói rõ hỏng ở đâu: Build, Test theo module, Docker image và Team process (kiểm tra commit của chính repo này).

## Tài liệu khác

- [Benchmark chống thổi phồng](docs/benchmark.md) và [Hiệu năng](docs/hieu-nang.md)
- [Kịch bản video giới thiệu](docs/kich-ban-video.md)
- [Kế hoạch triển khai](docs/KE_HOACH_TRIEN_KHAI.md) ban đầu, [Kế hoạch hoàn thiện](docs/KE_HOACH_HOAN_THIEN.md) tới v1.0, và [kết quả thử kỹ thuật tuần 1](docs/spike.md)
