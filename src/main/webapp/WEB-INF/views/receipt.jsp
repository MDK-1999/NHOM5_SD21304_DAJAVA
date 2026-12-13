<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" session="false" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<fmt:setLocale value="vi_VN" scope="page"/>
<!doctype html>
<html lang="vi">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>Phiếu thanh toán · Cà phê FPOLY</title>
  <link rel="stylesheet" href="style.css?v=16">
  <script type="module" src="invoice.js?v=3"></script>
</head>
<body class="operations receipt-page">
  <header class="header"><div class="wrap header-inner">
    <a class="brand" href="./" aria-label="Cà phê FPOLY, về cửa hàng"><span class="brand-mark" aria-hidden="true">FP</span><span>Cà phê FPOLY<small>VẬN HÀNH</small></span></a>
    <a class="button secondary" href="operations.html">Về vận hành</a>
  </div></header>
  <main class="receipt">
    <c:choose><c:when test="${not empty problem}">
      <p role="alert"><c:out value="${problem}"/></p>
    </c:when><c:otherwise>
      <div class="receipt-actions"><button id="print" class="button" type="button">In phiếu</button></div>
      <article class="receipt-paper" aria-label="Phiếu thanh toán">
        <div class="receipt-heading"><p>Cà phê FPOLY</p><h1>Phiếu thanh toán</h1>
          <p class="muted">#${receipt.invoice().id()} · Đơn #${receipt.id()}</p></div>
        <dl class="receipt-details">
          <dt>Kênh bán</dt><dd>${receipt.channel() eq 'table' ? 'Tại bàn qua QR' : (receipt.channel() eq 'pickup' ? 'Đặt trước' : 'Tại quầy')}<c:if test="${not empty receipt.tableName()}"> · <c:out value="${receipt.tableName()}"/></c:if></dd>
          <dt>Thời điểm thu</dt><dd><fmt:parseDate value="${receipt.invoice().paidAt()}" pattern="yyyy-MM-dd'T'HH:mm:ss" timeZone="UTC" var="paid"/><fmt:formatDate value="${paid}" pattern="HH:mm, dd/MM/yyyy" timeZone="Asia/Ho_Chi_Minh"/></dd>
          <dt>Nhân viên</dt><dd><c:out value="${receipt.invoice().staffName()}"/></dd>
          <dt>Phương thức</dt><dd>${receipt.invoice().method() eq 'cash' ? 'Tiền mặt' : 'Chuyển khoản'}</dd>
        </dl>
        <table class="receipt-items"><thead><tr><th scope="col">Món</th><th scope="col">SL</th><th scope="col">Đơn giá</th><th scope="col">Thành tiền</th></tr></thead>
          <tbody><c:forEach items="${receipt.items()}" var="item">
            <tr><td><c:out value="${item.productName}"/>
              <c:if test="${not empty item.sugar or not empty item.ice}"><small class="muted"><c:if test="${not empty item.sugar}">Đường <c:out value="${item.sugar}"/>%</c:if><c:if test="${not empty item.sugar and not empty item.ice}"> · </c:if><c:if test="${not empty item.ice}">Đá <c:out value="${item.ice}"/>%</c:if></small></c:if>
            </td><td>${item.quantity}</td><td><fmt:formatNumber value="${item.unitPrice}"/> ₫</td><td><fmt:formatNumber value="${item.quantity * item.unitPrice}"/> ₫</td></tr>
          </c:forEach></tbody>
        </table>
        <div class="receipt-total split"><strong>Tổng đã thu</strong><strong><fmt:formatNumber value="${receipt.invoice().total()}"/> ₫</strong></div>
      </article>
    </c:otherwise></c:choose>
  </main>
</body>
</html>
