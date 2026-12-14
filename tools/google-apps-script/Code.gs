function doPost(event) {
  try {
    const text = event?.postData?.contents;
    if (!text || text.length > 4096) return result_(false);
    const { payload, signature } = JSON.parse(text);
    const secret = PropertiesService.getScriptProperties().getProperty('FPOLY_MAIL_SECRET');
    if (!secret || !/^[a-f0-9]{64}$/.test(secret) || typeof payload !== 'string' ||
        typeof signature !== 'string' || !/^[a-f0-9]{64}$/.test(signature)) return result_(false);

    const expected = Utilities.computeHmacSha256Signature(payload, secret, Utilities.Charset.UTF_8);
    let difference = 0;
    expected.forEach((byte, index) => {
      difference |= (byte & 255) ^ parseInt(signature.slice(index * 2, index * 2 + 2), 16);
    });
    if (difference !== 0) return result_(false);

    const mail = JSON.parse(payload);
    const recovery = mail.subject === 'Mã khôi phục mật khẩu';
    const temporary = mail.subject === 'Mật khẩu tạm thời';
    if (!Number.isSafeInteger(mail.issuedAt) || Math.abs(Date.now() / 1000 - mail.issuedAt) > 120 ||
        typeof mail.nonce !== 'string' || !/^[A-Za-z0-9_-]{16}$/.test(mail.nonce) ||
        typeof mail.to !== 'string' || !/^[\w.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/.test(mail.to) ||
        mail.to.length > 254 || typeof mail.body !== 'string' || mail.body.length > 500 ||
        (!recovery && !temporary)) return result_(false);

    const expectedBody = recovery
      ? /^Mã khôi phục mật khẩu của bạn\n[A-Za-z0-9_-]{16}\nMã có hiệu lực trong 10 phút và chỉ dùng một lần\.$/
      : /^Mật khẩu tạm thời của bạn\n[A-Za-z0-9_-]{24}\nĐăng nhập và đổi mật khẩu ngay\.$/;
    if (!expectedBody.test(mail.body)) return result_(false);

    const lock = LockService.getScriptLock();
    if (!lock.tryLock(2000)) return result_(false);
    try {
      const cache = CacheService.getScriptCache();
      if (cache.get(mail.nonce)) return result_(false);
      cache.put(mail.nonce, '1', 240);
    } finally {
      lock.releaseLock();
    }

    MailApp.sendEmail(mail.to, 'Cà phê FPOLY - ' + mail.subject, mail.body, { name: 'Cà phê FPOLY' });
    return result_(true);
  } catch (_) {
    return result_(false);
  }
}

function result_(ok) {
  return ContentService.createTextOutput(JSON.stringify({ ok })).setMimeType(ContentService.MimeType.JSON);
}
