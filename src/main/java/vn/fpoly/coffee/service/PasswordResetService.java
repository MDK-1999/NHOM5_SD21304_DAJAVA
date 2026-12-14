package vn.fpoly.coffee.service;

import static vn.fpoly.coffee.util.ApiProblem.fail;

import java.sql.SQLException;
import java.util.Properties;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import vn.fpoly.coffee.dao.UserDAO;
import vn.fpoly.coffee.util.FpolyConfig;
import vn.fpoly.coffee.util.PasswordUtil;

public final class PasswordResetService {
    private final UserDAO users;

    public PasswordResetService(UserDAO users) { this.users = users; }

    public void reset(int accountId) throws SQLException {
        requireMailSettings();
        String password = PasswordUtil.randomToken(18);
        String hash = PasswordUtil.hash(password);
        try {
            boolean saved = users.resetManagedPassword(accountId, hash, address ->
                send(address, "Mật khẩu tạm thời", "Mật khẩu tạm thời của bạn\n" + password + "\nĐăng nhập và đổi mật khẩu ngay."));
            if (!saved) throw fail(409, "Tài khoản nhân viên hoặc khách hàng phải đang hoạt động và có email.");
        } catch (MessagingException ex) {
            throw fail(503,"Máy chủ email chưa xác nhận gửi. Vui lòng kiểm tra và thử lại.");
        }
    }

    public static void requireMailSettings() {
        if (usesGoogleScript()) {
            if (!GoogleScriptMail.validSettings(mailSetting("GOOGLE_SCRIPT_URL"), mailSetting("GOOGLE_SCRIPT_SECRET")))
                throw fail(503, "Cấu hình gửi thư Google Apps Script chưa hợp lệ.");
            return;
        }
        if (usesBrevo()) {
            mailSetting("BREVO_API_KEY");
            mailSetting("BREVO_FROM");
            return;
        }
        String host=mailSetting("SMTP_HOST");
        mailSetting("SMTP_FROM");
        if (!localTest(host)) {
            mailSetting("SMTP_USER");
            mailSetting("SMTP_PASSWORD");
        }
    }

    public static void sendRecoveryCode(String address, String code) throws MessagingException {
        send(address, "Mã khôi phục mật khẩu",
            "Mã khôi phục mật khẩu của bạn\n" + code + "\nMã có hiệu lực trong 10 phút và chỉ dùng một lần.");
    }

    private static String mailSetting(String name) {
        String value=FpolyConfig.environment(name);
        if(value==null || value.isBlank()) throw fail(503,"Máy chủ gửi email chưa được cấu hình.");
        return value;
    }

    private static boolean localTest(String host) {
        return "127.0.0.1".equals(host) && "true".equals(FpolyConfig.environment("SMTP_TEST"));
    }

    private static boolean usesBrevo() {
        return "brevo".equalsIgnoreCase(FpolyConfig.environment("MAIL_PROVIDER"));
    }

    private static boolean usesGoogleScript() {
        return "google-script".equalsIgnoreCase(FpolyConfig.environment("MAIL_PROVIDER"));
    }

    private static void send(String address, String subject, String body) throws MessagingException {
        if (usesGoogleScript()) {
            GoogleScriptMail.send(mailSetting("GOOGLE_SCRIPT_URL"), mailSetting("GOOGLE_SCRIPT_SECRET"), address, subject, body);
            return;
        }
        if (usesBrevo()) {
            BrevoMail.send(mailSetting("BREVO_API_KEY"), mailSetting("BREVO_FROM"), address, subject, body);
            return;
        }
        String host = FpolyConfig.environment("SMTP_HOST");
        var settings = new Properties();
        settings.setProperty("mail.smtp.host", host);
        settings.setProperty("mail.smtp.port", java.util.Objects.requireNonNullElse(FpolyConfig.environment("SMTP_PORT"), "587"));
        for (String option : new String[]{"starttls.enable", "starttls.required", "auth"})
            settings.setProperty("mail.smtp." + option, Boolean.toString(!localTest(host)));
        settings.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        for (String timeout : new String[]{"connectiontimeout", "timeout", "writetimeout"})
            settings.setProperty("mail.smtp." + timeout, "4000");
        var message = new MimeMessage(Session.getInstance(settings));
        message.setFrom(new InternetAddress(FpolyConfig.environment("SMTP_FROM"), true));
        message.setRecipient(jakarta.mail.Message.RecipientType.TO, new InternetAddress(address, true));
        message.setSubject("Cà phê FPOLY - " + subject, "UTF-8");
        message.setText(body, "UTF-8");
        Transport.send(message, FpolyConfig.environment("SMTP_USER"), FpolyConfig.environment("SMTP_PASSWORD"));
    }
}
