# Cài máy chủ miễn phí (Google Apps Script)

1. Mở Google Sheet của bạn, chọn **Tiện ích mở rộng > Apps Script** (nên dùng máy tính, hoặc trình duyệt điện thoại ở chế độ «Trang web cho máy tính»).
2. Xoá mã mẫu, dán toàn bộ [`apps-script/Code.gs`](../apps-script/Code.gs), bấm Lưu.
3. Chọn hàm `setup`, bấm **Chạy**, cấp quyền (Sheets, gửi email, gọi mạng). Nhật ký hiện liên kết Google Sheet và **mật khẩu quản trị**.
4. **Triển khai > Tuỳ chọn triển khai mới > Ứng dụng web**: Thực thi với tư cách **Tôi**, người có quyền truy cập **Bất kỳ ai**. Chép địa chỉ `.../exec`.
5. Mở app **HALA Quản lý**: nhập địa chỉ, mật khẩu quản trị, dán khoá lấy tại https://aistudio.google.com/apikey, bấm **Cập nhật**, rồi **Kiểm tra khoá**.
6. Mở app HALA AI: nhập địa chỉ `.../exec` vào ô «Máy chủ AI», đăng ký tài khoản.

Sửa `Code.gs` về sau: **Triển khai > Quản lý > Sửa > Phiên bản mới** (giữ nguyên địa chỉ).

## Giới hạn
- Không có giọng đọc máy chủ, chấm phát âm âm vị hay đồng bộ; app dùng giọng và nhận dạng có sẵn trên máy.
- Email đặt lại mật khẩu và lượt Gemini miễn phí đều có hạn mức ngày, mọi người dùng chung. Nhiều khoá trong cùng một dự án Google không tăng thêm lượt.
- Mật khẩu chỉ lưu dạng mã băm trong Sheet. Không chia sẻ Sheet hay mật khẩu quản trị.
