# Thiết kế: app giới hạn giờ xem TV cho con

Trạng thái: chờ duyệt · 2026-12-27 · Sẽ chuyển sang repo riêng khi bắt đầu làm.

Ghi chú: mục đánh dấu **(đề xuất)** là mình tự điền, bạn chưa quyết.

## 1. Mục đích

Giới hạn giờ xem TV (Sony) cho hai bé, mỗi bé một quỹ giờ, bố mẹ đổi linh hoạt. Tính năng có sẵn của TV không đủ linh hoạt.

## 2. Mục tiêu và ngoài phạm vi

**Mục tiêu**
- Đặt số giờ mỗi ngày cho từng bé, sửa được bất cứ lúc nào.
- Điều khiển từ điện thoại cùng Wi-Fi.
- Hết giờ thì TV bị khoá.

**Chưa làm**
- Điều khiển khi ở ngoài nhà (để sau; không viết luật giờ dính chặt vào web server).
- Lọc nội dung, giới hạn riêng từng app.
- Chống được người biết dùng adb hoặc khôi phục cài đặt gốc. **(đề xuất)**

**Coi là thất bại nếu:** con lách được bằng thao tác remote thông thường, hoặc bố mẹ bị phiền tới mức tắt app.

## 3. Các cách đã cân nhắc

| Cách | Đánh đổi | Kết quả |
|---|---|---|
| Hồ sơ trẻ em của Google TV | Không phải code, nhưng ít linh hoạt | Loại |
| A. Chỉnh ngay trên TV | Đơn giản nhất, bất tiện, lộ PIN | Loại |
| B. Điện thoại cùng Wi-Fi | Không cần máy chủ, không điều khiển từ xa được | **Chọn** |
| C. Điện thoại từ bất cứ đâu | Cần máy chủ, đăng nhập | Để sau |

## 4. Hành vi

### Mở TV
TV hiện "Ai đang xem?": Coca, Sóc, Bố mẹ. Chỉ chọn một bé, bấm một lần là vào và tính giờ cho bé đó (issue #43). Màn hình này che hết cho tới khi chọn xong.

### Tính giờ
- Tính mọi thứ trên màn hình: app, truyền hình, HDMI. **(đề xuất)**
- TV tắt hoặc ngủ thì không tính. TV bật lại thì hỏi lại "Ai đang xem?".
- Đổi người giữa chừng bằng một phím tắt hoặc biểu tượng app. **(đề xuất)**
- Quỹ giờ làm mới lúc 0 giờ, giờ thừa không cộng dồn. **(đề xuất)**
- Đặt được mức khác nhau cho ngày thường và cuối tuần. **(đề xuất)**

### Hết giờ
- Báo trước khi còn 5 phút và 1 phút. **(đề xuất)**
- Hết giờ thì màn hình khoá. Màn hết giờ đổi theo bé vừa hết giờ (Coca: thỏ, kèm ba gợi ý việc làm tiếp; Sóc: khủng long), dù bé kia còn giờ hay không. Bé kia còn giờ thì bấm "Đổi người xem" để xem tiếp.
- Nút "Đổi người xem" có hình ổ khoá nhưng chưa hỏi mã bố mẹ; có cần mã hay không sẽ quyết sau.

### Giờ đi ngủ (issue #51)
- Tắt cho tới khi bố mẹ bật trên trang điện thoại (mặc định 21:00, chỉnh từng 15 phút). Một giờ chung cho mọi ngày và cả hai bé.
- Tới giờ thì TV khoá tới 06:00, dù bé còn quỹ. Báo trước 5 phút và 1 phút.
- "Mở khoá TV" trên điện thoại bỏ giờ ngủ cho riêng đêm đó. Mã trên TV vẫn mở được chế độ bố mẹ.
- TV chưa lấy được giờ (báo năm cũ) thì không áp dụng.

### Bố mẹ
- Trang web trên điện thoại: xem ai đang được tính và còn bao nhiêu, thêm hoặc bớt giờ, khoá ngay, chuyển thời gian đã tính sang bé khác, đổi mức hằng ngày.
- Từ điện thoại cũng chọn được bé đang xem (không cần duyệt, không đổi khoá; không làm được khi TV tắt màn hình). Giao diện điện thoại gồm ba màn Hôm nay, Cài đặt, Lịch sử xem.
- Điện thoại đăng nhập bằng PIN một lần rồi nhớ. PIN không bao giờ nhập trên TV.
- Nút **Đăng xuất** (màn Cài đặt) hỏi đăng xuất khỏi đâu: **Chỉ máy này**, hoặc **Tất cả các máy** (dùng khi mất máy hoặc lộ PIN). Chọn tất cả các máy thì phải nhập PIN cũ và đặt PIN mới. Sai PIN cũ 5 lần thì chỉ máy đang nhập bị đăng xuất, máy khác không bị khoá lây. Khoá mã xác thực (TOTP) giữ nguyên.
- Mở chế độ bố mẹ: bấm nút trên điện thoại, hoặc nhập mã một lần (TOTP, ví dụ Google Authenticator) trên TV. Mã dùng rồi thì không dùng lại được.
- Chế độ bố mẹ tự thoát khi tắt TV hoặc sau 30 phút không thao tác. **(đề xuất)**
- Công tắc **"Cần bố mẹ duyệt"** (mặc định tắt): khi bật, bé chọn tên xong phải chờ bố mẹ đồng ý.

**Giới hạn của cách B cần biết:** trang web trong mạng nhà không tự đẩy thông báo tới điện thoại. Muốn duyệt hoặc kiểm tra, bạn phải mở trang. Vắng nhà khi công tắc duyệt đang bật thì các bé chỉ xem được nếu bạn đọc mã một lần cho chúng.

### Lịch sử xem
- Mục đích: theo dõi thói quen xem của hai bé thay đổi ra sao theo tuần, tháng, năm.
- TV giữ **mọi ngày**, không xoá. Mỗi ngày, mỗi bé: số giây đã xem, mức được xem, mức đặt của ngày đó, giờ được cộng hoặc bị trừ, và số giây xem trong từng giờ (0 đến 23; chưa hiện trên trang, chỉ có trong file tải về). Ngày lưu từ bản cũ chỉ có hai số đầu. Đồng hồ TV chạy lùi thì không ghi giờ.
- Lưu ở TV: bảy ngày gần nhất trong `state.json`, cũ hơn trong `history.json`. Gỡ app là mất, nên có nút tải file.
- Màn điện thoại: chọn bé; Tuần, Tháng, Năm hoặc Tuỳ chọn; lùi tới kỳ đầu tiên có dữ liệu. Gồm trung bình mỗi ngày và so với kỳ trước, tổng, số ngày không xem, số ngày xem hết giờ, số ngày được thêm giờ, biểu đồ (theo ngày; quá 31 ngày thì theo tuần; năm hoặc quá 120 ngày thì theo tháng), nhận xét, và trung bình theo thứ.
- Ngày không bật TV tính là 0 phút, kể từ ngày bắt đầu ghi. Hôm nay chưa hết nên không tính vào trung bình, so sánh và các số đếm ngày; vẫn có trong tổng và biểu đồ.
- "Xem hết giờ" là cuối ngày bé đã dùng hết mức được xem. Không đếm "vượt mức" vì hết giờ là TV khoá.
- "So với kỳ trước" lấy cùng số ngày ở đầu kỳ trước; kỳ trước bắt đầu trước ngày ghi đầu tiên thì không so.
- "Tải file (CSV)": mọi ngày, mỗi bé một dòng, tính bằng phút.

## 5. Cấu tạo (Kotlin, Android)

| Phần | Việc |
|---|---|
| Luật giờ | Kotlin thuần: quỹ, trừ giờ, làm mới, duyệt. Test được không cần TV |
| Lưu trữ | Dữ liệu trên TV, ghi định kỳ để rút điện không mất |
| Accessibility Service | Phủ màn hình chọn và khoá, chặn vào Cài đặt khi không ở chế độ bố mẹ |
| Web server trong app | Trang điều khiển và API cho điện thoại |

- Đo thời lượng bằng đồng hồ đơn điệu, nên đổi giờ hệ thống không ăn gian được. Phát hiện đổi ngày lùi để quỹ không bị làm mới hai lần.
- Địa chỉ TV: đặt IP cố định trên router, TV hiện kèm mã QR ở màn hình chọn. **(đề xuất)**
- Kết nối trong nhà là HTTP, PIN đi không mã hoá trên Wi-Fi. Chấp nhận với nhà ở. **(đề xuất)**
- TV có Google Play, tức là chạy Android TV hoặc Google TV.
- Cài bằng adb, chưa đưa lên Play Store (quyền Accessibility bị xét kỹ). **(đề xuất)**
- Khi không ở chế độ bố mẹ, chặn cả đường gỡ hoặc tắt app qua Google Play, không chỉ qua Cài đặt.

## 6. Phải thử trước khi làm (trên đúng TV Sony)

1. Màn hình phủ có che được HDMI và truyền hình không, remote có bị chặn hết không.
2. Bật được Accessibility Service không, và nó có sống qua tắt mở, rút điện không.
3. Chặn được đường vào Cài đặt và Google Play để tắt hoặc gỡ app không.
4. Web server có chạy ổn khi TV ở chế độ chờ rồi bật lại không.

Nếu 1 hoặc 2 không đạt thì phải thiết kế lại.

## 7. Để người làm tự quyết
Thư viện giao diện và web server, cách lưu dữ liệu, giao diện chi tiết.

## 8. Giao diện (mockup đã dựng)

Người dùng trên TV: **Coca** (chị, bé gái, 6 tuổi, thỏ) và **Sóc** (em, bé trai, 2 tuổi, khủng long). Chủ đề phi hành gia vũ trụ. Phần còn lại của tài liệu và các ảnh khác `01` còn ghi "Chị" là Coca, "Em" là Sóc.

Bản tương tác (riêng tư, có thể cần đăng nhập): https://claude.ai/artifact/7Gwr7PkB2bnZuWNA2xb62U

Ảnh trong `ui/` là chuẩn về giao diện. `ui/source/*.dc.html` là mã mockup, chỉ để tra màu, kích thước và hình SVG, **không phải mã để dùng lại** (app viết bằng Kotlin). Tên, số giờ, địa chỉ IP, mã QR là dữ liệu mẫu.

### 8.1 Trên TV (khung 1280×720)

**Ai đang xem?** Bấm thẻ Coca hoặc Sóc là vào luôn. Bấm "Bố mẹ" là sang màn hình nhập mã. Không có nút xác nhận.

![Ai đang xem](ui/01-tv-ai-dang-xem.png)

**Chờ duyệt** (khi bật "Cần bố mẹ duyệt") và **nhập mã một lần**

![Chờ duyệt](ui/03-tv-cho-duyet.png)
![Mã bố mẹ](ui/04-tv-ma-bo-me.png)

**Báo trước 5 phút và 1 phút** (lớp phủ phía dưới, phim vẫn chạy; nền xám trong ảnh là chỗ của phim)

![Còn 5 phút](ui/05-tv-con-5-phut.png)
![Còn 1 phút](ui/06-tv-con-1-phut.png)

**Hết giờ** (khoá màn hình): Coca và Sóc mỗi bé một màn

![Coca hết giờ](ui/07-tv-het-gio.png)
![Sóc hết giờ](ui/08-tv-em-het-truoc.png)

**Bố mẹ tạm khoá** từ điện thoại (chỉ có nút mở khoá)

![Bố mẹ tạm khoá](ui/11-tv-bo-me-khoa.png)

**Đang cập nhật** (issue #72; nền sáng, không có nút). Hiện trong lúc tải bản mới, che cả app đang chiếu; TV đang khoá thì không cập nhật nên không hiện. Trong lúc màn này che, bé không bị trừ giờ; tải quá 5 phút thì bỏ. Trái: ngôi sao, "Đang cập nhật ...", "Giữ TV bật và đừng rút mạng nhé.". Phải: thẻ trắng có phần trăm và thanh tải. Tải xong thì thẻ thêm lời dặn "Bấm Cài đặt khi TV hỏi. TV sẽ về màn chính khoảng 15 giây." trong 6 giây, rồi mới tới hộp thoại cài của Android. Lúc Android cài, app bị tắt nên không vẽ được gì.

### 8.2 Điện thoại của bố mẹ (rộng 390)

![Đăng nhập PIN](ui/09-dt-pin.png)
![Trang điều khiển](ui/10-dt-dieu-khien.png)

### 8.3 Quy ước giao diện

- Phông: Baloo 2 (đóng gói kèm app).
- Màu: nền TV `#17163A`, nền hết giờ `#18142D` (màn đi ngủ `#0F0E2B`), thẻ `#2A2866`, chữ `#FFF8EC`, vàng (focus, nút chính) `#FFD23F`.
- Điều khiển bằng remote: mục đang focus phải có viền vàng rõ.
- Giờ còn lại: 1 sao = 15 phút, kèm chữ.
- Giờ mẫu (ngày thường / cuối tuần): Chị 60 / 90 phút, Em 30 / 45 phút.

### 8.4 Giới hạn đã biết và câu hỏi còn mở (chưa quyết, người lập kế hoạch hãy hỏi lại)

1. Bé có thể chọn hồ sơ của bé kia để xem tiếp. Cân nhắc mật khẩu hình hoặc bắt bố mẹ duyệt.
2. Em 2 tuổi khó tự chọn; bố mẹ hoặc Chị chọn giúp. Chỉ chọn được một bé, nên bé kia ngồi xem cùng thì không bị tính giờ.
3. Sao khi còn lẻ phút, hoặc khi được cộng vượt mức ngày, thì hiển thị thế nào?
4. Chưa vẽ: thao tác đổi người giữa chừng, mã nhập sai hoặc đã dùng, bị từ chối duyệt, PIN sai.
