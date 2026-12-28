# Theo dõi hằng tuần

Lệnh `weekly` ghi bản tin một tuần: cờ cần xem lại, đóng góp và mức tuân thủ quy ước của từng người. Mục đích là thấy vấn đề khi nhóm còn kịp sửa, thay vì đợi tới lúc chấm.

![Bản tin tuần của nhóm mẫu: ba cờ cần xem lại và bảng từng thành viên](images/ban-tin.png)

## Dùng

```bash
git -C do-an fetch
java -jar contriblens.jar weekly do-an --aliases nhom3.txt --out ban-tin-nhom3
```

Mỗi lần chạy ghi ba file, vd. `2026-W51.html` để đọc, `2026-W51.md` để dán vào email hay nhóm chat, `2026-W51.json` cho công cụ khác.

- Mặc định là tuần có ngày hôm qua, nên chạy vào Chủ nhật hay thứ Hai đều ra tuần vừa rồi. Xem tuần khác bằng `--week 2026-W48`.
- Tuần tính từ thứ Hai tới hết Chủ nhật, giờ Việt Nam.
- Giữ nguyên thư mục `--out` giữa các tuần. Bản tin sau đọc bản tin trước để biết lịch sử có bị viết lại không.
- Thêm `--github` để có cờ về review (xem [github.md](github.md)).

## Các cờ

Cờ là gợi ý để hỏi nhóm, không phải kết luận.

| Cờ | Khi nào bật |
|---|---|
| Vi phạm nghiêm trọng | Có vi phạm mức nghiêm trọng (lộ khóa, mật khẩu) trong tuần, hoặc trong commit cũ vừa được đưa lên nhánh. Đánh dấu cần xử lý ngay |
| Lịch sử bị viết lại | Commit đầu nhánh của bản tin trước không còn trên nhánh (force-push). Đánh dấu cần xử lý ngay |
| Im lặng | Hai tuần liền có đóng góp dưới 5% mức trung bình một người, trong khi nhóm vẫn làm việc cả hai tuần. Hoặc có tên trong file alias mà chưa có commit nào |
| Dồn hạn | Quy tắc `deadline-cramming` bị vi phạm ở mốc nộp nằm trong tuần |
| Tuân thủ giảm | Tỉ lệ tuân thủ của một người thấp hơn trung bình 3 tuần trước hơn 20 điểm (mỗi tuần cần ít nhất 5 lần xét) |
| Bỏ qua review | Hơn một nửa số pull request merge trong tuần không có người khác review trước khi merge (từ 2 pull request) |
| Nghi thổi phồng | Phần trăm số dòng trong tuần lớn hơn 3 lần phần trăm đóng góp (từ 200 dòng và 10% số dòng) |
| Lệch tải | Nhóm từ 4 người mà một người viết hơn 60% code và giao diện tính tới tuần đó |
| Danh tính lạ | Commit trong tuần đến từ email không có trong file alias |

## Đề nghị miễn trừ

Người viết commit có lý do chính đáng thì ghi vào cuối commit message:

```
feat: nhập dữ liệu tỉnh thành

Process-Exception: COMMIT-SIZE dữ liệu tải từ Tổng cục Thống kê
```

Dòng này chỉ là đề nghị, vi phạm vẫn tính. Báo cáo liệt kê các đề nghị kèm sẵn dòng miễn trừ. Người duyệt chép dòng đó vào khối `waivers` của `.contriblens.yml` và điền tên mình.

## Xác nhận kết quả AI

Quy tắc [`llm-judge`](ai.md#quy-tắc-llm-judge) chỉ cho ra gợi ý. Người duyệt xem rồi quyết định:

```bash
java -jar contriblens.jar ai list
java -jar contriblens.jar ai confirm --rule CM-DUNG-THAY-DOI --subject 1a2b3c4 --by "Tên người duyệt"
java -jar contriblens.jar ai reject  --rule CM-DUNG-THAY-DOI --subject 5d6e7f8 --by "Tên người duyệt" --note "Message đủ rõ"
```

Quyết định được lưu ở `.contriblens-ai-reviews.json`. Commit file này vào repo thì các mục đã duyệt mới tính vào tỉ lệ tuân thủ, kể cả ở lần chạy không dùng AI. Lệnh `ai list` cũng cho biết người duyệt đồng ý với AI bao nhiêu lần.

## Chạy tự động

Windows, mỗi Chủ nhật lúc 20 giờ (chạy trong PowerShell, sửa đường dẫn trước):

```powershell
schtasks /Create /SC WEEKLY /D SUN /ST 20:00 /TN "ContribLens nhom 3" /TR "cmd /c git -C C:\do-an fetch && java -jar C:\contriblens\contriblens.jar weekly C:\do-an --out C:\ban-tin\nhom3 --quiet"
```

Linux hoặc macOS, trong `crontab -e`:

```
0 20 * * 0  git -C ~/do-an fetch && java -jar ~/contriblens.jar weekly ~/do-an --out ~/ban-tin/nhom3 --quiet
```

Công cụ chưa tự gửi email. Muốn biết ngay khi có người đẩy mật khẩu lên, không đợi tới cuối tuần, thì chạy lệnh này trong CI ở mỗi lần push:

```bash
java -jar contriblens.jar process . --fail-on critical --no-points
```

## Giới hạn

- Tuần tính theo ngày viết commit, mà ngày này do máy người viết ghi. Commit viết tuần trước nhưng mới push không được cộng vào tuần này. Chạy lại bản tin tuần trước để cập nhật.
- Ngưỡng của các cờ là giá trị chọn trước, chưa được kiểm chứng với giảng viên hay nhóm thật.
- "Im lặng" không có nghĩa là không làm gì. Thiết kế, họp, viết báo cáo ngoài git đều không thấy được.
