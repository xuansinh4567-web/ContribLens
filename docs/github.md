# Dữ liệu GitHub

Lịch sử git không cho biết ai duyệt pull request, ai bấm merge, CI xanh hay đỏ lúc merge. Thêm `--github`, ContribLens lấy những thông tin đó từ GitHub để làm ba việc:

1. Chấm 12 loại quy tắc về pull request, review, CI và issue.
2. Chia điểm commit squash cho đúng người đã viết từng phần.
3. Đếm phần phối hợp của mỗi người: pull request, review, nhận xét, issue.

Công cụ chỉ đọc, không ghi gì lên GitHub.

## Dùng

```bash
# Đặt token trong biến môi trường (PowerShell: $env:GITHUB_TOKEN = "...")
export GITHUB_TOKEN=...
java -jar cli/target/contriblens.jar process <thư mục repo> --github --out report

# Đo đóng góp, chia điểm commit squash và chấm quy trình trong một báo cáo
java -jar cli/target/contriblens.jar analyze <thư mục repo> --github --out report
```

| Tùy chọn | Ý nghĩa |
|---|---|
| `--github` | Lấy dữ liệu từ GitHub REST API, có cache ở `~/.contriblens/github` |
| `--use-gh` | Không có biến môi trường thì lấy token bằng `gh auth token` (GitHub CLI) |
| `--offline` | Chỉ dùng dữ liệu đã có trong cache, không gọi mạng |
| `--github-repo nhom3/do-an` | Chỉ định repo, mặc định suy từ remote `origin` |
| `--github-snapshot <file>` | Dùng lại bản chụp của một lần chạy trước |

## Token

| Repo | Token cần có |
|---|---|
| Công khai | Không bắt buộc. Không có token thì GitHub chỉ cho 60 lần gọi mỗi giờ, không đủ cho nhóm có vài chục pull request |
| Riêng tư | Token classic có quyền `repo` |

Token fine-grained giới hạn được từng repo và chỉ cho đọc, nên an toàn hơn. Tuy vậy, tài liệu của GitHub không nói rõ loại token này đọc được kết quả GitHub Actions (check run) của repo riêng tư. Nếu GitHub từ chối, ContribLens vẫn chạy tiếp, bỏ qua quy tắc `merge-on-red` ở những pull request không đọc được và ghi điều đó vào báo cáo.

Token chỉ nằm trong header gửi tới `api.github.com`. Nó không được ghi vào báo cáo, cache hay log, và không được gửi theo khi GitHub chuyển hướng sang máy chủ khác.

## Đối chứng

Mỗi lần chạy với dữ liệu GitHub, thư mục báo cáo có thêm `forge-snapshot.json.gz`. Người khác chạy lại bằng `--github-snapshot forge-snapshot.json.gz` trên cùng commit, cùng quy ước và cùng phiên bản công cụ sẽ nhận được `process.json` giống hệt từng byte. Báo cáo in 12 ký tự đầu của SHA-256 dữ liệu để so nhanh.

**Bản chụp chứa tên, email và nội dung pull request của cả nhóm.** Chỉ đưa cho người được phép xem repo.

## Các quy tắc

Bốn bộ mẫu đều có sẵn một số quy tắc trong bảng này. Chạy không có dữ liệu GitHub thì chúng được bỏ qua, và báo cáo ghi rõ đã bỏ qua những quy tắc nào.

| Loại | Vi phạm khi | Người chịu trách nhiệm | Tham số (mặc định) |
|---|---|---|---|
| `pr-required` | Commit nằm thẳng trên nhánh được bảo vệ mà không thuộc pull request nào | Tác giả commit | `branches` |
| `pr-approval` | Merge khi chưa đủ người khác tác giả duyệt, tính theo review cuối của mỗi người trước lúc merge | Người bấm merge | `min_approvals` (1), `branches` |
| `self-merge` | Tác giả tự merge khi chưa ai khác review | Tác giả | `branches` |
| `pr-size` | Số dòng có nghĩa vượt ngưỡng | Tác giả | `max_meaningful_lines` (1000) |
| `pr-description` | Mô tả trống hoặc quá ngắn sau khi bỏ phần mẫu chưa điền | Tác giả | `min_chars` (30) |
| `pr-links-issue` | Không nhắc và không liên kết issue nào | Tác giả | `pattern` (`#12`, `ABC-12`, link issue) |
| `rubber-stamp-review` | Duyệt pull request lớn chỉ sau vài phút, không nhận xét gì | Người duyệt | `max_minutes` (5), `min_lines` (200) |
| `merge-on-red` | Merge khi CI thất bại hoặc chưa chạy xong | Người bấm merge | `allow_pending` (false), `branches` |
| `review-latency` | Được yêu cầu review nhưng quá hạn, trong khi pull request còn mở và chưa ai khác review | Người được yêu cầu | `max_hours` (48) |
| `pr-lifetime` | Pull request mở quá lâu | Tác giả | `max_days` (7) |
| `force-push-after-review` | Force-push sau khi đã có người review | Người force-push | |
| `issue-assigned` | Issue bị đóng mà chưa giao cho ai | Người đóng issue | |

`pr-required` là bản chính xác của `no-direct-commit`. Đừng dùng cả hai, vì một commit thẳng sẽ bị tính hai lần. Các bộ mẫu dùng `no-direct-commit` để chạy được cả khi không có dữ liệu GitHub.

Miễn trừ một pull request trong `.contriblens.yml`:

```yaml
waivers:
  - rule: PR-APPROVAL
    pull_request: 17
    reason: "Sửa gấp trước buổi demo, cả nhóm đồng ý"
    approved_by: "Giảng viên"
```

## Chia điểm commit squash

Khi pull request được merge bằng squash, GitHub gộp mọi commit thành một, thường đứng tên người mở pull request. Có dữ liệu GitHub, ContribLens chia điểm của commit đó theo số dòng có nghĩa mỗi người đã viết trong các commit gốc. Báo cáo ghi "squash, được 80% điểm theo số dòng đã viết" ngay tại commit.

Muốn chia được, các commit gốc phải có trong bản clone. Nhánh đã xóa sau khi merge thì tải lại bằng:

```bash
git fetch origin "+refs/pull/*/head:refs/pull/*/head"
```

Các ref này nằm ngoài `refs/heads` và `refs/remotes`, nên không bị tính là nhánh của nhóm. Thiếu commit gốc thì điểm giữ nguyên cho người đứng tên và các đồng tác giả, và báo cáo ghi số commit không chia được.

## Phối hợp

Bảng "Phối hợp trên GitHub" đếm cho mỗi người: pull request đã mở, đã được merge, đã review, số lượt review có nhận xét thật, số nhận xét trên code của người khác, và số issue đóng nhờ pull request (`Closes #12`). Lượt review chỉ bấm duyệt hoặc ghi "LGTM", "ok" không tính là có nhận xét.

Các con số này **không quy ra điểm và không cộng vào phần trăm đóng góp**. Chưa có cơ sở nào để nói một lượt review đáng bao nhiêu dòng code, nên người đọc tự cân nhắc.

## Giới hạn

- Nhánh bị xóa mà chưa từng mở pull request thì không còn dấu vết trên GitHub. Công cụ không thấy được.
- Trạng thái CI là trạng thái lúc lấy dữ liệu. Chạy lại CI sau khi merge sẽ đổi kết quả của `merge-on-red`.
- Số lượt duyệt bắt buộc của nhánh được bảo vệ chỉ đọc được khi token có quyền admin. Không có quyền thì báo cáo ghi "không biết".
- GitHub không cho biết ai tạo nhánh.
- Tài khoản GitHub được nối với thành viên qua file alias (`@login`), email noreply, rồi tới commit của chính tài khoản đó. Tài khoản không nối được thì báo cáo liệt kê ra và không quy vi phạm nào cho ai.
- Chỉ hỗ trợ GitHub. Repo ở GitLab hay Bitbucket chỉ dùng được 23 loại quy tắc dựa trên git.
