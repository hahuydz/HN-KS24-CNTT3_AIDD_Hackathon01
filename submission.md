# PHIẾU NỘP BÀI – HACKATHON 01

## 1. Thông tin sinh viên & repository

- **Họ và tên:** Hà Quang Huy
- **Mã sinh viên:** B24DTCN112
- **Lớp:** CNTT3 (K24)
- **Repository:** https://github.com/hahuydz/HN-KS24-CNTT3_AIDD_Hackathon01
- **Môi trường:** Java 17.0.19, Spring Boot 3.3.5 (Gradle 8.10.2), MySQL 8, React + Vite 5.4.21, Node.js v24.21.0
- **Mốc ngày cố định:** `EVENTTIX_TODAY=2026-12-19`

## 2. Tài liệu chuẩn bị

- `AGENTS.md`
- `docs/spec.md`
- `docs/plan.md`

## 3. Bằng chứng chạy và kiểm thử thực tế

### 4.1 – Phân trang, lọc vé, huỷ đơn

- `GET /api/orders?page=1&size=5`: phân trang trả về đúng.
- `GET /api/orders?ticketType=VIP&page=1&size=5`: lọc đúng đơn vé VIP.
- `POST /api/orders/999/cancel`: HTTP `404`, `{"error":"Order not found"}`.

### 4.2 – Thêm vé và lịch sử

- `POST /api/orders/7/add-tickets` với `{"addedTickets":4}`: HTTP `409`, `{"error":"Only pending orders can have tickets added"}`.
- Đơn #1 (`PENDING`) đã lưu lịch sử thêm vé: `addCount: 1`, `addedFee: 855000`, `quantity: 7`.

### 4.3 – Báo cáo doanh thu

- `GET /api/reports/sales?from=2026-12-01&to=2026-12-31` trả:
  `{"from":"2026-12-01","to":"2026-12-31","totalOrders":11,"discountedOrders":6,"discountUsageRate":55,"totalRevenue":13845000}`.
- Đã kiểm thử giao diện tại `http://localhost:5173`; cả ba chức năng trên hoạt động đúng.

## 4. Build Frontend

Chạy `npm run build` trong `eventtix-orders/frontend`: thành công (`built in 210ms`).

## 5. Phản biện `sample-agent.diff` – ba lỗi nghiệp vụ

| STT | Lỗi | Hậu quả | Cách sửa |
|---|---|---|---|
| 1 | `listOrders`: `Math.ceil(totalItems / size)` | Phép chia nguyên xảy ra trước khi làm tròn; ví dụ 22 đơn, `size=5` chỉ cho 4 trang thay vì 5. | Dùng `Math.ceil((double) totalItems / size)`. |
| 2 | `cancelOrder`: `orderRepository.findById(orderId).get()` | Đơn không tồn tại (ví dụ `id=999`) gây `NoSuchElementException` và HTTP 500. | Dùng `findOrder(orderId)` để trả HTTP 404. |
| 3 | `addTickets`: `fee -= ticketPrice * ADDED_TICKET_DISCOUNT_PERCENT / 100` | Chỉ giảm 15% giá một vé, không giảm cho mọi vé từ vé thứ 3 trở đi. Đơn #7 giá 500.000, thêm 4 vé: giảm sai 75.000, phí 1.925.000 thay vì giảm 150.000, phí 1.850.000. | Nhân mức giảm với `discountedTickets = Math.max(0, addedTickets - FULL_PRICE_ADDED_TICKETS)`. |

## 6. Phạm vi thay đổi và kiểm chứng Git

Lệnh: `git --no-pager diff --stat $(git rev-list --max-parents=0 HEAD) HEAD`

```text
.idea/.gitignore                                   |  10 +
.idea/misc.xml                                     |   6 +
.idea/modules.xml                                  |   8 +
.idea/starter-kit.iml                              |   9 +
.idea/vcs.xml                                      |   6 +
AGENTS.md                                          |  65 ++++++
docs/plan.md                                       | 171 +++++++++++++++
docs/spec.md                                       | 192 +++++++++++++++++
.../eventtix/controller/SalesReportController.java |  25 +++
.../eventtix/controller/TicketOrderController.java |  29 ++-
.../java/com/eventtix/model/TicketAddition.java    |  55 +++++
.../repository/TicketAdditionRepository.java       |   9 +
.../eventtix/repository/TicketOrderRepository.java |   4 +
.../com/eventtix/service/TicketOrderService.java   | 233 ++++++++++++++++++++-
eventtix-orders/frontend/src/App.jsx               | 190 ++++++++++++++++-
eventtix-orders/frontend/src/api/ordersApi.js      |  40 +++-
eventtix-orders/frontend/src/styles.css            |   6 +
17 files changed, 1043 insertions(+), 15 deletions(-)
```

Không sửa `.env` hoặc `sample-agent.diff`; các chức năng cũ được giữ nguyên. Phạm vi thay đổi được thống kê ở trên.
