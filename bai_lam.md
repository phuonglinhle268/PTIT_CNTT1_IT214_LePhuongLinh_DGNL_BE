# Bài làm CinemaBox – Database + Backend

Họ tên:Lê Phương Linh
Mã sinh viên:
Lớp: K24-CNTT1

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/showtimes/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách chống bán vượt số ghế khi nhiều người đặt cùng lúc

- Dùng Pessimistic Lock (`@Lock(LockModeType.PESSIMISTIC_WRITE)` -> `SELECT ... FOR UPDATE`) trên bảng `showtimes` qua `ShowtimeRepository.findByIdForUpdate(id)` bên trong `@Transactional`. Khi nhiều request đặt cùng một suất chiếu, các giao dịch được tuần tự hóa ở mức dòng (hai suất khác nhau vẫn chạy song song không chặn nhau), nên không xảy ra lost update hay bán vượt số ghế.
- Bổ sung ràng buộc `CONSTRAINT ck_showtimes_available_seats CHECK (available_seats >= 0)` trong `schema.sql` để CSDL chặn trực tiếp số ghế âm.
- Đã kiểm chứng bằng các test đồng thời trong `BookingApiTest` (`datVeDongThoiMotSuat_lanThanhToanLoi_khongBanVuot`, `datVeDongThoiHaiSuat_khongBanVuotVaSoGheKhop`).

### Cách hoàn tác khi thanh toán lỗi

- Toàn bộ `BookingService.create` chạy trong một `@Transactional`. Hệ thống kiểm tra đủ ghế, trừ `available_seats` và `saveAndFlush` trong giao dịch, sau đó gọi `PaymentGateway.charge(customerId, totalAmount)`.
- Khi cổng thanh toán từ chối và ném `PaymentFailedException` (`RuntimeException`), Spring tự động rollback toàn bộ giao dịch: `available_seats` trở về giá trị cũ, không có bản ghi `Booking` nào được commit, và `GlobalExceptionHandler` trả về HTTP `402 PAYMENT_FAILED`.

### Test đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp `vn.rikkei.cinemabox.BookingApiTest`:
1. `datVeThanhCong_standardVaGoldGiam10PhanTram`: đặt vé hợp lệ cho `STANDARD` và `GOLD` (kiểm tra giảm 10%, trừ ghế, lưu `CONFIRMED` + `paymentRef`).
2. `datVeDuLieuSaiVaKhongTonTai_tra400Va404`: kiểm tra validation (`400 VALIDATION_FAILED`) và khách/suất chiếu không tồn tại (`404 NOT_FOUND`).
3. `datVeVuotSoGhe_tra409VaGiuNguyenDuLieu`: kiểm tra đặt vượt số ghế trả `409 NOT_ENOUGH_SEATS`, dữ liệu không đổi.
4. `thanhToanBiTuChoi_tra402VaHoanTacDuLieu`: đặt đơn > 1.000.000đ bị `FakePaymentGateway` từ chối, trả `402 PAYMENT_FAILED` và rollback hoàn toàn `available_seats` cùng bảng `bookings`.
5. `huyVeConfirmed_tra200VaTraLaiGhe_huyLanHaiTra409`: kiểm tra `POST /api/bookings/{id}/cancel` hoàn ghế + chuyển `CANCELLED` (`200`), huỷ lại trả `409 INVALID_STATE`, id không tồn tại trả `404 NOT_FOUND`.
6. `datVeDongThoiMotSuat_lanThanhToanLoi_khongBanVuot`: 16 luồng đồng thời vào 1 suất chiếu (gồm cả 10 luồng hợp lệ và 6 luồng thanh toán lỗi), kiểm tra không bán vượt, không âm ghế, `initialSeats == availableSeats + soldSeats`, mọi vé `CONFIRMED` có `paymentRef`.
7. `datVeDongThoiHaiSuat_khongBanVuotVaSoGheKhop`: 20 luồng đồng thời vào 2 suất chiếu, kiểm tra cả 2 suất bán đúng bằng số ghế có sẵn.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Kiểm tra lại phần Intern & Fresher đã làm | Phát hiện lỗi gõ nhầm `joing` trong `f3_khach_chi_tieu_cao.sql` và chuỗi lỗi `"VALIDATE_FAILED"` thay vì `"VALIDATION_FAILED"` trong `GlobalExceptionHandler` | Sửa đúng thành `join` và `"VALIDATION_FAILED"` theo bảng mã lỗi Mục 3.3 |
| 2 | Thiết kế API đặt vé an toàn đồng thời (`POST /api/bookings` và `/cancel`) | Dùng `@Lock(LockModeType.PESSIMISTIC_WRITE)` trên `Showtime`/`Booking`, tính giảm 10% GOLD bằng số nguyên `(base * 9) / 10`, flush trừ ghế trước khi gọi `PaymentGateway` để `@Transactional` rollback khi có `PaymentFailedException` | Giữ toàn bộ vì tránh được race condition, không sai số dấu phẩy động, và kiểm chứng bằng `BookingApiTest` |
| 3 | Viết test tự động cho tình huống khó và đồng thời | Viết `BookingApiTest` dùng `MockMvc`, `ExecutorService`, `CountDownLatch` và `@DirtiesContext` | Giữ và bổ sung thêm kiểm tra `available_seats` + `CONFIRMED` trực tiếp từ `JdbcTemplate` |
