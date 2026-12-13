package vn.fpoly.coffee.util;

import jakarta.servlet.http.HttpServletRequest;
import vn.fpoly.coffee.model.User;

/** Session snapshot; SessionAccess revalidates it before authorizing requests. */
public final class AuthUtil {
    private static final String USER = AuthUtil.class.getName() + ".user";
    record SessionUser(User user, String passwordVersion) implements java.io.Serializable {}

    private AuthUtil() {}

    public static void setUser(HttpServletRequest request, User user) {
        setUser(request, user, null);
    }

    public static User getUser(HttpServletRequest request) {
        var principal = sessionUser(request);
        return principal == null ? null : principal.user();
    }

    public static boolean isAuthenticated(HttpServletRequest request) {
        return getUser(request) != null;
    }

    public static boolean isManager(HttpServletRequest request) {
        User user = getUser(request);
        return user != null && "manager".equals(user.getRole());
    }

    static void setUser(HttpServletRequest request, User user, String passwordVersion) {
        var session = request.getSession(true);
        request.changeSessionId();
        session.setAttribute(USER, new SessionUser(user, passwordVersion));
    }

    static SessionUser sessionUser(HttpServletRequest request) {
        var session = request.getSession(false);
        return session != null && session.getAttribute(USER) instanceof SessionUser principal ? principal : null;
    }

    public static void clear(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }
}
