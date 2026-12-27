# Đưa HALA AI lên CH Play

File tải lên: **HalaAI-CHPlay.aab** ở trang Releases (chỉ có khi đã đặt secrets khoá ký). Khoá đang dùng là "upload key", giữ kỹ tệp khoá và mật khẩu.

Bản CH Play khác bản GitHub: không tự cập nhật (Google cấm), CH Play lo việc cập nhật.

## Việc bạn phải tự làm trong Play Console
1. Tạo tài khoản nhà phát triển (phí 25 USD, xác minh danh tính).
2. Triển khai lại Apps Script bản mới (để có xoá tài khoản, báo cáo), dán link /exec vào app quản lý.
3. Tạo ứng dụng, tải AAB lên.
4. Chính sách quyền riêng tư: `https://github.com/minhlongoff233-svg/HalaAI-Multilingual/blob/main/docs/PRIVACY.md`. Nên thêm email liên hệ của bạn vào tệp đó.
5. Link xoá tài khoản: `<link exec của bạn>?page=delete`.
6. Data safety: khai email, tên, tin nhắn trong ứng dụng, bản ghi âm giọng nói (chỉ khi người dùng đồng ý chấm bằng AI, không lưu), mã hoá khi truyền, cho phép xoá. Khai thêm mục «Device or other IDs» (mã máy đã băm, mục đích: chống gian lận và bảo mật).
7. App content: khai có nội dung do AI tạo; đối tượng từ 13 tuổi; phân loại độ tuổi; không quảng cáo.
8. App access: tạo sẵn một tài khoản thử (email + mật khẩu) cho người duyệt.
9. Store listing: icon 512 px (`docs/store/hala_icon_512.png`), ảnh bìa 1024x500, ít nhất 2 ảnh chụp màn hình.
10. Tài khoản cá nhân tạo sau 13/11/2023: chạy thử kín với ít nhất 12 người trong 14 ngày liên tục rồi mới xin phát hành chính thức.
11. Định kỳ xem trang tính "Reports" và xử lý báo cáo.

Không ai đảm bảo được Google sẽ duyệt. Kiểm tra tự động trên GitHub chỉ bao phủ phần kỹ thuật.
