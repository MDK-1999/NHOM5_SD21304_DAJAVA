package vn.fpoly.coffee.servlet;

import static vn.fpoly.coffee.util.ApiProblem.fail;
import static vn.fpoly.coffee.util.InputValidator.*;
import static vn.fpoly.coffee.util.ParamUtil.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import javax.imageio.ImageIO;
import com.google.gson.JsonObject;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import vn.fpoly.coffee.dao.ManagementDAO;
import vn.fpoly.coffee.dao.MenuDAO;
import vn.fpoly.coffee.dao.BillDAO;
import vn.fpoly.coffee.service.PasswordResetService;
import vn.fpoly.coffee.util.FileUtil;

@WebServlet(urlPatterns = {"/api/manage", "/api/report", "/api/qr"}, loadOnStartup = 1)
public final class ManagementServlet extends ApiServlet {
    private static final long serialVersionUID = 1L;
    private static final int QR_SIZE = 320;

    @Override
    protected Object get(HttpServletRequest request, String path) throws SQLException {
        access.requireRole(request, "manager");
        return switch (path) {
            case "/manage" -> loadManagement(request);
            case "/report" -> report(request);
            default -> super.get(request, path);
        };
    }

    private Map<String, ?> loadManagement(HttpServletRequest request) throws SQLException {
        String section = Objects.requireNonNullElse(request.getParameter("section"), "menu");
        String view = request.getParameter("view");
        var management = new ManagementDAO(db);
        if ("page".equals(view)) {
            int pageNumber = page(request);
            String status = filter(request, "active", 1);
            String type = filter(request, "category", 10);
            Integer category = type.isEmpty() ? null : Integer.valueOf(type);
            String role = filter(request, "role", 10);
            if ((category != null && category < 1) || !status.matches("|0|1") || !role.matches("|staff|customer"))
                throw fail(400, "Bộ lọc chưa hợp lệ.");
            Boolean active = status.isEmpty() ? null : "1".equals(status);
            return management.search(section, filter(request,"name",100), category,
                filter(request,"email",254), role, active, pageNumber);
        }
        var data = management.dashboard(section, "meta".equals(view));
        if (!"menu".equals(section)) return data;
        return Map.of("categories", data.get("categories"), "products", data.get("products"),
            "priceChanges", data.get("priceChanges"), "images", FileUtil.menuImages(getServletContext()));
    }

    private Object report(HttpServletRequest request) throws SQLException {
        String startValue = request.getParameter("start"), endValue = request.getParameter("end");
        if (startValue == null || endValue == null) throw fail(400, "Chọn khoảng ngày.");
        if (!startValue.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || !endValue.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
            throw fail(400,"Ngày báo cáo chưa hợp lệ.");
        LocalDate start = LocalDate.parse(startValue), end = LocalDate.parse(endValue);
        if (start.getYear()<2 || end.getYear()>9998 || end.isBefore(start) || end.isAfter(start.plusYears(1)))
            throw fail(400, "Khoảng ngày chưa hợp lệ.");
        var orders=new BillDAO(db);
        return "detail".equals(request.getParameter("view")) ? orders.revenueDetail(start,end) : orders.revenue(start,end);
    }

    @Override
    protected Object post(HttpServletRequest request, String path, JsonObject input) throws SQLException {
        if (!"/manage".equals(path)) return super.post(request, path, input);
        int manager=access.requireRole(request,"manager");
        if("password_reset".equals(getString(input,"entity",20,true)))
            new PasswordResetService(accounts).reset(getId(input,"id"));
        else new ManagementDAO(db).saveEntity(manager,input);
        return OK;
    }

    @Override
    protected boolean writeBinary(HttpServletRequest request, HttpServletResponse response, String path)
            throws SQLException, IOException {
        if (!"/qr".equals(path)) return false;
        qr(request, response);
        return true;
    }

    private void qr(HttpServletRequest r,HttpServletResponse response) throws SQLException,IOException {
        access.requireRole(r,"manager");
        String code=uuid(r.getParameter("code"));
        found(new MenuDAO(db).table(code));
        String base=r.getParameter("base");
        if(base==null || base.length()>300) throw fail(400,"Địa chỉ tạo QR chưa hợp lệ.");
        URI address=URI.create(base);
        boolean webAddress = "http".equalsIgnoreCase(address.getScheme()) || "https".equalsIgnoreCase(address.getScheme());
        if (!webAddress || address.getHost() == null || address.getPort() == 0 || address.getPort() > 65535
            || address.getUserInfo() != null || address.getRawQuery() != null || address.getRawFragment() != null)
            throw fail(400,"Địa chỉ tạo QR chưa hợp lệ.");
        String url = address.toASCIIString().replaceFirst("/+$", "") + "/?table=" + code;
        try {
            var matrix = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE);
            var image = new BufferedImage(QR_SIZE, QR_SIZE, BufferedImage.TYPE_BYTE_BINARY);
            for (int y = 0; y < QR_SIZE; y++) {
                for (int x = 0; x < QR_SIZE; x++) image.setRGB(x, y, matrix.get(x, y) ? 0xff000000 : 0xffffffff);
            }
            response.setContentType("image/png");
            ImageIO.write(image,"PNG",response.getOutputStream());
        } catch(com.google.zxing.WriterException ex) { throw new IOException(ex); }
    }
}
