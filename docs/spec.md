# Đặc tả yêu cầu — EventTix (Mã đề 11)

Tài liệu đặc tả chi tiết các tính năng mở rộng cho hệ thống quản lý đơn vé sự kiện `eventtix-orders`, dựa trên schema `eventtix-orders/database/init.sql` và ngày hệ thống cấu hình qua `EVENTTIX_TODAY` (mặc định `2026-12-19`).

---

## 1. Mục 4.1 — Phân trang, Lọc loại vé và Huỷ đơn

### 1.1. Danh sách đơn có phân trang và lọc (`GET /api/orders`)
- **Query parameters:**
  - `status` *(tùy chọn)*: `PENDING`, `PAID`, `CANCELLED`. Nếu truyền giá trị khác (khi không rỗng) → `400`.
  - `ticketType` *(tùy chọn)*: `STANDARD`, `VIP`. Nếu truyền giá trị khác (khi không rỗng) → `400`. Có thể kết hợp đồng thời với `status` và phân trang.
  - `page` *(tùy chọn, mặc định `1`)*: Phải là chuỗi số nguyên `>= 1`. Nếu không phải số nguyên (VD: `abc`, `1.5`, `-1`) hoặc `< 1` (VD: `0`) → `400`.
  - `size` *(tùy chọn, mặc định `10`)*: Phải là chuỗi số nguyên trong khoảng `1..50`. Nếu không phải số nguyên hoặc `< 1` hoặc `> 50` → `400`.
- **Logic phân trang (sau khi lọc và sắp xếp theo `id` tăng dần):**
  - `totalItems`: Tổng số đơn khớp điều kiện lọc.
  - `totalPages`: Làm tròn lên: `totalItems == 0 ? 0 : (int) Math.ceil((double) totalItems / size)` (không chia nguyên và không ép kiểu sau khi chia nguyên).
  - Slice dữ liệu trang `page` (1-based): lấy các phần tử từ vị trí `(page - 1) * size + 1` đến `Math.min(page * size, totalItems)`.
  - Nếu `page > totalPages` (kể cả khi `totalItems == 0`): trả về HTTP `200 OK` với `orders: []`, vẫn giữ nguyên `page` (giá trị người dùng truyền), `size`, `totalItems`, `totalPages`.
- **Response (`200 OK`):**
  ```json
  {
    "orders": [ ... ],
    "page": 1,
    "size": 10,
    "totalItems": 22,
    "totalPages": 3
  }
  ```

### 1.2. Huỷ đơn (`POST /api/orders/{id}/cancel`)
- **Kiểm tra tồn tại:** Nếu không tìm thấy đơn `id` → `404`.
- **Điều kiện huỷ chuẩn (đơn `PENDING`):**
  - Chỉ huỷ được đơn có `status == PENDING` (ngoại lệ cho `PAID` của sự kiện đổi giờ xem tại Mục 4).
  - Khoảng ngày trước sự kiện: `ChronoUnit.DAYS.between(TODAY, order.event.eventDate) >= 3`. Nếu `< 3` ngày (bao gồm sự kiện diễn ra hôm nay hoặc đã qua) → `409`.
- **Cập nhật dữ liệu:** Đổi `status = CANCELLED`, **không xoá bản ghi** khỏi bảng `ticket_orders`. Đơn đã huỷ không còn giữ chỗ cho sự kiện.
- **Response (`200 OK`):** `{ "order": <TicketOrder> }`.

---

## 2. Mục 4.2 — Thêm vé vào đơn và Lịch sử thêm vé

### 2.1. Xem chi tiết đơn và lịch sử thêm vé (`GET /api/orders/{id}`)
- Nếu không tìm thấy đơn `id` → `404`.
- Trả về thông tin đơn và danh sách lịch sử thêm vé từ bảng `ticket_additions` sắp xếp theo `id` tăng dần.
- **Response (`200 OK`):**
  ```json
  {
    "order": { ... },
    "history": [
      {
        "id": 1,
        "orderId": 1,
        "oldQuantity": 4,
        "newQuantity": 7,
        "addedTickets": 3,
        "fee": 855000,
        "createdAt": "2026-12-19"
      }
    ]
  }
  ```

### 2.2. Thêm vé (`POST /api/orders/{id}/add-tickets`)
- **Request body:** `{ "addedTickets": <integer> }`.
- **Kiểm tra hợp lệ & nghiệp vụ (theo thứ tự):**
  1. `addedTickets` phải là số nguyên từ `1` đến `6` (nếu thiếu body, `null`, `<= 0`, `> 6`, hoặc không phải số nguyên) → `400`.
  2. Tìm đơn theo `id`: không tồn tại → `404`.
  3. Trạng thái đơn phải là `PENDING` (nếu `PAID` hoặc `CANCELLED`) → `409`.
  4. Ngày sự kiện phải lớn hơn hẳn ngày hệ thống: `event.eventDate.isAfter(TODAY)` (nếu `eventDate == TODAY` hoặc `eventDate < TODAY`) → `409`.
  5. Số lần đã thêm vé: `order.addCount < 2` (tối đa 2 lần; lần thứ 3 → `409`).
  6. Kiểm tra sức chứa riêng theo `(event_id, ticket_type)`:
     - `heldTickets` = tổng `quantity` của các đơn có trạng thái `PENDING` hoặc `PAID` (đơn `CANCELLED` **không** giữ chỗ).
     - Điều kiện: `heldTickets + addedTickets <= event.capacityFor(order.ticketType)`. Nếu vượt → `409`.
- **Tính phí thêm vé (`fee`):**
  - 2 vé đầu tiên trong lần thêm tính đủ `100%` giá vé (`unitPrice = event.priceFor(order.ticketType)`).
  - Từ vé thứ 3 trở đi trong lần thêm đó được giảm `15%` trên mỗi vé (tức thu `85%` giá vé cho phần `addedTickets - 2`):
    - `fullPriceCount = Math.min(addedTickets, 2)`
    - `discountedCount = Math.max(0, addedTickets - 2)`
    - `fee = fullPriceCount * unitPrice + discountedCount * unitPrice * 85 / 100`
- **Lưu trữ MySQL:**
  - Cập nhật `ticket_orders`: `quantity = oldQuantity + addedTickets`, `add_count = addCount + 1`, `added_fee = addedFee + fee` (giữ nguyên `ticket_amount` ban đầu).
  - Thêm bản ghi mới vào bảng `ticket_additions`:
    - `id` (`BIGINT AUTO_INCREMENT PRIMARY KEY`)
    - `order_id` (`BIGINT NOT NULL`, FK hoặc tham chiếu `ticket_orders.id`)
    - `old_quantity` (`INT NOT NULL`)
    - `new_quantity` (`INT NOT NULL`)
    - `added_tickets` (`INT NOT NULL`)
    - `fee` (`INT NOT NULL`)
    - `created_at` (`DATE NOT NULL`, giá trị `TODAY`)
- **Response (`200 OK`):** `{ "order": <TicketOrder>, "fee": <int>, "history": [...] }`.

---

## 3. Mục 4.3 — Thanh toán và Báo cáo bán vé

### 3.1. Thanh toán đơn (`POST /api/orders/{id}/pay`)
- **Request body (tùy chọn):** `{ "discountCode": "..." }` (nếu không truyền body hoặc `discountCode` là `null`/`""` thì hiểu là thanh toán không mã).
- **Kiểm tra hợp lệ & nghiệp vụ:**
  1. Tìm đơn theo `id`: không tồn tại → `404`.
  2. Trạng thái đơn phải là `PENDING` (đơn `PAID` hoặc `CANCELLED` → `409`).
  3. Ngày sự kiện phải từ ngày hệ thống trở đi: `!event.eventDate.isBefore(TODAY)` (tức `eventDate >= TODAY`; nếu sự kiện đã qua `< TODAY` → `409`).
  4. Kiểm tra mã giảm giá (nếu có truyền giá trị khác `null` và khác rỗng `""`):
     - Chỉ chấp nhận chính xác `"TIX10"` (**phân biệt hoa thường**; mọi mã khác như `"tix10"`, `"SALE10"` → `400`).
     - Đơn dùng mã `"TIX10"` phải có `order.quantity >= 2`. Nếu đơn chỉ có `1` vé mà truyền `"TIX10"` → `400`.
- **Công thức tính tiền:**
  - `subtotal = order.ticketAmount + order.addedFee`
  - Nếu dùng `"TIX10"`: `discount = Math.min(subtotal * 10 / 100, 150000)` (giảm `10%`, tối đa `150.000` VND).
  - Nếu không dùng mã: `discountCode = null`, `discount = 0`.
  - `finalAmount = subtotal - discount`
- **Cập nhật `ticket_orders`:** `discount_code`, `discount`, `final_amount`, `paid_date = TODAY`, `status = PAID`.
- **Response (`200 OK`):** `{ "order": <TicketOrder> }`.

### 3.2. Báo cáo bán vé theo khoảng ngày (`GET /api/reports/sales`)
- **Query parameters:**
  - `from` *(bắt buộc)*: Ngày bắt đầu theo định dạng `YYYY-MM-DD`.
  - `to` *(bắt buộc)*: Ngày kết thúc theo định dạng `YYYY-MM-DD`.
  - Thiếu `from`/`to`, rỗng, sai định dạng ngày hợp lệ (VD: `2026-02-30`, `19-12-2026`), hoặc `from.isAfter(to)` → `400`.
- **Logic tổng hợp:**
  - Lọc theo `paid_date` trong đoạn `[from, to]` (tính cả 2 đầu mút: `from <= paidDate <= to`).
  - **Chỉ tính các đơn có `status == PAID`** (loại trừ `PENDING` và `CANCELLED`, bao gồm cả đơn `PAID` đã bị huỷ sang `CANCELLED` do sự kiện đổi giờ).
- **Response (`200 OK`):**
  ```json
  {
    "from": "2026-12-01",
    "to": "2026-12-19",
    "totalOrders": 7,
    "totalTickets": 21,
    "totalTicketAmount": 8450000,
    "totalAddedFee": 0,
    "totalDiscount": 465000,
    "totalRevenue": 7985000,
    "orders": [ ... ]
  }
  ```

---

## 4. Quy tắc tự quyết cho sự kiện đổi giờ (`rescheduled = 1`)

- **Câu hỏi:** Khi một sự kiện bị đổi giờ (`events.rescheduled = 1` / `TRUE`), hệ thống có cho phép huỷ đơn đã thanh toán (`PAID`) hay không, điều kiện thời gian và mức hoàn tiền được áp dụng như thế nào?
- **Quyết định:** Cho phép huỷ đơn có trạng thái `PAID` thuộc sự kiện có `rescheduled = 1` nếu thoả điều kiện `eventDate - TODAY >= 3` ngày. Khi huỷ thành công, hệ thống hoàn **100%** `finalAmount` vào trường `refundAmount` (`refund_amount = final_amount`) và đổi trạng thái đơn sang `CANCELLED` (không xoá dòng).
- **Lý do:**
  - Khách hàng đã thanh toán trước khi sự kiện thay đổi thời gian nên cần được bảo vệ quyền lợi hoàn 100% số tiền thực trả (`finalAmount`) nếu lịch mới không phù hợp.
  - Giữ ngưỡng `eventDate - TODAY >= 3` ngày nhất quán với quy tắc huỷ đơn `PENDING`, giúp ban tổ chức có thời gian điều phối lại vé giải phóng.
  - Lưu riêng `refundAmount` và chuyển `status = CANCELLED` (giữ nguyên `finalAmount` và `paidDate`) đảm bảo minh bạch đối soát và tự động loại đơn đã hoàn khỏi doanh thu `PAID` trong báo cáo bán vé.
- **Ca kiểm cụ thể (với `TODAY = 2026-12-19` và dữ liệu `init.sql`):**
  - **Đầu vào:** Đơn `#3` (*Le Thu Ha*, sự kiện `#2 - Jazz by the Lake`, `event_date = 2026-12-26`, `rescheduled = TRUE`, `ticket_type = STANDARD`, `quantity = 2`, `status = PAID`, `final_amount = 800000`, `paid_date = 2026-12-15`, `refund_amount = 0`).
  - **Kiểm tra điều kiện:** `rescheduled == TRUE` và `2026-12-26 - 2026-12-19 = 7 >= 3` ngày.
  - **Kết quả mong đợi khi gọi `POST /api/orders/3/cancel`:** HTTP `200 OK`, đơn `#3` có `status = "CANCELLED"`, `refundAmount = 800000`, `finalAmount = 800000`, giải phóng 2 vé `STANDARD` cho sự kiện `#2`, và đơn `#3` không còn được tính trong `GET /api/reports/sales`. (Ngược lại, đơn `#10` hoặc `#14` thuộc sự kiện có `rescheduled = FALSE` khi gọi `/cancel` phải trả `409 Conflict`).

---

## 5. Trường hợp biên (Edge Cases)

- **Phân trang & Lọc (4.1):**
  - `size=5` trên 22 đơn → `totalPages = 5`, trang 5 trả đúng 2 đơn cuối (#21, #22).
  - `page > totalPages` (VD: `page=6&size=5`, hoặc lọc ra `0` đơn với `page=1`) → HTTP `200`, `orders: []`.
  - `page=0`, `page=-1`, `page=abc`, `size=0`, `size=51`, `size=2.5` → HTTP `400`.
  - `ticketType=PREMIUM` hoặc `status=UNKNOWN` → HTTP `400`.
- **Huỷ đơn (4.1 & 4.3):**
  - Còn đúng 3 ngày (`eventDate = 2026-12-22`, `TODAY = 2026-12-19`, VD đơn `#1`) → huỷ thành công (`200`).
  - Còn 2 ngày (`eventDate = 2026-12-21`, VD đơn `#5`) → từ chối (`409`).
  - Đơn không tồn tại (VD `id = 999`) → `404`.
  - Đơn đã `CANCELLED` (VD đơn `#12`) hoặc `PAID` của sự kiện `rescheduled = FALSE` (VD đơn `#14`) → `409`.
- **Thêm vé (4.2):**
  - Thêm 1–2 vé: không giảm giá; thêm 3–6 vé: đúng 2 vé đầu đủ giá, từ vé thứ 3 giảm `15%`.
  - Thêm đúng bằng sức chứa còn lại (vừa khít `capacity`) → `200`; vượt quá `1` vé → `409`.
  - Vé của đơn `CANCELLED` (VD đơn `#18`, `#22`) không bị tính vào ghế đã giữ.
  - Thêm vé lần 3 khi `add_count == 2` (VD đơn `#9`) → `409`.
  - Sự kiện diễn ra đúng `TODAY` (`2026-12-19`, VD đơn `#13`, `#19`) hoặc đã qua (`2026-12-17`, VD đơn `#11`) → `409`.
  - `addedTickets` là `0`, `7`, `-1`, `null`, `"abc"`, `2.5` → `400`.
- **Thanh toán & Báo cáo (4.3):**
  - Thanh toán không mã cho đơn đã từng thêm vé (`ticketAmount + addedFee`, VD đơn `#20` hoặc đơn vừa thêm vé).
  - Thanh toán đơn diễn ra đúng `TODAY` (`2026-12-19`, VD đơn `#13`, `#19`) → hợp lệ (`200`); sự kiện đã qua (`2026-12-17`, VD đơn `#11`) → `409`.
  - Dùng `TIX10` chạm trần `150.000` (VD đơn `#7`: `3.000.000 * 10% = 300.000` → chỉ giảm `150.000`).
  - Dùng `"tix10"` (sai hoa thường) hoặc mã lạ → `400`.
  - Dùng `"TIX10"` cho đơn `1` vé (VD đơn `#13`) → `400`.
  - Thanh toán đơn đã `PAID` hoặc `CANCELLED` → `409`.
  - Báo cáo `from == to` (1 ngày duy nhất) → hợp lệ (`200`); khoảng ngày không có đơn `PAID` → `200` với các tổng bằng `0` và `orders: []`.
  - Báo cáo thiếu `from`/`to`, sai định dạng, hoặc `from > to` → `400`.

---

## 6. Phạm vi không làm (Out of Scope)

- Xác thực người dùng, đăng nhập, phân quyền admin/customer.
- Tạo, sửa, xoá hoặc đổi lịch sự kiện (`events` chỉ đọc từ DB).
- Tích hợp cổng thanh toán trực tuyến thật hoặc gửi email/SMS.
- Xuất báo cáo ra tệp CSV, Excel hoặc PDF.
- Xoá cứng đơn hàng, giảm số lượng vé hoặc đổi loại vé (`STANDARD` ↔ `VIP`) sau khi đơn đã tạo.
- Hỗ trợ nhiều mã giảm giá hoặc cấu hình khuyến mãi động ngoài `TIX10`.
