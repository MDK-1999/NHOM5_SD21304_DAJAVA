package vn.fpoly.coffee.util;

import static vn.fpoly.coffee.util.ApiProblem.fail;
import java.sql.SQLException;
import jakarta.servlet.http.HttpServletRequest;
import vn.fpoly.coffee.dao.UserDAO;
import vn.fpoly.coffee.model.User;

public final class SessionAccess {
    private final UserDAO accounts;

    public SessionAccess(UserDAO accounts) { this.accounts = accounts; }

    public User account(HttpServletRequest request) throws SQLException {
        var credentials = currentCredentials(request);
        return credentials == null ? null : credentials.account();
    }

    public UserDAO.Credentials currentCredentials(HttpServletRequest request) throws SQLException {
        var principal = AuthUtil.sessionUser(request);
        if (principal == null || principal.passwordVersion() == null) return null;
        var current=accounts.credentials(principal.user().getId());
        if (current == null || !principal.passwordVersion().equals(PasswordUtil.fingerprint(current.passwordHash()))) return null;
        return current;
    }

    public int requireRole(HttpServletRequest request, String... roles) throws SQLException {
        return requireAccount(request, roles).getId();
    }

    public User requireStaff(HttpServletRequest request) throws SQLException {
        return requireAccount(request, "staff", "manager");
    }

    public User requireAccount(HttpServletRequest request, String... roles) throws SQLException {
        User account = account(request);
        if (account == null) throw fail(401, "Vui lòng đăng nhập.");
        if (Boolean.TRUE.equals(account.getPasswordChangeRequired())) throw fail(403,"Cần đổi mật khẩu tạm thời trước khi tiếp tục.");
        for (String role : roles) {
            if (role.equals(account.getRole())) return account;
        }
        throw fail(403, "Tài khoản không có quyền thực hiện.");
    }

    public void signIn(HttpServletRequest request, User user,String passwordHash) {
        AuthUtil.setUser(request, user, PasswordUtil.fingerprint(passwordHash));
    }
}
