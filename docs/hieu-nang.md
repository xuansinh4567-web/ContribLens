# Hiệu năng

Số đo của mục A8 trong [kế hoạch hoàn thiện](KE_HOACH_HOAN_THIEN.md): chạy song song, lưu kết quả giữa các lần chạy.

## Cách đo

- Máy: laptop Windows 11, 12 luồng, JDK 21, heap mặc định (4 GB). Máy tự hạ xung khi nóng, nên cùng một lần chạy có thể chậm gần gấp đôi lúc khác. Vì vậy mỗi bảng dưới đây là bản cũ và bản mới chạy liền nhau.
- Bản cũ là commit `39c8fca` (hết A7), bản mới là `8fafd4e`.
- Hai repo: spring-petclinic (1.056 commit) và repo đồ án SWP391 (463 commit, React + Spring Boot). Chạy đầy đủ, có RefactoringMiner và git blame.
- Kết quả không được đổi: báo cáo JSON của hai bản được so theo từng commit, từng file (điểm, đơn vị thay đổi, lý do) và từng thành viên, sau khi sắp lại thứ tự khóa. Mọi lần đo trong tài liệu này đều ra 0 khác biệt.

## Kết quả

Chạy đầy đủ, tính bằng giây:

| Repo, trạng thái máy | Bản cũ | Bản mới, lần đầu | Bản mới, chạy lại không có commit mới |
|---|---:|---:|---:|
| SWP391, bình thường | 233 | 89 | 5,4 |
| SWP391, đang hạ xung | 396 | 151 | 8,8 |
| petclinic, đang hạ xung | 63 | 30 | 5,9 |

Mục tiêu của A8 là SWP391 dưới 150 s lần đầu và dưới 20 s lần chạy lại. Lúc máy bình thường thì đạt (89 s và 5 s). Lúc máy hạ xung, mọi bước chậm khoảng 1,7 lần và lần đầu mất 151 s. Ở cả hai trạng thái, bản mới chỉ mất khoảng 38% thời gian của bản cũ.

Từng bước của SWP391 lúc máy hạ xung:

| Bước | Bản cũ | Bản mới, lần đầu | Bản mới, chạy lại |
|---|---:|---:|---:|
| Đọc lịch sử và diff | 3,1 | 3,3 | 3,4 |
| Chấm điểm từng commit (gồm RefactoringMiner) | 228,2 | 82,7 | 3,7 |
| git blame | 162,9 | 63,4 | 0,5 |

Khi có commit mới, chỉ phần mới được tính. Thử với SWP391 lùi về 30 commit trên nhánh chính (110 commit tính cả các nhánh được merge vào), rồi phân tích lại bản đầy đủ: lần sau dùng lại 2.056 kết quả, tính mới 911, mất 73 s so với 89 s khi chạy từ đầu. Phần lớn thời gian còn lại là git blame (39 s), vì blame phải chạy lại hết mỗi khi đầu nhánh đổi. Các tuần cuối của đồ án cũng là lúc có những commit lớn nhất, nên RefactoringMiner vẫn tốn nhiều.

Bản tin `weekly` không dùng blame nên nhanh hơn. Đo ngày 23/12/2026 trên cùng repo, đã có kết quả lưu từ một tuần trước đó: một tuần mới (19 commit) mất 26 giây, chạy lại mất 16 giây.

## Đã làm gì

**1. Rút gọn edit script trong thời gian tuyến tính.** GumTree sinh edit script rồi gộp các nút được thêm hay xóa cả cây thành một thao tác. Bước gộp của thư viện duyệt lại cây con cho mỗi nút, nên chậm với file lớn. `EditScripts.simplified` làm cùng việc đó trong một lượt và nhớ kết quả từng nút, giữ nguyên thứ tự thao tác. Nhanh hơn 4 đến 15% tùy repo.

**2. Chấm điểm song song.** Chấm một commit được tách làm hai phần:

- **Phần chỉ phụ thuộc chính commit đó:** đọc file, chạy RefactoringMiner, diff cú pháp từng file. Phần này chạy trên `ForkJoinPool`. Các file của cùng một commit cũng được diff song song, và mỗi luồng được chạy trước tối đa 16 commit.
- **Phần phụ thuộc các commit trước:** nhận code trùng, trần viết lại liên tục, xóa file người khác vừa thêm. Phần này chạy tuần tự đúng thứ tự cũ trên luồng chính, nên kết quả không đổi.

Kích thước file dùng cho trần viết lại được tính sẵn ở phần song song khi chắc chắn cần đến: file mới thêm, hoặc file mà riêng commit đó đã vượt ngưỡng. Các trường hợp khác vẫn tính khi cần.

**3. Bỏ khóa khi dựng cây cú pháp.** `TypeSet.type` của GumTree có `synchronized` và được gọi cho mọi nút, nên các luồng phải chờ nhau. Cây từ tree-sitter giờ dùng bảng loại nút riêng, không khóa.

**4. git blame song song.** Mỗi file chạy một tiến trình `git blame`, số luồng bằng số luồng CPU. Kết quả được cộng theo đúng thứ tự file. Bước này giảm từ 105 s xuống 38 s lúc máy bình thường.

**5. RefactoringMiner chỉ chạy khi có gì để so.** Merge commit đã được bỏ qua từ trước. Giờ commit chỉ thêm, hoặc chỉ xóa, file Java cũng không gọi RefactoringMiner. Các trường hợp này cũng không được ghi vào cache.

**6. Lưu kết quả giữa các lần chạy.** Chi tiết ở mục dưới.

Số luồng mặc định bằng số luồng CPU, đổi được bằng `-Dcontriblens.threads=N`. Riêng bước chấm điểm của SWP391, không tính RefactoringMiner và blame, đo cùng lúc máy hạ xung:

| Số luồng | Thời gian (s) |
|---:|---:|
| Bản cũ | 107 |
| 1 | 88 |
| 12 | 40 |

## Bộ nhớ đệm

- **Nơi lưu:** `~/.contriblens/cache/`, mỗi đường dẫn repo một file. SWP391 tốn 3 MB, petclinic 0,75 MB. Kế hoạch ban đầu đặt cache trong repo (`.contriblens-cache/`), nhưng như vậy một repo nộp cho giảng viên có thể mang sẵn kết quả giả, nên cache được chuyển ra thư mục người dùng.
- **Khóa:** theo nội dung, nên vẫn đúng khi lịch sử thêm commit hay repo được clone lại ở cùng chỗ.
  - Diff: ngôn ngữ, file test hay không, blob cũ, blob mới, các cặp đổi tên RefactoringMiner tìm được.
  - RefactoringMiner: đường dẫn và blob của các file Java trước và sau.
  - git blame: commit đầu nhánh và đường dẫn. Blame của đầu nhánh cũ bị bỏ khi ghi.
- **Định dạng:** nhị phân tự viết, chuỗi lặp lại chỉ ghi một lần, không dùng Java serialization. Một file hỏng chỉ làm mất cache, không chạy được code lạ. File được ghi ra file tạm rồi đổi tên, nên hai lần chạy cùng lúc không làm hỏng nhau.
- **Khi nào bị bỏ:** file hỏng; file của phiên bản thuật toán khác; file của bản build khác (so theo kích thước và thời điểm sửa file jar). Chạy từ thư mục class, như khi chạy test, thì cache chỉ dùng được trong cùng một lần chạy JVM.
- **Tắt:** `--no-cache` không đọc và không ghi cache. Báo cáo ghi rõ đã dùng lại bao nhiêu kết quả.

## Giới hạn

- **git blame chạy lại toàn bộ** mỗi khi đầu nhánh đổi. Có thể dùng lại blame của file không bị commit mới nào chạm tới, nhưng cần chứng minh đúng với merge và với việc theo dấu code di chuyển giữa file, nên chưa làm.
- **RefactoringMiner chạy song song kém:** tổng thời gian cộng các luồng tăng từ 44 s lên khoảng 155 s. Thời gian thực vẫn giảm vì nó chạy cùng lúc với việc diff. Chưa tìm hiểu nguyên nhân.
- **Phần diff trong cache không bao giờ tự nhỏ lại.** Xóa `~/.contriblens/cache` để làm sạch.
- **Bộ nhớ:** mỗi luồng giữ tối đa 16 commit đã chuẩn bị. Với hai repo trên, heap mặc định là đủ.
