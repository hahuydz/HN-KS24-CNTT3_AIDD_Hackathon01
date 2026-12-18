# Kế hoạch triển khai — EventTix (Mã đề 11)

Kế hoạch chia thành 3 bước tương ứng 3 nhóm yêu cầu (4.1, 4.2, 4.3). Dữ liệu kiểm chứng giả định mới chạy lại `eventtix-orders/database/init.sql` với `EVENTTIX_TODAY=2026-12-19` và backend chạy tại `http://localhost:8080`.

---

## Bước 1 — Mục 4.1: Sửa phân trang, lọc `ticketType` và huỷ đơn

### File dự kiến sửa
- **Backend:**
  - `eventtix-orders/backend/src/main/java/com/eventtix/controller/TicketOrderController.java` (nhận thêm `ticketType`, nhận `page`/`size` dạng `String` để validate).
  - `eventtix-orders/backend/src/main/java/com/eventtix/service/TicketOrderService.java` (sửa công thức `totalPages` làm tròn lên, slice đúng `(page-1)*size`, trả rỗng `200` khi `page > totalPages`, validate `page`/`size`/`ticketType`, thêm `cancelOrder` cho đơn `PENDING` cách sự kiện `>= 3` ngày).
- **Frontend:**
  - `eventtix-orders/frontend/src/api/ordersApi.js` (truyền thêm `ticketType`, thêm `cancelOrder`).
  - `eventtix-orders/frontend/src/App.jsx` (thêm dropdown lọc `ticketType`, nút *Huỷ đơn* trên từng dòng phù hợp, hiển thị thông báo lỗi/thành công).

### Lệnh `curl` kiểm chứng Bước 1
```shell
# 1. Phân trang hợp lệ: trang cuối với size=5 (22 đơn -> totalPages=5, trả về 2 đơn)
curl -i "http://localhost:8080/api/orders?size=5&page=5"

# 2. Trang vượt totalPages -> HTTP 200, orders=[]
curl -i "http://localhost:8080/api/orders?size=5&page=99"

# 3. Tham số phân trang lỗi -> HTTP 400
curl -i "http://localhost:8080/api/orders?size=5&page=0"
curl -i "http://localhost:8080/api/orders?size=51&page=1"
curl -i "http://localhost:8080/api/orders?page=abc"

# 4. Lọc ticketType kết hợp status và phân trang
curl -i "http://localhost:8080/api/orders?status=PENDING&ticketType=VIP&page=1&size=5"

# 5. Lọc ticketType sai -> HTTP 400
curl -i "http://localhost:8080/api/orders?ticketType=PREMIUM"

# 6. Huỷ đơn hợp lệ (đơn #1 PENDING, sự kiện 2026-12-22 cách 2026-12-19 đúng 3 ngày) -> HTTP 200
curl -i -X POST "http://localhost:8080/api/orders/1/cancel"

# 7. Huỷ đơn còn dưới 3 ngày (đơn #5 PENDING, sự kiện 2026-12-21 cách 2 ngày) -> HTTP 409
curl -i -X POST "http://localhost:8080/api/orders/5/cancel"

# 8. Huỷ đơn không tồn tại -> HTTP 404
curl -i -X POST "http://localhost:8080/api/orders/999/cancel"
```

---

## Bước 2 — Mục 4.2: Thêm vé vào đơn và lịch sử thêm vé

### File dự kiến tạo / sửa
- **Backend (tạo mới):**
  - `eventtix-orders/backend/src/main/java/com/eventtix/model/TicketAddition.java` (entity ánh xạ bảng `ticket_additions`).
  - `eventtix-orders/backend/src/main/java/com/eventtix/repository/TicketAdditionRepository.java` (`findByOrderIdOrderByIdAsc`).
  - `eventtix-orders/backend/src/main/java/com/eventtix/dto/AddTicketsRequest.java` (`addedTickets`).
- **Backend (sửa):**
  - `eventtix-orders/backend/src/main/java/com/eventtix/controller/TicketOrderController.java` (thêm `GET /api/orders/{id}` và `POST /api/orders/{id}/add-tickets`).
  - `eventtix-orders/backend/src/main/java/com/eventtix/service/TicketOrderService.java` (triển khai `getOrderDetail` và `addTickets` với `@Transactional`, validate số nguyên 1–6, `eventDate > TODAY`, `addCount < 2`, kiểm tra sức chứa `PENDING + PAID`, công thức phí giảm 15% từ vé thứ 3, lưu lịch sử `ticket_additions`).
- **Database (tuỳ chọn đồng bộ SQL):**
  - `eventtix-orders/database/init.sql` (nếu cần đồng bộ schema bảng `ticket_additions` để reset DB sạch, hoặc kiểm tra Hibernate `ddl-auto=update` tự tạo bảng; không sửa dữ liệu mẫu nếu không cần).
- **Frontend:**
  - `eventtix-orders/frontend/src/api/ordersApi.js` (thêm `fetchOrderDetail`, `addTickets`).
  - `eventtix-orders/frontend/src/App.jsx` (thêm thao tác *Thêm vé* và khu vực/modal xem chi tiết & lịch sử thêm vé của đơn).

### Lệnh `curl` kiểm chứng Bước 2
```shell
# 1. Thêm 2 vé (đủ giá): đơn #2 (VIP sự kiện #1 giá 700.000, held=2/6 -> còn 4 chỗ; fee=1.400.000) -> HTTP 200
curl -i -X POST "http://localhost:8080/api/orders/2/add-tickets" \
  -H "Content-Type: application/json" \
  -d '{"addedTickets": 2}'

# 2. Thêm từ 3 vé trở lên (2 vé đầu đủ giá, vé thứ 3 giảm 15%): đơn #20 (STANDARD sự kiện #4 giá 200.000, held=7/12 -> còn 5 chỗ; fee = 2*200.000 + 1*170.000 = 570.000) -> HTTP 200
curl -i -X POST "http://localhost:8080/api/orders/20/add-tickets" \
  -H "Content-Type: application/json" \
  -d '{"addedTickets": 3}'

# 3. Thêm vé vừa đủ sức chứa còn lại (sự kiện #4 STANDARD còn 2 chỗ sau bước trên, thêm 2 vé vào đơn #5) -> HTTP 200
curl -i -X POST "http://localhost:8080/api/orders/5/add-tickets" \
  -H "Content-Type: application/json" \
  -d '{"addedTickets": 2}'

# 4. Vượt sức chứa (sự kiện #4 STANDARD đã hết chỗ, thêm tiếp 1 vé vào đơn #5) -> HTTP 409
curl -i -X POST "http://localhost:8080/api/orders/5/add-tickets" \
  -H "Content-Type: application/json" \
  -d '{"addedTickets": 1}'

# 5. Thêm vé lần thứ 3 (đơn #9 đã có add_count=2) -> HTTP 409
curl -i -X POST "http://localhost:8080/api/orders/9/add-tickets" \
  -H "Content-Type: application/json" \
  -d '{"addedTickets": 1}'

# 6. Số vé thêm sai (0, 7, hoặc không phải số nguyên) -> HTTP 400
curl -i -X POST "http://localhost:8080/api/orders/4/add-tickets" \
  -H "Content-Type: application/json" \
  -d '{"addedTickets": 0}'
curl -i -X POST "http://localhost:8080/api/orders/4/add-tickets" \
  -H "Content-Type: application/json" \
  -d '{"addedTickets": 7}'

# 7. Sự kiện diễn ra hôm nay (đơn #13, sự kiện #3 ngày 2026-12-19) -> HTTP 409
curl -i -X POST "http://localhost:8080/api/orders/13/add-tickets" \
  -H "Content-Type: application/json" \
  -d '{"addedTickets": 1}'

# 8. Xem chi tiết và lịch sử thêm vé của đơn #2 -> HTTP 200
curl -i "http://localhost:8080/api/orders/2"
```

---

## Bước 3 — Mục 4.3: Thanh toán, hoàn vé sự kiện đổi giờ và báo cáo bán vé

### File dự kiến tạo / sửa
- **Backend (tạo mới):**
  - `eventtix-orders/backend/src/main/java/com/eventtix/dto/PayOrderRequest.java` (`discountCode`).
  - `eventtix-orders/backend/src/main/java/com/eventtix/controller/ReportController.java` (`GET /api/reports/sales`).
- **Backend (sửa):**
  - `eventtix-orders/backend/src/main/java/com/eventtix/controller/TicketOrderController.java` (thêm `POST /api/orders/{id}/pay`).
  - `eventtix-orders/backend/src/main/java/com/eventtix/service/TicketOrderService.java` (triển khai `payOrder`, cập nhật `cancelOrder` hỗ trợ huỷ đơn `PAID` của sự kiện `rescheduled = true` hoàn 100% `finalAmount` vào `refundAmount`, triển khai `getSalesReport` theo `from`/`to` trên `paidDate` của đơn `PAID`).
- **Frontend:**
  - `eventtix-orders/frontend/src/api/ordersApi.js` (thêm `payOrder`, `fetchSalesReport`).
  - `eventtix-orders/frontend/src/App.jsx` (thêm form/modal thanh toán có nhập mã `TIX10`, hiển thị cột giảm giá/thực thu/hoàn tiền và khu vực xem báo cáo theo khoảng ngày `from`–`to`).
  - `eventtix-orders/frontend/src/styles.css` (bổ sung style gọn cho phần báo cáo/chi tiết nếu cần).

### Lệnh `curl` kiểm chứng Bước 3
```shell
# 1. Thanh toán không mã (đơn #19 PENDING, sự kiện #3 diễn ra hôm nay 2026-12-19, subtotal=300.000) -> HTTP 200
curl -i -X POST "http://localhost:8080/api/orders/19/pay" \
  -H "Content-Type: application/json" \
  -d '{}'

# 2. Thanh toán dùng mã TIX10 (đơn #4 PENDING, 3 vé VIP sự kiện #2, subtotal=2.700.000 -> giảm tối đa 150.000, finalAmount=2.550.000) -> HTTP 200
curl -i -X POST "http://localhost:8080/api/orders/4/pay" \
  -H "Content-Type: application/json" \
  -d '{"discountCode": "TIX10"}'

# 3. Mã giảm giá sai / sai chữ hoa-thường -> HTTP 400
curl -i -X POST "http://localhost:8080/api/orders/7/pay" \
  -H "Content-Type: application/json" \
  -d '{"discountCode": "tix10"}'

# 4. Dùng TIX10 cho đơn 1 vé (đơn #13 có quantity=1) -> HTTP 400
curl -i -X POST "http://localhost:8080/api/orders/13/pay" \
  -H "Content-Type: application/json" \
  -d '{"discountCode": "TIX10"}'

# 5. Thanh toán đơn đã huỷ (đơn #12 CANCELLED) -> HTTP 409
curl -i -X POST "http://localhost:8080/api/orders/12/pay" \
  -H "Content-Type: application/json" \
  -d '{}'

# 6. Huỷ đơn PAID của sự kiện đổi giờ (đơn #3 PAID, sự kiện #2 rescheduled=TRUE, còn 7 ngày -> refundAmount=800.000, status=CANCELLED) -> HTTP 200
curl -i -X POST "http://localhost:8080/api/orders/3/cancel"

# 7. Huỷ đơn PAID của sự kiện KHÔNG đổi giờ (đơn #14 PAID, sự kiện #5 rescheduled=FALSE) -> HTTP 409
curl -i -X POST "http://localhost:8080/api/orders/14/cancel"

# 8. Báo cáo bán vé theo khoảng ngày hợp lệ (chỉ tính đơn PAID có paid_date trong [from, to]) -> HTTP 200
curl -i "http://localhost:8080/api/reports/sales?from=2026-12-01&to=2026-12-19"

# 9. Báo cáo sai tham số (thiếu tham số, sai định dạng, hoặc from > to) -> HTTP 400
curl -i "http://localhost:8080/api/reports/sales?from=2026-12-19"
curl -i "http://localhost:8080/api/reports/sales?from=19-12-2026&to=2026-12-19"
curl -i "http://localhost:8080/api/reports/sales?from=2026-12-20&to=2026-12-19"
```

---

## Kiểm chứng cuối cùng sau khi hoàn tất 3 bước
- Chạy `./gradlew test` và `./gradlew build` tại `eventtix-orders/backend/`.
- Chạy `npm run build` tại `eventtix-orders/frontend/`.
- Kiểm tra `git status` để chắc chắn không sửa `sample-agent.diff`, không sửa/commit `.env`, `build/`, `.gradle/`, `node_modules/`.
