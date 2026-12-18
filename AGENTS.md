# AGENTS.md — Quy ước dự án EventTix

Tài liệu này quy định các chuẩn mực kỹ thuật và phạm vi làm việc cho dự án `eventtix-orders`. Mọi thay đổi mã nguồn phải tuân thủ và có thể kiểm chứng trực tiếp bằng build/test và chạy API thực tế.

---

## 1. Công nghệ & Kiến trúc

- **Backend:** Java 17, Spring Boot 3.3.5 (`spring-boot-starter-web`, `spring-boot-starter-data-jpa`), quản lý build bằng Gradle Wrapper (`./gradlew` trong `eventtix-orders/backend/`), chạy mặc định ở cổng `8080`.
- **Database:** MySQL (`eventtix_db`), schema và dữ liệu mẫu tại `eventtix-orders/database/init.sql`. Cấu hình kết nối lấy từ `eventtix-orders/.env` (tham khảo `.env.example`) qua `application.properties`, chế độ `spring.jpa.hibernate.ddl-auto=update`.
- **Frontend:** React 18 (`react@^18.3.1`), Vite 5 (`vite@^5.4.10`) trong `eventtix-orders/frontend/`, chạy dev server ở cổng `5173` và proxy `/api` tới `http://localhost:8080`.

---

## 2. Chuẩn API & Xử lý lỗi

- Mọi response lỗi từ backend bắt buộc trả JSON theo cấu trúc `ApiErrorResponse`:
  ```json
  { "error": "<mô tả lỗi rõ ràng>" }
  ```
- Phát sinh lỗi nghiệp vụ/validation qua `ApiException(HttpStatus, String)` để `GlobalExceptionHandler` xử lý tập trung, sử dụng đúng mã HTTP:
  - `400 Bad Request`: Thiếu trường bắt buộc, sai định dạng (chuỗi không phải số nguyên, sai định dạng ngày `YYYY-MM-DD`, enum không hợp lệ, JSON lỗi), giá trị ngoài miền cho phép (`page < 1`, `size` ngoài `1..50`, `addedTickets` ngoài `1..6`, `from > to`, mã giảm giá sai hoặc không đủ điều kiện).
  - `404 Not Found`: Không tìm thấy bản ghi theo `id` (ví dụ `Event` hoặc `TicketOrder`).
  - `409 Conflict`: Vi phạm trạng thái hoặc ràng buộc nghiệp vụ (đơn không ở trạng thái cho phép, quá hạn ngày sự kiện, chưa đủ số ngày tối thiểu trước sự kiện, vượt quá số lần thêm vé, không đủ sức chứa vé).
- Với các query parameter/body dạng số nguyên cần kiểm tra định dạng chặt chẽ (ví dụ `page`, `size`), tránh để Spring bind trực tiếp sang `int` gây lỗi chung chung không đồng nhất hoặc bỏ qua lỗi tràn số/số thực; parse và validate rõ ràng để trả về `400` kèm `{ "error": "..." }`.

---

## 3. Quy ước đặt tên & Code style

- **100% tiếng Anh cho định danh kỹ thuật mới:** Mọi tên file, class, interface, enum, DTO, method, biến, endpoint URL, tên bảng và tên cột MySQL mới tạo phải viết bằng tiếng Anh.
  - Java: `PascalCase` cho class/enum/interface, `camelCase` cho method/biến/field JSON, `UPPER_SNAKE_CASE` cho hằng số.
  - MySQL: `snake_case` cho tên bảng và cột (ví dụ: `ticket_additions`, `old_quantity`, `new_quantity`, `added_tickets`, `created_at`).
- Giữ giao diện người dùng (text hiển thị trên Frontend) bằng tiếng Việt thống nhất với `App.jsx` hiện tại.

---

## 4. Tương thích ngược & Tính toàn vẹn dữ liệu

- **Giữ nguyên API và chức năng cũ:**
  - `GET /api/health` trả `{ "ok": true, "today": "YYYY-MM-DD" }`.
  - `GET /api/events` trả `{ "events": [...] }` sắp xếp theo `id` tăng dần.
  - `GET /api/orders` giữ nguyên cấu trúc `{ "orders": [...], "page": ..., "size": ..., "totalItems": ..., "totalPages": ... }` (chỉ bổ sung filter và sửa lỗi phân trang).
  - `POST /api/orders` giữ nguyên hành vi tạo đơn `PENDING` và kiểm tra sức chứa.
- **Không hardcode dữ liệu nghiệp vụ:**
  - Không hardcode `id` sự kiện hoặc `id` đơn hàng trong logic.
  - Không hardcode ngày hiện tại (`LocalDate.now()` hay chuỗi ngày cố định); luôn lấy qua `TicketOrderService.getToday()` (đọc từ `eventtix.today` / `EVENTTIX_TODAY`).
  - Không hardcode giá vé hay sức chứa; luôn đọc từ `Event` (`priceFor(...)`, `capacityFor(...)`).
  - Cho phép khai báo hằng số cho các luật nghiệp vụ (ví dụ giới hạn trang, số ngày huỷ tối thiểu, tỷ lệ giảm giá, trần giảm giá, mã `TIX10`).
- **Không xoá dữ liệu đơn hàng:** Khi huỷ đơn chỉ đổi trạng thái sang `CANCELLED`, không `DELETE` dòng trong `ticket_orders`.

---

## 5. Quản lý tệp, Git & Kiểm chứng

- **Không sửa tệp cấm:** Tuyệt đối không chỉnh sửa `sample-agent.diff` và `eventtix-orders/.env`.
- **Không commit các tệp/thư mục bỏ qua (theo `eventtix-orders/.gitignore`):**
  - `.env`
  - `build/`, `.gradle/`, `backend/build/`, `backend/.gradle/`
  - `frontend/node_modules/`, `frontend/dist/`
  - `*.log`, `.idea/`, `*.iml`
- **Kiểm chứng bắt buộc sau mỗi bước:**
  - Backend biên dịch và khởi chạy thành công (`./gradlew test` / `./gradlew bootRun` trong `eventtix-orders/backend/`).
  - Frontend build thành công không lỗi (`npm run build` trong `eventtix-orders/frontend/`).
  - Kiểm tra đầy đủ ca thành công và ca lỗi bằng `curl` trên dữ liệu thật từ `init.sql`.
