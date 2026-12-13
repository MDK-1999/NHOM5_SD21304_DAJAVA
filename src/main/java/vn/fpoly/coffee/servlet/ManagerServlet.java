package vn.fpoly.coffee.servlet;

import java.io.IOException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@WebServlet(urlPatterns = {"/manager", "/manager/*"})
public final class ManagerServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;

    @Override protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String page = request.getPathInfo();
        if (page == null || "/".equals(page) || "/categories".equals(page))
            response.sendRedirect(request.getContextPath() + "/operations.html?section=menu");
        else response.sendError(HttpServletResponse.SC_NOT_FOUND);
    }
}
