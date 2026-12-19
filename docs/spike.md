# Kết quả thử kỹ thuật tuần 1

Ngày 19/12/2026. Mã nguồn trong module [`spike/`](../spike): dùng một lần, không phải sản phẩm.

## Câu hỏi cần trả lời

1. Trên lịch sử thật, "đơn vị thay đổi" do GumTree tính có khác hẳn cách đếm dòng không?
2. Có đủ nhanh để phân tích hằng tuần không (mục tiêu E4 trong kế hoạch)?
3. RefactoringMiner có dùng được không, và nặng đến mức nào?
4. Các chiêu thổi phồng thường gặp được xử lý tới đâu?

## Thiết lập

- **Máy:** Intel Core i7-1355U (10 nhân, 12 luồng), RAM 16 GB, Windows 11, JDK 21. Chương trình chạy **đơn luồng**.
- **Thư viện:** JGit 7.8.1, GumTree 4.1.0 (bộ dựng cây `gen.jdt`), RefactoringMiner 3.2.1.
- **Hai repo:**
  - AutoTestFlow: 39 commit, 1 tác giả.
  - [spring-petclinic](https://github.com/spring-projects/spring-petclinic): 1.056 commit (85 merge), 171 email tác giả.
- **"Đơn vị" trong spike** là số câu lệnh và khai báo **khác nhau** bị thêm, xóa hoặc sửa trong file `.java`. Import, Javadoc và thao tác di chuyển được đếm riêng. Spike chưa có trọng số, chưa lọc file, chưa trừ phần do refactoring gây ra.

## 1. Đơn vị khác hẳn số dòng: có, rất rõ

Ví dụ thật:

| Repo | Commit | Nội dung | Dòng thay đổi | Đơn vị |
|---|---|---|---|---|
| petclinic | `14f8822` | "file formatting and missing @Override", 84 file | 4.856 | 33 (chủ yếu là các `@Override` được thêm) |
| petclinic | `539f763` | Thêm header giấy phép vào 8 file Java | 125 | 0 |
| petclinic | `23314c5` | Chuyển các class model sang package mới | 155 | 0 (74 import đổi) |
| petclinic | `c65cfb6` | Chép thư viện JS (jQuery UI…) vào `vendors/` | 183.639 | 0 (không có file Java) |
| AutoTestFlow | `0762d3d` | Thêm frontend React; riêng `package-lock.json` chiếm 1.453 dòng | 2.285 | 0 (không có file Java) |

- Trên petclinic, **63 trong 350 commit** có sửa file Java nhưng không đổi câu lệnh hay khai báo nào: chỉ đổi định dạng, header giấy phép, import hoặc Javadoc.
- **Điểm yếu lộ ra ngay:** commit `0762d3d` có code JSX thật (các trang React) nhưng vẫn ra 0 đơn vị, vì spike chỉ phân tích Java. Lõi thật phải đếm cả file không phải Java (theo dòng đã chuẩn hóa, loại file lock và thư viện), đúng như kế hoạch mục 4. Nếu không, người làm frontend sẽ bị tính thiệt.

**Phần trăm theo tác giả trên petclinic** (ẩn danh A–J, sắp theo số commit):

| Tác giả | Theo số commit | Theo số dòng | Theo đơn vị |
|---|---|---|---|
| A | 21,2% | 4,3% | 33,0% |
| C | 6,9% | 32,4% | 11,0% |
| F | 5,3% | 36,9% | 1,8% |
| I | 2,9% | 1,8% | 16,0% |

Ba cách đo cho ra ba thứ hạng rất khác nhau. Người F chiếm 37% số dòng nhưng chưa tới 2% số đơn vị. Petclinic không phải đồ án sinh viên, và email chưa được gộp theo người, nên bảng này chỉ minh họa mức chênh lệch chứ không kết luận ai đóng góp nhiều hơn. Cột "số dòng" tính mọi file, cột "đơn vị" chỉ tính file Java.

## 2. Tốc độ: nhanh hơn mục tiêu rất nhiều

| Bước | AutoTestFlow (39 commit) | petclinic (971 commit, không tính merge) |
|---|---|---|
| JGit + GumTree | 8,3 s (≈ 21 s cho 100 commit) | 17,1 s cho 1.605 cặp file Java (≈ **1,8 s cho 100 commit**) |
| RefactoringMiner | 13,8 s (≈ 36 s cho 100 commit) | 32,5 s (≈ **3,4 s cho 100 commit**) |

- AutoTestFlow chậm hơn tính theo commit vì mỗi commit sửa nhiều Java hơn, và repo nhỏ nên thời gian khởi động JVM chiếm phần lớn. Riêng commit đầu tiên mất 1,5 s.
- Mục tiêu E4 (không quá 1 phút cho 100 commit) **đạt dư** mà chưa cần cache hay chạy song song.
- AutoVCS báo cáo khoảng 2 phút cho 100 commit, nhưng trên máy khác và với quy trình khác (có gọi GitHub API, có checkout). Hai con số **không so trực tiếp được**.

## 3. Các chiêu tổng hợp trên một file thật

Áp từng chiêu lên `StepValidator.java` (90 dòng) của AutoTestFlow:

| Chiêu | Dòng đổi | Đơn vị (câu lệnh + khai báo) | Import / Javadoc / Move | RefactoringMiner | Nhận xét |
|---|---|---|---|---|---|
| 1. Định dạng lại (tab, dòng trống, khoảng trắng cuối dòng) | 173 | 0 (0 + 0) | 0 / 2 / 0 | — | Đúng, nhưng khoảng trắng trong Javadoc vẫn bị tính → cần chuẩn hóa |
| 2. Thêm comment `//` trước mỗi hàm | 13 | 0 | 0 / 0 / 0 | — | Đúng: comment thường không nằm trong AST |
| 3. Thêm Javadoc trước mỗi hàm | 13 | 0 | 0 / 8 / 0 | — | Đúng: chỉ vào chiều Tài liệu |
| 4. Đổi tên hàm `isBlank` | 12 | 6 (5 + 1) | 0 / 0 / 0 | Rename Method | Mỗi chỗ gọi hàm thành một câu lệnh bị sửa → phải trừ phần RefactoringMiner đã giải thích |
| 5. Đổi tên hằng `HTTP_URL` | 6 | 3 (2 + 1) | 0 / 0 / 0 | Rename Attribute | Như trên |
| 6. Di chuyển hàm lên đầu class | 7 | 0 | 0 / 0 / 1 | — | Đúng |
| 7. Nhân bản hàm `resolveUrl` | 9 | 7 (6 + 1) | 0 / 0 / 0 | — | Bị lừa → cần phát hiện code nhân bản riêng |
| 8. Thêm field + getter + setter | 9 | 5 (2 + 3) | 0 / 0 / 0 | — | Bị lừa → cần luật boilerplate |
| 9. Thêm code chết `if (false) {…}` | 4 | 3 (3 + 0) | 0 / 0 / 0 | — | Bị lừa, còn nhiều hơn cả chiêu 10 → đúng giới hạn đã ghi trong kế hoạch (chiêu 12) |
| 10. Logic thật: thêm một quy tắc kiểm tra | 3 | 2 (2 + 0) | 0 / 0 / 0 | — | Mốc so sánh |

Kết quả khớp với dự đoán trong kế hoạch, và chỉ ra thêm một việc chưa có trong kế hoạch: **chuẩn hóa khoảng trắng trong Javadoc**.

## 4. RefactoringMiner: dùng được, nhưng nặng

- **Chạy ổn định:** 0 commit lỗi trên cả hai repo. Trên petclinic tìm được 1.460 refactoring trong 182 commit. Nhiều nhất là thêm/bớt annotation (hơn 500), sau đó là Move Class (75), Rename Method (74), Move Method (60).
- **API đủ cho cả ba nhu cầu:**
  - `detectAll` và `detectBetweenCommits`: chạy trên lịch sử.
  - `detectAtFileContents`: so hai phiên bản file trong bộ nhớ, không cần git. Rất hợp cho benchmark.
- **Nặng:** kéo theo 104 file jar, tổng 168 MB, trong khi phần lớn không cần cho Java. Lớn nhất là `kotlin-compiler-embeddable` (56 MB), `fastutil` (23 MB), `swc4j` cho 4 hệ điều hành, `eclipse-cdt-core`. RefactoringMiner hỗ trợ nhiều ngôn ngữ nên mang theo các bộ phân tích đó.
- **Ràng buộc phiên bản:** RefactoringMiner 3.2.1 được build với GumTree 4.1.0, JGit 7.8.1 và JDT 3.47.0. POM cha đã ghim đúng các phiên bản này. Chưa nâng JGit lên 8.0.
- **Lỗi đóng gói nhỏ:** jar của RefactoringMiner chứa sẵn `logback.xml`, nên logback cảnh báo trùng cấu hình. Ứng dụng phải tự cấu hình log rõ ràng.

- **Đã loại bớt (sau tuần 1):** dùng `exclusions` trong POM cha còn 49 jar, khoảng 129 MB. Không loại được Kotlin, CDT, phần lõi swc4j và jsoup vì bộ phân tích Java vẫn gọi tới chúng; chỉ bỏ được 4 jar native của swc4j, fastutil, logback, p4java, ANTLR và vài thư viện web. Kết quả trên các ca tổng hợp và trên petclinic (1.460 refactoring) giống hệt bản đầy đủ.
- **Ràng buộc mới từ việc loại bớt:** thiếu jar native nên RefactoringMiner không phân tích được file JavaScript. Lõi chỉ đưa file `.java` vào `detectAtFileContents`, không gọi `detectAll` trên cả repo.

## Quyết định

1. **Dùng GumTree (`gen.jdt`) làm lõi diff AST.**
2. **Dùng RefactoringMiner nhưng cô lập nó:** chỉ chạy trên commit có sửa Java. Thử loại các dependency không cần (Kotlin, swc4j, CDT, p4java) bằng `exclusions` và kiểm tra nó vẫn chạy với Java; nếu không được thì cho nó chạy trong module hoặc tiến trình riêng.
3. **Bổ sung vào thiết kế lõi** (giai đoạn 1):
   - Chuẩn hóa khoảng trắng trong nút Javadoc trước khi so.
   - Không đếm lại những thay đổi GumTree tìm thấy nhưng RefactoringMiner đã giải thích (đổi tên, di chuyển).
   - Luật boilerplate (getter, setter, equals, hashCode, toString).
   - Phát hiện code nhân bản bằng cách băm thân hàm đã chuẩn hóa.
   - Đếm file không phải Java theo dòng đã chuẩn hóa, để không bỏ sót code frontend thật.
4. **Hạ mức rủi ro hiệu năng** trong kế hoạch từ "Trung bình" xuống "Thấp". Vẫn thử lại trên một repo lớn hơn khi làm benchmark.

## Chưa làm trong tuần 1

- **Cài thử AutoVCS:** việc này cần chạy mã của bên thứ ba nên để sang giai đoạn benchmark, khi cần nó làm phương pháp so sánh.
- **Đọc kỹ bài Git Reporter.**
- **Gộp email theo người:** petclinic có 171 email chưa gộp. Đã làm ở giai đoạn 1 (file alias, tài khoản GitHub, gộp theo tên): còn 158 thành viên.

## Chạy lại

```bash
mvn -B -q -pl spike -am compile
mvn -B -q -pl spike dependency:build-classpath -Dmdep.outputFile=cp.txt
CP="spike/target/classes;$(cat cp.txt)"   # Linux/macOS: dùng ':' thay cho ';'

java -cp "$CP" com.contriblens.spike.AstDiffSpike   <repo> out/commits.tsv [số-commit]
java -cp "$CP" com.contriblens.spike.RefactoringSpike <bản-clone-của-repo> <nhánh>
java -cp "$CP" com.contriblens.spike.SyntheticCases <StepValidator.java> <đường-dẫn-trong-repo>
```

`RefactoringSpike` chỉ nên chạy trên một bản clone dùng một lần, không chạy trên repo đang làm việc.
