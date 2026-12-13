package vn.fpoly.coffee.servlet;

import static vn.fpoly.coffee.util.InputValidator.*;
import java.sql.SQLException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import vn.fpoly.coffee.dao.MenuDAO;

@WebServlet(urlPatterns = {"/api/menu", "/api/slots", "/api/table", "/api/tables"}, loadOnStartup = 1)
public final class MenuServlet extends ApiServlet {
    private static final long serialVersionUID = 1L;

    @Override
    protected Object get(HttpServletRequest request, String path) throws SQLException {
        var menu = new MenuDAO(db);
        return switch (path) {
            case "/menu" -> menu.menu();
            case "/slots" -> menu.slots();
            case "/table" -> found(menu.table(uuid(request.getParameter("code"))));
            case "/tables" -> {
                access.requireStaff(request);
                yield menu.activeTables();
            }
            default -> super.get(request, path);
        };
    }
}
