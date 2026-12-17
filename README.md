# DocReader

App Android nhẹ để đọc file docx, pdf, txt, md và html.

## Build APK bằng GitHub
1. Tạo repo mới trên GitHub, rồi upload toàn bộ nội dung thư mục này (các file nằm ở thư mục gốc, không nằm trong thư mục con).
2. Vào tab **Actions**, chọn workflow **Build APK**, bấm **Run workflow** (hoặc chỉ cần push code).
3. Khi chạy xong, tải artifact **DocReader-debug-apk** về, giải nén ra file `.apk`.
4. Cài lên điện thoại: cho phép cài ứng dụng từ nguồn không xác định rồi mở file APK.

## Giới hạn
- .docx: đọc được chữ, bảng và hình PNG/JPG. Công thức MathType (đối tượng OLE, hình WMF) không vẽ được nên hiện là "[công thức]". Nếu cần xem đầy đủ công thức, mở bằng PDF.
- Hình WMF/EMF không hiển thị được trên Android.
- PDF hiển thị theo từng trang, chỉ dựng ảnh trang đang xem để tiết kiệm RAM.
