package vn.fpoly.coffee.servlet;

import static vn.fpoly.coffee.util.ApiProblem.fail;
import static vn.fpoly.coffee.util.InputValidator.email;
import static vn.fpoly.coffee.util.InputValidator.password;
import static vn.fpoly.coffee.util.ParamUtil.getString;

import com.google.gson.JsonObject;
import jakarta.mail.MessagingException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.SQLException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import vn.fpoly.coffee.service.PasswordResetService;
import vn.fpoly.coffee.util.LoginAttempts;
import vn.fpoly.coffee.util.PasswordUtil;

@WebServlet(urlPatterns = {"/api/password-recovery", "/api/password-recovery/confirm"}, loadOnStartup = 1)
public final class CustomerRecoveryServlet extends ApiServlet {
    private static final long serialVersionUID = 1L;
    private static final String INVALID_CODE = "Mã khôi phục không đúng hoặc đã hết hạn.";
    private final LoginAttempts requests = new LoginAttempts();
    private final LoginAttempts confirmations = new LoginAttempts();
    private final ThreadPoolExecutor mailQueue = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(32), task -> {
            var worker = new Thread(task, "fpoly-password-recovery");
            worker.setDaemon(true);
            return worker;
        });

    @Override protected Object post(HttpServletRequest request, String path, JsonObject input) throws SQLException {
        boolean confirming = "/password-recovery/confirm".equals(path);
        var limiter = confirming ? confirmations : requests;
        try (var attempt = limiter.reserve(request.getRemoteAddr())) {
            attempt.countRequest();
        }
        if (confirming) confirm(input);
        else requestCode(input);
        return OK;
    }

    private void requestCode(JsonObject input) {
        String address = email(getString(input, "contact", 254, true));
        PasswordResetService.requireMailSettings();
        try {
            mailQueue.execute(() -> issueCode(address));
        } catch (RejectedExecutionException ex) {
            throw fail(503, "Tạm thời có nhiều yêu cầu. Vui lòng thử lại sau.");
        }
    }

    private void issueCode(String address) {
        try {
            String code = PasswordUtil.randomToken(12);
            String hash = PasswordUtil.fingerprint(code);
            String recipient = accounts.issueRecoveryCode(address, hash);
            if (recipient == null) return;
            try {
                PasswordResetService.sendRecoveryCode(recipient, code);
            } catch (MessagingException ex) {
                accounts.removeRecoveryCode(hash);
                log("Customer recovery email was not accepted by the mail provider.");
            }
        } catch (SQLException ex) {
            log("Customer password recovery SQL state " + ex.getSQLState() + ", code " + ex.getErrorCode());
        }
    }

    private void confirm(JsonObject input) throws SQLException {
        String code = getString(input, "code", 16, true);
        if (!code.matches("[A-Za-z0-9_-]{16}")) throw fail(400, INVALID_CODE);
        String hash = PasswordUtil.fingerprint(code);
        if (!accounts.hasRecoveryCode(hash)) throw fail(400, INVALID_CODE);
        String passwordHash = PasswordUtil.hash(password(input));
        if (!accounts.changeRecoveredPassword(hash, passwordHash)) throw fail(400, INVALID_CODE);
    }

    @Override public void destroy() {
        mailQueue.shutdownNow();
        super.destroy();
    }
}
