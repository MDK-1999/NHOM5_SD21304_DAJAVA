package vn.fpoly.coffee.filter;

import java.io.IOException;
import java.sql.SQLException;
import jakarta.servlet.*;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import vn.fpoly.coffee.dao.UserDAO;
import vn.fpoly.coffee.util.DatabaseContext;
import vn.fpoly.coffee.util.SessionAccess;

@WebFilter(urlPatterns = {"/manager", "/manager/*"})
public final class AuthFilter implements Filter {
    private SessionAccess auth;

    @Override public void init(FilterConfig config) {
        auth = new SessionAccess(new UserDAO(DatabaseContext.db(config.getServletContext())));
    }

    @Override public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var http = (HttpServletRequest) request;
        var result = (HttpServletResponse) response;
        result.setHeader("Cache-Control", "no-store");
        try {
            var user = auth.account(http);
            if (user == null) {
                result.sendRedirect(http.getContextPath() + "/operations.html?section=menu");
                return;
            }
            if (!"manager".equals(user.getRole())) {
                result.sendError(HttpServletResponse.SC_FORBIDDEN);
                return;
            }
        } catch (SQLException ex) {
            http.getServletContext().log("Manager access SQL state " + ex.getSQLState() + ", code " + ex.getErrorCode());
            result.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            return;
        }
        chain.doFilter(request, response);
    }
}
