# Thử kỹ thuật A2: cây cú pháp cho JavaScript, TypeScript, JSX và CSS

Ngày 20/12/2026. Mã spike ở [`spike/.../JsSyntaxSpike.java`](../spike/src/main/java/com/contriblens/spike/JsSyntaxSpike.java), mã thật ở [`core/.../ast`](../core/src/main/java/com/contriblens/core/ast).

## Vì sao cần

Chạy ContribLens trên repo đồ án SWP391 (Spring Boot + React), **82,7% điểm đến từ đếm dòng thô** của file `.jsx`, `.js`, `.css`. Đếm dòng không phân biệt được chạy Prettier, đổi theme hay viết logic thật.

## Câu hỏi cần trả lời

1. Parse được 100% file JS/JSX/TS của SWP391 không?
2. Có cần nâng dự án lên Java 25 không (kế hoạch ban đầu tính dùng `jtreesitter`, cần Foreign Function API)?
3. Fat jar tăng bao nhiêu (giới hạn 30 MB)?
4. Đổi định dạng có được 0 điểm không?
5. Đủ nhanh không (mục tiêu: trung bình dưới 200 ms cho mỗi commit)?

## Thiết lập

- **Máy:** Intel Core i7-1355U, RAM 16 GB, Windows 11, JDK 21, đơn luồng.
- **Thư viện:** [tree-sitter-ng](https://github.com/bonede/tree-sitter-ng) 0.26.6 (gói Java gọi tree-sitter qua JNI), grammar `javascript` 0.25.0 (gồm JSX), `typescript` 0.23.2, `tsx` 0.23.2, `css` 0.25.0. GumTree 4.1.0 để so cây.
- **Repo:** SWP391 tại `origin/main` (79112ac): 351 commit không phải merge, 238 file JS/JSX/CSS ở HEAD (3,9 MB). Cả lịch sử có 1.520 lần đổi file JS/JSX/CSS, 1.510 phiên bản file khác nhau, tổng 59 MB mã.

## 1. Thư viện: không cần Java 25

tree-sitter-ng đóng gói sẵn thư viện native cho Windows x64, Linux x64/arm64 và macOS x64/arm64 trong jar, gọi qua JNI nên chạy trên Java 21. Không cần cài gì thêm trên máy người dùng.

- Fat jar: 137 MB → 140 MB (**+3 MB**).
- GumTree có sẵn bộ chuyển `gen.treesitter-ng`; spike dùng nó, còn lõi tự chuyển cây (xem mục 3) để chuẩn hóa và để đọc cây nhanh hơn.

## 2. Parse: 238/238 file ở HEAD; cả lịch sử còn 1 lỗi, và đó là lỗi thật

Lần chạy đầu trên cả lịch sử, 115 lần parse báo lỗi. Nguyên nhân: dấu `&` trần trong text và thuộc tính JSX, ví dụ `Smart Court 2 & Cryo` hay `src="...?q=80&w=1470"`. Babel và React chấp nhận, grammar tree-sitter thì không.

Cách xử lý: khi gặp lỗi, thay mỗi `&` trần (không phải `&&`, `&=` hay thực thể như `&amp;`) bằng `+` ở **cả hai** phiên bản rồi parse lại. Độ dài file không đổi nên vị trí các nút không đổi.

Sau đó còn **1 lỗi**: phiên bản trước commit `4fde9f8 fix(frontend): clean up syntax and redundant braces in PaymentCart.jsx` thật sự hỏng cú pháp. File đó được tính theo dòng như cũ, và báo cáo ghi rõ.

## 3. Chuẩn hóa: Prettier được 0 điểm

Cây tree-sitter giữ cả dấu câu, nên GumTree thấy rất nhiều thay đổi khi chỉ đổi định dạng. Mẫu thử là một component React nhỏ:

| Thay đổi | GumTree trên cây gốc (spike) | Sau chuẩn hóa (lõi) |
|---|---|---|
| Chạy Prettier (thêm `;`, ngoặc tham số, xuống dòng) | 7 thao tác | 0 đơn vị |
| Đổi `'` thành `"` | 4 thao tác | 0 đơn vị |
| Sửa `className` | 1 thao tác | 1 đơn vị STYLE |

Các bước chuẩn hóa, mỗi bước có test riêng trong [`ScriptDifferTest`](../core/src/test/java/com/contriblens/core/ast/ScriptDifferTest.java):

- Bỏ token không tên (dấu câu, dấu nháy, `;`, dấu phẩy cuối). Giữ toán tử trong biểu thức vì đổi `+` thành `-` là đổi logic, và giữ `async`, `static`, `get`, `set`.
- Bỏ cặp ngoặc bao quanh biểu thức: `return (<div/>)` giống `return <div/>`.
- `x => x` giống `(x) => x`.
- Bỏ comment thường. Mỗi khối `/** … */` thành một nút JSDoc đã gom khoảng trắng.

## 4. Tốc độ: từ hơn 10 phút xuống 114 giây

Ba nút thắt, tìm bằng Java Flight Recorder:

| Nút thắt | Cách sửa |
|---|---|
| `TSNode.getChild(i)` của tree-sitter tốn O(i), nên duyệt object có hàng nghìn phần tử thành O(n²). Lần chạy đầu không xong sau 10 phút. | Duyệt bằng `TSTreeCursor`. |
| Mỗi getter của tree-sitter-ng gọi native hai lần, khoảng 3,5 µs mỗi lần, tức khoảng 20 µs mỗi nút. Lịch sử SWP391 có hơn 13 triệu nút. | Đọc byte bắt đầu thẳng từ trường `context0` của nút, gọi thẳng hàm native cho symbol và byte kết thúc, tra tên loại nút bằng bảng dựng một lần. Nếu phiên bản thư viện sau không cho làm vậy thì tự quay về API công khai. |
| Đọc và so cả cây của trang JSX 1.500 dòng chỉ để tìm vài dòng bị sửa. | Diff theo dòng trước (bỏ qua khoảng trắng). Nút nào không chạm dòng bị đổi thì gộp thành một nút lá mang dấu vân tay của chữ, vì phiên bản kia có đúng đoạn chữ đó. Test so trên một component 40 handler, 40 hàng bảng cho kết quả giống hệt cây đầy đủ. |
| GumTree tốn nhiều thời gian xử lý các cây con giống hệt nhau (hàng trăm `className`, `<td>` lặp lại). | Không đưa nút lá vào bước ghép từ trên xuống (`st_minprio = 2`). |

So các bộ ghép của GumTree trên 1.208 lần sửa file (không tính file mới thêm hay bị xóa). Điểm là tổng có trọng số của các đơn vị:

| Bộ ghép | Tổng thời gian | Ca chậm nhất | Điểm |
|---|---|---|---|
| `gumtree-simple` (mặc định) | 94 s | 2,8 s | 24.530 |
| **`gumtree-simple`, `st_minprio = 2`** | **62 s** | **0,44 s** | 24.841 (+1,3%) |
| `gumtree-simple`, `st_minprio = 3` | 85 s | 0,65 s | 25.776 (+5,1%) |
| `gumtree-simple-id` | 90 s | 2,7 s | 24.530 |
| `gumtree-hybrid` | 93 s | 2,7 s | 25.276 |
| `gumtree-simple-stable`, `st_minprio = 2` | 94 s | 1,2 s | 24.579 |
| `gumtree-classic`, `xy` | dừng tay sau vài phút | | |

Thời gian bước chấm điểm của cả SWP391 (không blame, không RefactoringMiner):

| Phiên bản | Thời gian |
|---|---|
| Trước A2 (JS đếm dòng) | 29 s |
| A2, duyệt bằng chỉ số | hơn 10 phút (dừng tay) |
| A2, duyệt bằng cursor | 421 s |
| A2, đọc nút nhanh và gộp vùng không đổi | 123 s |
| A2, thêm `st_minprio = 2` | **114 s** |

**Chưa đạt mục tiêu 200 ms/commit:** trung bình 323 ms/commit, gồm khoảng 27 s cho file Java. Phần còn chậm là file mới thêm: cả file phải dựng cây, không gộp được. Diff từng file là hàm thuần, nên A8 sẽ cho chạy song song.

## 5. Kết quả trên SWP391

| | Trước A2 | Sau A2 |
|---|---|---|
| Phần điểm đến từ đếm dòng thô | 82,7% | **6,7%** (còn lại chủ yếu là SQL, xử lý ở A4) |
| Commit `b5b23d8` "unify light theme" | 1.819 | 482 (2.955 đơn vị STYLE × 0,1) |
| Tỷ lệ khối lượng của 4 thành viên | 66,6 / 17,9 / 9,3 / 6,2% | 63,3 / 22,3 / 8,8 / 5,6% |

Phân bố điểm code sau A2: LOGIC 59,9%, MARKUP 22,7%, STYLE 5,7%, STRUCTURE 4,4%, DATA 0,4%.

Ví dụ: commit `68d6a29` chỉ sửa `manager.css` (+280/−45 dòng) được 1.142 đơn vị STYLE, tức 114 điểm. Số đơn vị nhiều hơn số dòng vì file viết mỗi luật CSS trên một dòng, mỗi dòng có 4–8 khai báo.

## Quyết định

1. Dùng tree-sitter-ng, **giữ Java 21**. Bỏ việc `build: move to Java 25` khỏi kế hoạch.
2. Lõi tự chuyển cây tree-sitter sang cây GumTree, không dùng `gen.treesitter-ng`, để chuẩn hóa và để đọc nhanh.
3. Chỉ nạp 4 grammar (JavaScript, TypeScript, TSX, CSS). SCSS, Vue, HTML, JSP, SQL vẫn đếm dòng.

## Chạy lại

```bash
mvn -B -q -pl spike -am compile
mvn -B -q -pl spike dependency:build-classpath -Dmdep.outputFile=cp.txt
CP="spike/target/classes;$(cat cp.txt)"   # Linux/macOS: dùng ':' thay cho ';'

java --enable-native-access=ALL-UNNAMED -cp "$CP" com.contriblens.spike.JsSyntaxSpike <repo> [sha ...]
```
