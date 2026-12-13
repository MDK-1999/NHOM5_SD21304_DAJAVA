package vn.fpoly.coffee.servlet;

import static vn.fpoly.coffee.util.ApiProblem.fail;
import static vn.fpoly.coffee.util.InputValidator.*;
import static vn.fpoly.coffee.util.ParamUtil.getString;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;
import com.google.gson.JsonObject;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import vn.fpoly.coffee.model.User;
import vn.fpoly.coffee.util.AuthUtil;
import vn.fpoly.coffee.util.FpolyConfig;
import vn.fpoly.coffee.util.JdbcUtil;
import vn.fpoly.coffee.util.LoginAttempts;
import vn.fpoly.coffee.util.PasswordUtil;

@WebServlet(urlPatterns = {"/api/login", "/api/register", "/api/logout", "/api/session", "/api/password", "/api/demo-password"}, loadOnStartup = 1)
public final class AuthServlet extends ApiServlet {
    private static final long serialVersionUID = 1L;
    private final LoginAttempts attempts = new LoginAttempts();
    private static final Map<String,String> DEMO_ROLES = Map.of("admin","manager","staff","staff");
    private static final Set<String> LOOPBACK = Set.of("127.0.0.1","::1","0:0:0:0:0:0:0:1","[::1]");
    private static final String[] PROXY_HEADERS = {"Forwarded", "X-Forwarded-For", "X-Forwarded-Host", "X-Real-IP"};
    private static final String DEMO_UNAVAILABLE = "Không có mật khẩu mẫu.";

    @Override
    protected Object get(HttpServletRequest request, String path) throws SQLException {
        if (!"/session".equals(path)) return super.get(request, path);
        var account = access.account(request);
        return account == null ? Map.of("role", "guest") : account;
    }

    @Override
    protected Object post(HttpServletRequest request, String path, JsonObject input) throws SQLException {
        switch (path) {
            case "/register" -> register(input);
            case "/login" -> { return signIn(request, input); }
            case "/demo-password" -> { return demoPassword(request, input); }
            case "/logout" -> AuthUtil.clear(request);
            case "/password" -> changePassword(request, input);
            default -> { return super.post(request, path, input); }
        }
        return OK;
    }

    private void register(JsonObject input) throws SQLException {
        String address = email(getString(input, "email", 254, true));
        if (!address.endsWith("@gmail.com")) throw fail(400, "Vui lòng nhập địa chỉ Gmail (@gmail.com).");
        String contactPhone = phone(input, true);
        try {
            accounts.register(login(input), getString(input, "name", 100, true), PasswordUtil.hash(password(input)),
                address, contactPhone);
        } catch (SQLException ex) {
            if (ex.getErrorCode() == 207)
                throw fail(503, "Máy chủ cần cập nhật database để lưu số điện thoại thành viên.");
            throw ex;
        }
    }

    private User signIn(HttpServletRequest request, JsonObject input) throws SQLException {
        String identifier = getString(input, "login", 254, false);
        boolean byEmail = identifier.isEmpty() || identifier.contains("@");
        if (identifier.isEmpty()) identifier = getString(input, "email", 254, true);
        String secret = password(input);
        String key = byEmail ? email(identifier) : login(input);

        try (var attempt = attempts.reserve(request.getRemoteAddr())) {
            var credentials = byEmail ? accounts.findByEmail(key) : accounts.credentials(key);
            if (credentials == null || !PasswordUtil.matches(secret, credentials.passwordHash())) {
                attempt.failed();
                throw fail(401, "Tài khoản hoặc mật khẩu không đúng.");
            }
            access.signIn(request, credentials.account(), credentials.passwordHash());
            return credentials.account();
        }
    }

    private void changePassword(HttpServletRequest request, JsonObject input) throws SQLException {
        var credentials = access.currentCredentials(request);
        if (credentials == null) throw fail(401, "Vui lòng đăng nhập.");
        var account = credentials.account();
        String oldPassword = getString(input, "currentPassword", 128, true);
        String nextPassword = password(input);
        String hash = credentials.passwordHash();
        if (!PasswordUtil.matches(oldPassword, hash)) throw fail(400, "Mật khẩu hiện tại không đúng.");
        if (Boolean.TRUE.equals(account.getPasswordChangeRequired()) && oldPassword.equals(nextPassword))
            throw fail(400, "Mật khẩu mới phải khác mật khẩu tạm thời.");
        String nextHash = PasswordUtil.hash(nextPassword);
        if (!accounts.changePassword(account.getId(), hash, nextHash))
            throw fail(409, "Mật khẩu vừa thay đổi. Vui lòng đăng nhập lại.");
        account.setPasswordChangeRequired(false);
        access.signIn(request, account, nextHash);
    }

    private Map<String,String> demoPassword(HttpServletRequest request, JsonObject input) throws SQLException {
        String origin = request.getScheme()+"://"+request.getHeader("Host");
        if (!loopbackHost(request.getServerName()) || !loopbackHost(request.getRemoteAddr())
                || !"same-origin".equals(request.getHeader("Sec-Fetch-Site"))
                || !origin.equals(request.getHeader("Origin"))) {
            throw fail(404, DEMO_UNAVAILABLE);
        }
        for (String header : PROXY_HEADERS) {
            if (request.getHeader(header) != null) throw fail(404, DEMO_UNAVAILABLE);
        }
        String login=login(input), role=DEMO_ROLES.get(login);
        if (role==null) throw fail(404, DEMO_UNAVAILABLE);
        String secret=localDemoPassword(login);
        var credentials=secret==null||secret.isBlank()?null:accounts.credentials(login);
        if (credentials==null || !role.equals(credentials.account().getRole())
                || !PasswordUtil.matches(secret,credentials.passwordHash())) {
            throw fail(404, DEMO_UNAVAILABLE);
        }
        return Map.of("password",secret);
    }

    private static boolean loopbackHost(String host) {
        return host!=null && ("localhost".equalsIgnoreCase(host) || LOOPBACK.contains(host));
    }

    private static String localDemoPassword(String login) {
        String fromEnv=FpolyConfig.environment("DEMO_"+login.toUpperCase(java.util.Locale.ROOT)+"_PASSWORD");
        if (fromEnv!=null) return fromEnv;
        try {
            return JdbcUtil.readSettings(FpolyConfig.configurationFile("demo-login.properties")).getProperty(login+".password");
        } catch (IOException | IllegalArgumentException ex) {
            return null;
        }
    }
}
