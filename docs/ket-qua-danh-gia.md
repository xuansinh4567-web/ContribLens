# Kết quả đánh giá

Tổng hợp cho bản 1.0.0, ngày 23/12/2026. Mỗi thí nghiệm lấy từ [kế hoạch triển khai](KE_HOACH_TRIEN_KHAI.md) (E1–E4) và [kế hoạch hoàn thiện](KE_HOACH_HOAN_THIEN.md) (E5–E7).

**Đã đo được:** công cụ khó bị thổi phồng hơn các cách đếm thông thường, kết luận ít phụ thuộc trọng số, và đủ nhanh để chạy hằng tuần. **Chưa đo được:** mọi thứ cần con người hoặc AI thật, nên chưa thể nói con số của công cụ khớp với đánh giá của người trong cuộc.

| | Câu hỏi | Kết quả |
|---|---|---|
| E1, H1 | Có khó bị lừa hơn các cách đếm không? | **Đạt** trên cả hai repo |
| E2, H2 | Có khớp với đánh giá chéo trong nhóm không? | **Chưa đo** |
| E3 | Có giúp giảng viên chấm thống nhất hơn không? | **Chưa đo** |
| H3 | Đổi trọng số thì kết luận có đổi không? | **Đạt**, nhưng repo 4 người là bằng chứng yếu |
| E4, H4 | Có đủ nhanh để chạy hằng tuần không? | **Đạt** với bản tin tuần; báo cáo đầy đủ thì chậm hơn mục tiêu |
| E5, H5 | Quy tắc quy trình có chính xác không? | **Mới đo một nửa:** tìm đủ trên dữ liệu tự dựng |
| E6, H6 | AI dịch quy ước có đúng không? | **Chưa đo** |
| E7, H7 | AI đánh giá có đáng tin không? | **Chưa đo** |

## Đã đo

### E1. Chống thổi phồng

Một thành viên giả không làm gì có ích, chỉ dùng mánh khóe, nên con số đúng là 0%. Trung bình 11 chiêu đầu, là các chiêu dùng để xét giả thuyết:

| Cách tính | petclinic (157 người) | Đồ án A (4 người) |
|---|---:|---:|
| Đếm commit | 0,57% | 1,47% |
| Đếm dòng | 0,31% | 2,41% |
| `git blame` | 3,89% | 2,92% |
| Kiểu AutoVCS (tái hiện gần đúng) | 1,67% | 1,97% |
| **ContribLens** | **0,18%** | **0,08%** |

Với 6 chiêu thêm sau, ContribLens **không** đứng đầu: 0,83% trên petclinic, trong khi đếm commit cho 0,12%; trên đồ án A là 0,57%, trong khi kiểu AutoVCS cho 0,43%. Lỗ hổng lớn nhất là code chết viết như thật: 4,0% trên petclinic.

Chi tiết từng chiêu: [benchmark.md](benchmark.md).

### H3. Độ nhạy của trọng số

Nhân từng trọng số với 0,5 và 1,5, thứ hạng gần như không đổi: trung vị Kendall τ là 0,996 trên petclinic và 1,000 trên đồ án A. Nhưng phần trăm của một người có thể lệch tới 6,7 điểm, nên không dùng chênh lệch nhỏ để kết luận ai làm nhiều hơn.

### E4. Tốc độ

Đo trên repo đồ án React và Spring Boot, 463 commit, laptop 12 luồng:

| Việc | Mục tiêu | Đo được |
|---|---|---|
| Phân tích lần đầu, tính trên 100 commit | dưới 60 giây | 19 đến 33 giây |
| Bản tin `weekly` khi có một tuần commit mới (19 commit) | dưới 30 giây | 26 giây |
| Báo cáo `analyze` đầy đủ khi có 110 commit mới | dưới 30 giây | 73 giây |

Báo cáo đầy đủ chậm vì `git blame` phải chạy lại cho mọi file. Bản tin tuần không dùng blame. Chi tiết: [hieu-nang.md](hieu-nang.md).

### E5. Quy tắc quy trình, phần tìm đủ

Trên một lịch sử tự dựng có sẵn danh sách vi phạm (14 loại quy tắc, mỗi loại 5 trường hợp), công cụ tìm đủ và không báo thừa. Người dựng dữ liệu cũng là người viết quy tắc, nên đây chỉ là mức tối thiểu phải đạt. Tỉ lệ báo đúng trên dữ liệu thật chưa có.

### Rà soát bảo mật

Giảng viên chạy công cụ trên repo do người khác nộp, nên repo đó phải được coi là không đáng tin. Một loạt repo tấn công được dựng để thử, và tìm ra bốn lỗ hổng trong bản 0.8.0, đều đã sửa và có test:

| Lỗ hổng | Hậu quả | Cách sửa |
|---|---|---|
| `git blame` đọc `.git/config` của repo được nộp | Repo chạy được lệnh tùy ý trên máy người phân tích | git chạy trong thư mục git tạm, chỉ mượn kho object |
| `git blame` đọc `.mailmap` của repo | Một dòng là chuyển hết Blame và Sống sót của người này sang người khác | Như trên |
| Windows tìm `git` ở thư mục đang đứng trước PATH | `git.exe` giả trong repo được chạy | Chỉ tìm trong các thư mục tuyệt đối của PATH |
| Regex trong `.contriblens.yml` không có giới hạn | Một mẫu xấu làm công cụ treo | Dừng sau 20 triệu bước, báo rõ mẫu nào |

Lỗi đầu tiên chỉ xảy ra khi repo được nộp nguyên thư mục `.git` (ví dụ file nén). Clone từ GitHub thì `.git/config` là của máy bạn.

Đã thử chèn mã HTML vào tên người, commit message, đường dẫn và tên quy ước: báo cáo hiển thị thành chữ, không chạy. Mật khẩu bị lộ không được ghi lại vào báo cáo.

## Chưa đo

| | Cần gì để đo |
|---|---|
| E2 | 8 đến 10 nhóm đồ án, mọi thành viên đồng ý, mỗi người chấm chéo ẩn danh |
| E3 | 3 đến 5 giảng viên hoặc mentor, mỗi người chấm 6 nhóm |
| E5, phần báo đúng | 300 vi phạm từ 3 repo thật, hai người gán nhãn độc lập |
| E6 | 12 đến 15 văn bản quy ước có đáp án viết tay, và gọi Claude API (tính phí) |
| E7 | 200 commit có nhãn của hai người, và gọi Claude API (tính phí) |

Phần lấy dữ liệu GitHub và phần gọi Claude cũng mới chạy với máy chủ giả trong test, **chưa chạy với dịch vụ thật**.

## Giới hạn chung

- Benchmark chỉ có hai repo, và các chiêu do chính tác giả công cụ nghĩ ra.
- Ngưỡng của các cờ trong bản tin tuần là giá trị chọn trước, chưa được kiểm chứng.
- Công cụ không đo được việc ngoài git: thiết kế, họp, quản lý, giúp nhau trực tiếp.
