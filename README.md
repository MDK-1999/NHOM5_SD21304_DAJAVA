# Cà phê FPOLY

Ứng dụng quản lý quán cà phê dùng Java 17, Jakarta Servlet, JSP, Apache Tomcat 10.1 và SQL Server. Mã nguồn gồm trang khách, màn vận hành, API Java và script SQL cho dữ liệu mẫu.

## Chạy từ Eclipse

1. Import bằng **File → Import → Maven → Existing Maven Projects**.
2. Chạy `database.sql` trên SQL Server để tạo database mẫu `CaPheFPOLY`.
3. Sao chép `database.properties.example` đến `~/.fpoly-coffee/database.properties` của tài khoản chạy Tomcat. Điền máy chủ, cổng và thông tin xác thực SQL tại máy.
4. Dùng `New-Manager.ps1` để tạo tài khoản quản lý trên SQL Server cục bộ qua Windows Authentication. Script hỏi mật khẩu mới khi chạy.
5. Chạy dự án trên Tomcat 10.1 hoặc đóng gói bằng `mvn verify` rồi triển khai `target/CaPheFPOLY.war`.

## Triển khai lên Azure từ GitHub

GitHub Actions kiểm thử và đóng gói WAR khi có thay đổi trên nhánh `main`. Lần triển khai đầu cần Azure App Service dùng Tomcat 10.1 với Java 17 và Azure SQL Database.

- Khởi tạo database mẫu mới bằng `sql/database-azure.sql`. Kết nối thẳng vào database đích với `sqlcmd -b -v FpolyDatabase="TEN_DATABASE"`, rồi chạy `sql/verify.sql` để đối soát dữ liệu.
- Đặt cấu hình JDBC `FPOLY_DB_URL`, `FPOLY_DB_USER` và `FPOLY_DB_PASSWORD` trong cấu hình App Service. Dùng tài khoản SQL dành riêng cho ứng dụng. Định dạng URL là `jdbc:sqlserver://TEN-MAY-CHU.database.windows.net:1433;databaseName=CaPheFPOLYCloud;encrypt=true;trustServerCertificate=false;loginTimeout=30`.
- Liên kết GitHub environment `azure` với danh tính triển khai Azure qua OpenID Connect. Điền các biến `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID` và `AZURE_WEBAPP_NAME` của environment đó.
- Chạy workflow **Build and deploy FPOLY** với tùy chọn `deploy`. Workflow kiểm tra API thực đơn trước khi báo thành công.

Database mẫu có 26 món. Tạo tài khoản quản lý riêng trước khi dùng phần vận hành. Cấu hình gửi thư đặt riêng trên máy chủ nếu muốn bật email.

## Triển khai lên Railway

Railway dùng `Dockerfile` để dựng Java 17 và chạy Tomcat trên cổng `8080`. Đặt `PORT=8080` cho dịch vụ web. Cấu hình ba biến `FPOLY_DB_URL`, `FPOLY_DB_USER` và `FPOLY_DB_PASSWORD` từ một SQL Server đã khởi tạo. Trong cấu hình Deploy của Railway, đặt Healthcheck Path là `/api/menu` và timeout 180 giây. Sau khi kiểm tra thành công, tạo link công khai với target port `8080`.

SQL Server Linux cần tối thiểu 2 GB RAM. Nếu chạy cùng Railway, tạo dịch vụ SQL Server riêng, gắn volume và kết nối qua mạng nội bộ. Có thể dùng SQL Server được quản lý bên ngoài với kết nối JDBC mã hóa.

Để gửi thư khôi phục qua Gmail và HTTPS, tạo dự án Google Apps Script từ `tools/google-apps-script/Code.gs`. Trong Project Settings, thêm Script Property `FPOLY_MAIL_SECRET` với giá trị ngẫu nhiên 64 ký tự hex thường. Triển khai Web app bằng tài khoản Gmail gửi thư. Đặt **Execute as** thành **Me** và **Who has access** thành **Anyone** để Railway gọi được URL `/exec`. Google dùng quyền gửi thư của chủ dự án. Script chỉ gửi hai mẫu thư khôi phục khi yêu cầu có chữ ký, còn hiệu lực và chưa được xử lý.

Trong biến môi trường Railway, đặt `FPOLY_MAIL_PROVIDER=google-script`, `FPOLY_GOOGLE_SCRIPT_URL` thành URL `/exec` và `FPOLY_GOOGLE_SCRIPT_SECRET` thành cùng khóa bí mật.

Nếu dùng Brevo, xác minh địa chỉ gửi rồi đặt `FPOLY_MAIL_PROVIDER=brevo`, `FPOLY_BREVO_FROM` và `FPOLY_BREVO_API_KEY`. Bản chạy cục bộ cũng hỗ trợ cấu hình SMTP.
