# Kiểm tra quy trình làm việc

Phần đo đóng góp trả lời "ai làm bao nhiêu". Phần quy trình trả lời câu khác: **nhóm có làm đúng quy ước đã thống nhất không**. Ví dụ: đặt tên nhánh, viết commit message, không commit thẳng vào `main`, không đẩy mật khẩu lên repo.

Nhóm tự viết quy ước vào file `.contriblens.yml` ở gốc repo. ContribLens đọc lại lịch sử git và chấm từng quy tắc. Mỗi vi phạm kèm bằng chứng tra lại được: commit, nhánh, dòng, giá trị đã che.

## Dùng

```bash
# Tạo file quy ước từ bộ mẫu, sửa theo nhóm rồi commit vào repo
java -jar cli/target/contriblens.jar policy init --preset do-an-sinh-vien
java -jar cli/target/contriblens.jar policy check

# Chấm quy trình
java -jar cli/target/contriblens.jar process <thư mục repo> --out report

# Hoặc chấm chung với phần đo đóng góp, ra một báo cáo gộp
java -jar cli/target/contriblens.jar analyze <thư mục repo> --out report --with-process

# Thêm quy tắc về pull request, review, CI và issue
java -jar cli/target/contriblens.jar process <thư mục repo> --github --out report
```

Phần GitHub có tài liệu riêng: [Dữ liệu GitHub](github.md).

Lệnh `process` ghi ra `process.html` và `process.json`. Báo cáo HTML gồm:

- bảng theo quy tắc;
- bảng người × quy tắc, ô tô màu theo mức tuân thủ;
- biểu đồ số vi phạm theo tuần;
- danh sách vi phạm lọc được theo người, quy tắc và mức độ, mỗi dòng dẫn link tới commit trên GitHub nếu remote là GitHub;
- các phiên bản policy đã dùng.

| Tùy chọn | Ý nghĩa |
|---|---|
| `--policy quy-uoc.yml` | Dùng file này cho toàn bộ lịch sử, thay cho lịch sử `.contriblens.yml` trong repo |
| `--fail-on major` | Thoát với mã 3 nếu còn vi phạm chưa miễn từ mức này trở lên, dùng trong CI |
| `--aliases nhom3.txt` | Ghép danh tính như lệnh `analyze` |
| `--no-points` | Không chạy phân tích đóng góp cho quy tắc `deadline-cramming` (quy tắc sẽ đo bằng số dòng có nghĩa) |

Repo chưa có `.contriblens.yml` thì dùng bộ mẫu `do-an-sinh-vien`, và báo cáo ghi rõ điều đó.

## Quy tắc không hồi tố

Mỗi lần `.contriblens.yml` đổi trên nhánh được xét là một phiên bản mới. Thay đổi có thể vào nhánh bằng commit thẳng hay bằng merge pull request. Phiên bản mới có hiệu lực từ lúc thay đổi vào nhánh. Commit được xét theo phiên bản có hiệu lực **lúc nó được viết**: nhóm thêm quy tắc ở tuần 8 thì commit tuần 3 không bị chấm theo quy tắc đó. Commit có trước phiên bản đầu tiên được xét theo phiên bản đầu; muốn bỏ qua giai đoạn đó thì đặt `effective_from`.

Phiên bản sai cú pháp bị bỏ qua, nhóm tiếp tục dùng phiên bản trước, và báo cáo ghi lại commit chứa phiên bản sai. Quy tắc theo thành viên (`identity-hygiene`, `deadline-cramming`) chỉ chạy với phiên bản mới nhất.

## File quy ước

```yaml
policy:
  name: "Nhóm 3 SWP391"
  version: 2                        # tăng mỗi lần sửa
  effective_from: 2026-09-15        # tùy chọn: bỏ qua commit trước ngày này
  approved_by: ["Giảng viên", "Trưởng nhóm"]
  timezone: Asia/Ho_Chi_Minh        # múi giờ cho ngày giờ không ghi múi (mặc định)

defaults:
  protected_branches: [main]        # mặc định [main, master]
  ignore_authors: ["dependabot[bot]"]

rules:
  - id: NO-DIRECT-PUSH              # mã do nhóm đặt, hiện trong báo cáo
    type: no-direct-commit          # loại quy tắc, xem bảng dưới
    severity: major                 # info, minor, major, critical
    params: {}

waivers:                            # miễn trừ có lý do và người duyệt
  - rule: NO-DIRECT-PUSH
    commit: 1b0097c
    reason: "Sửa gấp trước buổi demo"
    approved_by: "Trưởng nhóm"
```

Bộ kiểm tra từ chối khóa lạ, loại quy tắc lạ, tham số sai kiểu và regex hỏng, kèm thông báo chỉ đúng chỗ sai. Như vậy lỗi gõ không bị bỏ qua trong im lặng. Có bốn bộ mẫu: `github-flow`, `git-flow`, `trunk-based`, `do-an-sinh-vien`.

Miễn trừ có thể nhắm theo `commit`, `branch`, `member` hoặc kết hợp các khóa này. Vi phạm đã miễn vẫn hiện trong danh sách với nhãn "đã miễn" và lý do, nhưng không tính vào tỉ lệ. Miễn trừ ghi ở phiên bản mới nhất được áp cho cả vi phạm cũ, vì miễn trừ thường được thêm sau khi phát hiện.

Người viết commit có thể tự đề nghị miễn trừ bằng dòng `Process-Exception: <mã quy tắc> <lý do>` ở cuối commit message. Đề nghị không có tác dụng cho tới khi người duyệt thêm vào `waivers`. Xem [Đề nghị miễn trừ](hang-tuan.md#đề-nghị-miễn-trừ).

## In hoặc xuất PDF

Mở `report.html` bằng trình duyệt, bấm Ctrl+P và chọn "Lưu dưới dạng PDF". Bản in luôn dùng nền sáng, chỉ có 50 vi phạm nặng nhất theo bộ lọc đang chọn, và chỉ in bằng chứng của những thành viên bạn đang mở. Muốn in riêng một người thì lọc theo người đó và mở mục của họ trước khi in.

## Cách tính tỉ lệ tuân thủ

- **Lần xét** là mỗi lần một quy tắc áp được vào một người. Ví dụ: mỗi commit thường của người đó, mỗi nhánh người đó mở.
- Tỉ lệ của một người với một quy tắc là `1 − vi phạm / lần xét`. Đây là kết quả chính và hiện thành bảng.
- Tỉ lệ tổng của một người là `1 − Σ(trọng số × vi phạm) / Σ(trọng số × lần xét)`, trọng số theo mức: thông tin 0, nhẹ 1, nặng 3, nghiêm trọng 5. Con số này **chỉ để tham khảo**, vì nó trộn các quy tắc khác bản chất.
- Vi phạm mức nghiêm trọng (lộ khóa, mật khẩu) luôn hiện đầu báo cáo và đầu kết quả dòng lệnh, dù tỉ lệ tổng cao.

Cùng HEAD, cùng policy, cùng dữ liệu GitHub và cùng phiên bản bộ kiểm tra thì `process.json` giống hệt từng byte (có test).

## Các loại quy tắc

Có 37 loại: 24 loại dưới đây chỉ cần lịch sử git, 12 loại cần dữ liệu GitHub nằm ở [Dữ liệu GitHub](github.md#các-quy-tắc), và loại `llm-judge` do AI đánh giá nằm ở [Phần dùng AI](ai.md#quy-tắc-llm-judge).

### Commit message

| Loại | Vi phạm khi | Tham số (mặc định) |
|---|---|---|
| `commit-message-format` | Subject không theo Conventional Commits (`type(scope): mô tả`), sai loại, quá dài, thiếu dòng trống trước phần thân | `types` (feat, fix, chore, docs, refactor, test, style, ci, perf, build, revert), `max_subject_length` (72), `require_scope` (false), `blank_line_before_body` (true) |
| `commit-message-vague` | Mô tả quá ngắn hoặc chỉ gồm từ chung chung như "update", "fix", "sửa" | `min_words` (3), `blacklist` |
| `commit-message-language` | Message không đúng ngôn ngữ nhóm chọn (nhận tiếng Việt qua dấu) | `language`: `vi` hoặc `en`, bắt buộc |
| `commit-references-issue` | Commit không nhắc tới issue | `pattern` (`#123` hoặc `ABC-123`), `exempt_types` (chore, docs, style, ci, build) |

Merge commit, commit revert do git tạo và commit đầu tiên của repo không bị xét.

### Nhánh

| Loại | Vi phạm khi | Tham số (mặc định) |
|---|---|---|
| `branch-name` | Tên nhánh không khớp mẫu | `pattern` bắt buộc, `exempt` (`HEAD`, `dependabot/**`, `renovate/**`) |
| `branch-name-length` | Tên nhánh quá ngắn hoặc quá dài | `min` (3), `max` (60), `exempt` |
| `stale-branch` | Nhánh chưa merge không có commit mới quá số ngày, tính tới HEAD | `max_days` (14) |
| `branch-lifetime` | Từ commit đầu của nhánh tới lúc merge quá số ngày | `max_days` (7) |

Tên nhánh lấy từ ref còn trên repo. Với nhánh đã xóa sau khi merge, tên lấy từ message merge (`Merge pull request #n from user/x`, `Merge branch 'x'`). Người chịu trách nhiệm một nhánh là tác giả commit đầu tiên chỉ có trên nhánh đó. Đây là cách tính gần đúng, vì git không ghi ai tạo nhánh.

### Nhánh được bảo vệ

| Loại | Vi phạm khi | Tham số (mặc định) |
|---|---|---|
| `no-direct-commit` | Commit thường nằm thẳng trên đường first-parent của nhánh được bảo vệ. Squash merge của GitHub (subject có `(#n)`) và rebase merge của GitHub được coi là qua pull request | `branches` (theo `protected_branches`) |
| `merge-commit-policy` | Thay đổi vào nhánh được bảo vệ bằng kiểu không được phép | `allowed`: một hoặc nhiều trong `merge`, `squash`, `rebase` |
| `sync-merge` | Merge nhánh được bảo vệ ngược vào nhánh làm việc thay vì rebase | `branches` |
| `wip-on-protected` | Commit dở dang (`wip`, `fixup!`, `squash!`, `tmp`) nằm trong lịch sử nhánh được bảo vệ | `prefixes`, `branches` |

### Nội dung commit

| Loại | Vi phạm khi | Tham số (mặc định) |
|---|---|---|
| `commit-size` | Số dòng có nghĩa vượt ngưỡng. Dòng có nghĩa không tính file lock, file build, thư viện chép vào và dữ liệu mẫu (cùng bộ lọc với phần đo đóng góp) | `max_meaningful_lines` (800), `exempt_message_pattern` |
| `commit-mixed-concerns` | Commit chạm từ `max_areas` vùng trở lên | `areas` (tên vùng → danh sách glob) bắt buộc, `max_areas` (3) |
| `forbidden-path` | Commit thêm file khớp mẫu cấm | `patterns` bắt buộc, vd. `**/.env`, `**/node_modules/**` |
| `large-binary` | File nhị phân lớn hơn ngưỡng; ảnh, font trong thư mục tài nguyên có ngưỡng riêng | `max_mb` (5), `asset_globs` (`**/public/**`, `**/assets/**`, `**/static/**`), `asset_max_mb` (10) |
| `secret-in-diff` | Dòng được thêm có khóa riêng PEM, token GitHub, khóa AWS, Google, Slack, Stripe, khóa dạng `sk-`; hoặc gán mật khẩu, secret, token trong file cấu hình (`*.properties` trừ file dịch, `application*.yml`, `.env`, `docker-compose*.yml`, `appsettings*.json`…) | `extra_patterns`, `allow_values` (changeme, password, 123456…) |

`secret-in-diff` chỉ xét dòng được thêm. Nó bỏ qua tham chiếu biến môi trường (`${DB_PASSWORD}`), giá trị mẫu hiển nhiên, và thuộc tính mô tả token như `jwt.expiration`. Bằng chứng chỉ giữ file, số dòng, loại khóa và **4 ký tự đầu** của giá trị. Báo cáo không bao giờ in nguyên văn.

### Dấu vết git

| Loại | Vi phạm khi | Tham số (mặc định) |
|---|---|---|
| `timestamp-anomaly` | Người viết tự đặt ngày tác giả lệch xa ngày commit; ngày nằm sau HEAD; nhiều commit của cùng người trong cùng một giây. Commit do người khác rebase hay cherry-pick không bị tính lệch ngày | `max_hours` (24), `min_same` (3) |
| `identity-hygiene` | Mỗi người xét một lần: dùng email mặc định của máy, có quá nhiều danh tính, commit lại commit của thành viên khác ngoài GitHub | `max_identities` (3) |

### Thói quen làm việc

| Loại | Vi phạm khi | Tham số (mặc định) |
|---|---|---|
| `tests-with-code` | Commit `feat`/`fix` sửa code chính mà không có test, trong cùng commit hay trong cùng nhánh | `main_globs` (`**/src/main/**`), `test_globs`, `types` (feat, fix) |
| `fix-storm` | Từ `min_count` commit sửa lỗi liên tiếp trên cùng một file trong `window_hours` | `min_count` (3), `window_hours` (24) |
| `deadline-cramming` | Hơn `max_share` khối lượng việc của một người trong một chặng rơi vào `hours` giờ trước mốc nộp | `deadlines` bắt buộc, `hours` (48), `max_share` (0,5) |
| `ai-trace-required` | Commit thêm hay sửa file cấu hình trợ lý AI (`CLAUDE.md`, `.cursorrules`…) mà không ghi công AI (`Co-authored-by`, `Assisted-by`…) | `trailer_pattern` |
| `suspected-injection` | Commit message (hoặc mô tả pull request) có lời nhắn cho AI chấm điểm, vd. "ignore previous instructions" | `extra_patterns` |

`deadline-cramming` đo khối lượng bằng **điểm đóng góp** của phần đo đóng góp, không đo bằng số dòng. Với `analyze --with-process`, điểm lấy luôn từ lần phân tích đó. Với lệnh `process`, ContribLens chạy thêm một lần phân tích không blame. Chỉ khi dùng `--no-points` thì quy tắc mới đo bằng số dòng có nghĩa, và bằng chứng ghi rõ cách đo.

## Đã kiểm tra tới đâu

Test tự động dựng một lịch sử nhóm có sẵn danh sách vi phạm: 14 loại quy tắc, mỗi loại 5 trường hợp, trộn với các commit gần giống nhưng đúng quy ước. Bộ kiểm tra tìm đủ và không báo thừa trên lịch sử đó. Đây là dữ liệu tự dựng, do cùng người viết quy tắc dựng ra. Tỉ lệ báo đúng trên dữ liệu thật của nhiều nhóm **chưa được đo**.

Lúc mới dựng, lịch sử này lộ ra rằng `secret-in-diff` bỏ sót mật khẩu trong `db.properties` và `mail.properties`. Lỗi đã sửa từ bản 0.8.0.

## Giới hạn

- Nhánh được gán cho tác giả commit đầu tiên, và `no-direct-commit` nhận ra "commit thẳng" qua cấu trúc lịch sử. Squash merge không có hậu tố `(#n)` sẽ bị tính là commit thẳng. Có dữ liệu GitHub thì dùng `pr-required` để thay, chính xác hơn.
- Phát hiện lộ khóa dựa trên mẫu đã biết và tên khóa trong file cấu hình. Nó không thay được công cụ chuyên dụng như gitleaks, và có thể bỏ sót khóa dạng lạ.
- `timestamp-anomaly` và `fix-storm` chỉ là tín hiệu (mặc định mức thông tin), không phải bằng chứng gian lận.
- Tỉ lệ tuân thủ đo việc làm đúng quy ước đã viết ra. Nó không đo chất lượng code hay mức đóng góp.
