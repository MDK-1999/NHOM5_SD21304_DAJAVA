package vn.fpoly.coffee.servlet;

import static vn.fpoly.coffee.util.ApiProblem.fail;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.time.format.DateTimeParseException;
import java.util.Map;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import vn.fpoly.coffee.util.ApiProblem;
import vn.fpoly.coffee.util.DatabaseContext;
import vn.fpoly.coffee.util.JdbcUtil;
import vn.fpoly.coffee.util.LoginAttempts;
import vn.fpoly.coffee.dao.UserDAO;
import vn.fpoly.coffee.util.SessionAccess;

abstract class ApiServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static final int MAX_BODY_BYTES = 16_384;
    protected static final Map<String, Boolean> OK = Map.of("ok", true);
    protected JdbcUtil db;
    protected UserDAO accounts;
    protected SessionAccess access;

    @Override
    public void init() throws ServletException {
        db = DatabaseContext.db(getServletContext());
        accounts = new UserDAO(db);
        access = new SessionAccess(accounts);
    }

    @Override protected void service(HttpServletRequest request,HttpServletResponse response) throws IOException {
        String path = request.getServletPath().substring("/api".length());
        try {
            switch (request.getMethod()) {
                case "GET" -> {
                    if (!writeBinary(request, response, path)) write(response, 200, get(request, path));
                }
                case "POST" -> write(response, "/orders".equals(path) ? 201 : 200, post(request, path, readJson(request)));
                default -> throw fail(405, "Phương thức không hợp lệ.");
            }
        } catch (ApiProblem ex) {
            if (ex.status() == 429) response.setIntHeader("Retry-After", LoginAttempts.WINDOW_SECONDS);
            write(response,ex.status(),Map.of("error",ex.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException | JsonParseException | DateTimeParseException ex) {
            write(response,400,Map.of("error","Dữ liệu chưa hợp lệ. Vui lòng kiểm tra lại."));
        } catch (SQLException ex) {
            writeSqlError(response, ex);
        }
    }

    private static JsonObject readJson(HttpServletRequest request) throws IOException {
        String fetchSite = request.getHeader("Sec-Fetch-Site");
        if ("cross-site".equalsIgnoreCase(fetchSite) || "same-site".equalsIgnoreCase(fetchSite))
            throw fail(403, "Yêu cầu phải được gửi từ trang của quán.");
        String type = request.getContentType();
        if (type == null || !"application/json".equalsIgnoreCase(type.split(";", 2)[0].strip()))
            throw fail(415, "Yêu cầu JSON.");
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) throw fail(413, "Dữ liệu gửi lên quá dài.");
        JsonElement input = JsonParser.parseString(new String(body, StandardCharsets.UTF_8));
        if (!input.isJsonObject()) throw fail(400, "Dữ liệu JSON phải là một đối tượng.");
        return input.getAsJsonObject();
    }

    private void writeSqlError(HttpServletResponse response, SQLException error) throws IOException {
        int code = error.getErrorCode();
        String message = switch (code) {
                case 50001 -> "Bàn hoặc mã QR hiện không còn hiệu lực.";
                case 50002 -> "Khung giờ đã đầy, đã đóng hoặc đã bắt đầu.";
                case 50003 -> "Có món hoặc tùy chọn không còn áp dụng. Vui lòng tải lại thực đơn.";
                case 50004 -> "Đơn chưa thể thanh toán, số tiền không khớp hoặc đã có hóa đơn.";
                case 50005 -> "Giá đã thay đổi. Vui lòng kiểm tra lại giỏ hàng.";
                case 50006 -> "Yêu cầu này không khớp với đơn đã gửi. Vui lòng kiểm tra lại.";
                case 50007 -> "Tài khoản không có quyền thực hiện thao tác này.";
                case 50008 -> "Không tìm thấy dữ liệu cần cập nhật.";
                case 50009 -> "Không thể chuyển bước này. Vui lòng tải lại đơn.";
                case 50010 -> "Không thể giảm sức chứa thấp hơn số đơn đã đặt.";
                case 50011 -> "Số lượng xuất hoặc giảm vượt tồn kho hiện có.";
                case 50012 -> "Không thể đổi đơn vị của nguyên liệu đã phát sinh giao dịch kho.";
                case 50013 -> "Mã gửi phiếu kho đã dùng cho nội dung khác. Vui lòng kiểm tra lịch sử phiếu.";
                case 50014 -> "Bàn chưa có phiên phục vụ đang mở hoặc phiên đã thay đổi.";
                case 50015 -> "Bàn đã có phiên đang mở hoặc yêu cầu không khớp phiên hiện tại.";
                case 50016 -> "Cần giao món và thu đủ tiền trước khi đóng phiên; đóng phiên trước khi ngừng dùng bàn.";
                case 50017 -> "Bàn còn đơn cũ chưa hoàn tất. Hãy xử lý đơn cũ trước khi mở phiên.";
                case 50018 -> "Tên hoặc số điện thoại nhận món chưa hợp lệ.";
                case 50019 -> "Phiên bàn cần có yêu cầu tính tiền trước khi thu.";
                case 50021 -> "Số điện thoại đã có các đơn đang xử lý trong khung giờ này.";
                case 50022 -> "Kiểm tra mã nhận món, thời gian và trạng thái đơn đặt trước.";
                case 2601,2627 -> "Thông tin này đã tồn tại.";
                case 547 -> "Thông tin liên kết hoặc giá trị chưa hợp lệ.";
                default -> null;
        };
        if (message != null) {
            int status = switch (code) {
                case 50007 -> 403;
                case 50018 -> 400;
                default -> 409;
            };
            var body = code == 50005 ? Map.of("error",message,"code","PRICE_CHANGED") : Map.of("error",message);
            write(response, status, body);
            return;
        }
        String state = error.getSQLState();
        log("FPOLY Coffee SQL state " + state + ", code " + code);
        boolean unavailable = error instanceof SQLTransientConnectionException
            || (state != null && (state.startsWith("08") || state.startsWith("HYT") || state.equals("28000")));
        int status = unavailable || code == 1205 ? 503 : 500;
        String text = code == 1205 ? "Dữ liệu đang được xử lý. Vui lòng thử lại."
            : unavailable ? "Chưa kết nối được dữ liệu. Vui lòng thử lại." : "Không xử lý được yêu cầu. Vui lòng thử lại.";
        write(response, status, Map.of("error", text));
    }

    protected Object get(HttpServletRequest request, String path) throws SQLException {
        throw fail(405, "Phương thức không hợp lệ.");
    }

    protected Object post(HttpServletRequest request, String path, JsonObject input) throws SQLException {
        throw fail(405, "Phương thức không hợp lệ.");
    }

    protected boolean writeBinary(HttpServletRequest request, HttpServletResponse response, String path)
            throws SQLException, IOException {
        return false;
    }

    private static void write(HttpServletResponse response, int status, Object value) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        JdbcUtil.JSON.toJson(value, response.getWriter());
    }
}
