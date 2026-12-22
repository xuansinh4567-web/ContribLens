# ContribLens

Đo đóng góp thật của từng thành viên trong đồ án nhóm phần mềm: **khó thổi phồng, giải thích được bằng bằng chứng, và cảnh báo sớm khi còn kịp sửa.**

Thay vì đếm commit hay đếm dòng, ContribLens so cây cú pháp (AST) của code trước và sau mỗi commit, lọc bỏ những thay đổi không có ý nghĩa (định dạng lại code, file sinh tự động, đổi tên hàng loạt…) và chỉ ra commit cụ thể làm bằng chứng cho mọi con số.

> **Trạng thái:** xong lõi phân tích, dòng lệnh, benchmark chống thổi phồng, kiểm tra quy trình làm việc, dữ liệu GitHub, phần dùng AI tùy chọn và bản tin hằng tuần (giai đoạn A đến E và G của [kế hoạch hoàn thiện](docs/KE_HOACH_HOAN_THIEN.md)). Chưa có giao diện web, và chưa đánh giá với nhóm sinh viên hay giảng viên thật.

## Dùng thử

Cần JDK 21, Maven 3.9 và `git` trên PATH (cho các chỉ số dựa trên blame).

```bash
mvn -B package -DskipTests
java -jar cli/target/contriblens.jar analyze <thư mục repo> --out report
```

Kết quả: `report/report.html` để đọc và `report/report.json` cho công cụ khác. Trên laptop 12 luồng, spring-petclinic (1.056 commit) mất khoảng 30 giây, repo đồ án React + Spring 463 commit mất 1,5 đến 2,5 phút tùy lúc máy hạ xung. Kết quả diff, RefactoringMiner và git blame được lưu ở `~/.contriblens/cache`: chạy lại khi không có commit mới chỉ mất vài giây, có commit mới thì chỉ phần mới được tính (riêng git blame chạy lại cả). Số đo chi tiết ở [docs/hieu-nang.md](docs/hieu-nang.md).

Cần bản PDF thì mở `report.html` bằng trình duyệt rồi in ra PDF (Ctrl+P): trang có sẵn kiểu dáng cho bản in.

Các tùy chọn hay dùng:

| Tùy chọn | Ý nghĩa |
|---|---|
| `--branch develop` | Phân tích nhánh này thay cho nhánh mặc định của remote, không cần checkout |
| `--aliases nhom3.txt` | Ghép các email của cùng một người. Mỗi dòng: `Nguyễn Văn An = an@fpt.edu.vn, an@gmail.com, @annguyen` |
| `--ignore "src/main/webapp/template/**"` | Bỏ qua thêm file (vd. template mua về), dùng nhiều lần được |
| `--since 2026-09-07 --until 2026-12-20` | Chỉ tính commit trong học kỳ |
| `--no-refactorings` | Không chạy RefactoringMiner: nhanh hơn, kém chính xác hơn |
| `--no-blame` | Không chạy git blame: nhanh hơn, bỏ cột Blame và Sống sót |
| `--no-cache` | Không dùng và không lưu kết quả của lần chạy trước |

Gõ `java -jar cli/target/contriblens.jar --help` để xem đủ.

## Đo những gì

Bảng tổng quan có ba nhóm cột, theo phần trăm của cả nhóm. Nhóm **Cách đếm thông thường** đặt cạnh nhóm **ContribLens** để thấy chênh lệch; nhóm **Phụ** để đối chiếu thêm.

| Nhóm | Cột | Cách tính |
|---|---|---|
| Cách đếm thông thường | Commit, Dòng | Số commit, số dòng thêm/xóa trên mọi file (như GitHub Insights) |
| | Blame | Số dòng ở bản cuối theo `git blame` (như RepoSense) |
| ContribLens | **Khối lượng** | Câu lệnh và khai báo được thêm hoặc sửa trên cây cú pháp, theo trọng số. Java, JavaScript, TypeScript, JSX và CSS có cây cú pháp; ngôn ngữ khác tính theo dòng đã bỏ khoảng trắng (phân tích thô) |
| | **Giao diện** | Thẻ JSX (0,5), thuộc tính trình bày như `className`, `style` (0,1), khai báo CSS (0,1), dòng SCSS/Less (0,1). Tách khỏi Khối lượng để commit đổi theme không làm phình điểm code |
| | **Sống sót** | Dòng code có nghĩa còn ở bản cuối, theo `git blame -w -M -C` trên các file đã lọc |
| | **Kiểm thử** | Như Khối lượng, cho code test |
| | **Tài liệu** | Javadoc và file tài liệu |
| Phụ | Dữ liệu mẫu | Câu lệnh `INSERT` trong SQL, file dịch, file dữ liệu JSON/CSV/YAML, object hằng ngoài hàm, hệ số 0,05. Tách khỏi Khối lượng để file seed nghìn dòng không làm phình điểm code |
| | Dọn dẹp | Code và dòng bị xóa mà không viết gì thay vào, đo theo cùng trọng số như khi viết mới. Chỉ để đối chiếu, không cộng vào điểm |
| | Có AI | Phần điểm đến từ commit có dấu vết trợ lý AI (xem bên dưới) |

Ngoài bảng tổng quan, báo cáo HTML có các mục: **Dấu vết trợ lý AI**, **Danh tính và ghi chú** (các email được gộp vào một người), **Bằng chứng theo thành viên** (từng commit với điểm và lý do), **File bị loại khỏi phép đo**, **Phân tích thô** (ngôn ngữ nào trong repo được so trên cây cú pháp, ngôn ngữ nào vẫn đếm dòng, bao nhiêu file lỗi cú pháp) và **Trọng số đã dùng**.

Những gì không được tính hoặc tính rất ít:

- Định dạng lại code (kể cả chạy Prettier), comment, import: 0.
- File lock, thư viện chép vào, kết quả build, file sinh tự động, file nén, dump dữ liệu (SQL, JSON có dòng rất dài), file nhị phân: bị loại, kèm lý do. CSS viết gọn trên một dòng vẫn được chấm theo khai báo.
- Đổi tên (theo RefactoringMiner): các chỗ sửa vì đổi tên tính 0, mỗi refactoring được 1 điểm, tối đa 10 mỗi commit.
- File chuyển chỗ mà git không nhận là đổi tên (xóa ở chỗ này, thêm file giống trên 70% ở chỗ khác, trong vòng 7 ngày): bản xóa 0, bản thêm chỉ tính phần khác.
- Viết đi viết lại cùng một file: trong 14 ngày, điểm của một người trên một file không vượt quá điểm của bản lớn nhất của file đó.
- Method chỉ chuyển sang chỗ khác: 0. Method chép lại thân của method đã có (từ 3 câu lệnh, kể cả khi đổi tên biến): hệ số 0,1. File mới chép gần nguyên một file đã có (từ 80% dòng giống, kể cả khi đổi tên class): cả file hệ số 0,1.
- Getter, setter, equals, hashCode, toString, constructor chỉ gán field: hệ số 0,1.
- Hàm test không có assert: hệ số 0,1.
- Dữ liệu, không phải code: hệ số 0,05 mỗi dòng hoặc mỗi giá trị. Gồm file dịch (`i18n/messages.js`, `locales/vi.json`, `messages_vi.properties`…), file JSON/CSV/YAML trong thư mục `data/`, `fixtures/`, `seed/`…, câu lệnh `INSERT` trong file SQL (trong file seed như `V31__seed_users.sql` hay `data.sql` thì mọi câu lệnh sửa dữ liệu), và object hằng ngoài hàm trong JavaScript. Comment trong SQL không tính. Điểm này nằm ở cột Dữ liệu mẫu, không ở Khối lượng, và mỗi commit được tối đa 5 điểm dữ liệu: sinh 5.000 dòng seed không tốn công tương ứng.
- Xóa code: 0 (hệ số `deletion`). Phần bị xóa được ghi ở cột Dọn dẹp để việc bỏ code chết vẫn được thấy. Xóa file người khác vừa thêm chưa quá 7 ngày: không tính cả Dọn dẹp. Với file tính theo dòng, dòng sửa chỉ tính một lần (dòng mới), không tính thêm dòng cũ.
- Commit và commit revert nó: cả hai 0.
- Merge commit: chỉ tính các dòng không có ở nhánh nào, thường là phần tự viết khi giải quyết conflict, theo dòng, cho người merge. Lấy nguyên một phía hay giữ cả hai phía: 0. Merge không có conflict (như bấm nút merge trên GitHub): 0. Đoạn chép từ file khác đã có ở nhánh cha không tính. Dấu conflict (`<<<<<<<`, `=======`, `>>>>>>>`) bị commit lên được ghi lại. Cột Commit và Dòng vẫn không tính merge.

Commit có `Co-authored-by` được chia đều cho các tác giả.

Cột **Có AI** là phần điểm của mỗi người đến từ commit có dấu vết trợ lý AI: AI (Claude, GitHub Copilot, Cursor, Codex, Gemini…) đứng tên tác giả hay `Co-authored-by`, hoặc dòng "Generated with …". Trợ lý AI không được chia điểm và không tính là thành viên. Báo cáo có mục riêng **Dấu vết trợ lý AI**: số commit có dấu vết theo từng trợ lý và người commit, và các file cấu hình AI (`CLAUDE.md`, `AGENTS.md`, `.agents/`, `.cursor/`, `.github/copilot-instructions.md`…) với mọi lần thêm, xóa và ai sửa bên trong. Danh sách trợ lý và mẫu nhận diện nằm ở [`ai-agents.txt`](core/src/main/resources/com/contriblens/core/identity/ai-agents.txt): thêm trợ lý mới chỉ cần thêm một dòng. Dấu vết chỉ có khi công cụ AI tự ghi và người commit không xóa: 0% không chứng minh là không dùng AI. Thành viên có phần trăm số dòng lớn hơn 3 lần phần trăm khối lượng cộng giao diện và dọn dẹp bị gắn cờ "Nghi thổi phồng" để giảng viên xem lại, không phải để trừ điểm tự động.

**Giới hạn đã biết:** HTML, Vue, phần định nghĩa bảng trong SQL và các ngôn ngữ khác vẫn tính theo dòng (mục Phân tích thô của báo cáo cho biết repo có những ngôn ngữ nào như vậy); không nhận ra code do AI viết khi không có dấu vết trong commit; công việc ngoài git (thiết kế, họp, quản lý) không đo được; ai chuyển dấu `{` xuống dòng trên code của người khác vẫn được blame gán các dòng đó ở cột Sống sót; code chép trong merge mà có sửa định dạng (vd. thêm dấu `` ` `` quanh tên cột SQL) vẫn được tính như viết mới, giống commit thường.

## Kiểm tra quy trình làm việc

Nhóm ghi quy ước vào `.contriblens.yml` (tên nhánh, commit message, không commit thẳng vào `main`, không đẩy mật khẩu…). Lệnh `process` chấm lịch sử git theo quy ước đó, với 37 loại quy tắc: 24 loại chỉ cần git, 12 loại dùng dữ liệu GitHub (duyệt trước khi merge, CI đỏ, review cho có…), 1 loại do AI đánh giá. Mỗi vi phạm kèm bằng chứng, và quy tắc không hồi tố: commit được xét theo phiên bản quy ước có hiệu lực lúc nó được viết.

```bash
java -jar cli/target/contriblens.jar policy init --preset do-an-sinh-vien
java -jar cli/target/contriblens.jar process <thư mục repo> --out report
java -jar cli/target/contriblens.jar analyze <thư mục repo> --out report --with-process
java -jar cli/target/contriblens.jar analyze <thư mục repo> --out report --github
```

`--github` còn chia điểm commit squash cho đúng người viết từng phần, và đếm phần phối hợp (review, nhận xét, issue) của mỗi người.

Chi tiết từng quy tắc, cách tính tỉ lệ tuân thủ và giới hạn: [docs/quy-trinh.md](docs/quy-trinh.md). Token, quyền và giới hạn của dữ liệu GitHub: [docs/github.md](docs/github.md).

Chưa biết viết file quy tắc thì viết quy ước bằng lời rồi để AI dịch, người duyệt. Phần này tắt mặc định, và báo trước chi phí:

```bash
java -jar cli/target/contriblens.jar policy compile docs/quy-uoc.md --allow-llm
java -jar cli/target/contriblens.jar policy dry-run <thư mục repo>
java -jar cli/target/contriblens.jar policy approve --by "Tên người duyệt"
```

AI được gửi những gì, kiểm tra lại ra sao và cách dùng không cần gọi API: [docs/ai.md](docs/ai.md).

## Theo dõi hằng tuần

Lệnh `weekly` ghi bản tin một tuần để thấy vấn đề khi nhóm còn kịp sửa: ai im lặng hai tuần liền, ai lộ mật khẩu, lịch sử có bị viết lại không, pull request nào merge mà không ai review.

```bash
java -jar cli/target/contriblens.jar weekly <thư mục repo> --aliases nhom3.txt --out ban-tin
```

Danh sách cờ, ngưỡng và cách đặt lịch chạy tự động: [docs/hang-tuan.md](docs/hang-tuan.md).

## Tài liệu

- [Kế hoạch triển khai](docs/KE_HOACH_TRIEN_KHAI.md): vấn đề, các công trình đã có, cách đo, thí nghiệm, kiến trúc.
- [Kế hoạch hoàn thiện](docs/KE_HOACH_HOAN_THIEN.md): lộ trình tới v1.0, gồm phần kiểm tra quy trình làm việc của nhóm.
- [Benchmark chống thổi phồng](docs/benchmark.md): 17 chiêu, 6 cách tính, 2 repo, và những chỗ còn yếu.
- [Hiệu năng](docs/hieu-nang.md): thời gian chạy đo trên repo thật, trước và sau khi chạy song song và lưu kết quả.
- [Kết quả thử kỹ thuật tuần 1](docs/spike.md): GumTree và RefactoringMiner trên lịch sử thật, tốc độ, các chiêu thổi phồng.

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
