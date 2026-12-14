const assert = require('node:assert/strict');
const { createHmac } = require('node:crypto');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const secret = 'a'.repeat(64);
const sign = payload => createHmac('sha256', secret).update(payload).digest('hex');
const source = readFileSync(join(__dirname, 'Code.gs'), 'utf8');

function relay() {
  const sent = [];
  const cache = new Map();
  const scope = vm.createContext({
    PropertiesService: { getScriptProperties: () => ({ getProperty: key => key === 'FPOLY_MAIL_SECRET' && secret }) },
    Utilities: { Charset: { UTF_8: 'UTF-8' },
      computeHmacSha256Signature: (payload, key) => Array.from(createHmac('sha256', key).update(payload).digest()) },
    CacheService: { getScriptCache: () => ({ get: key => cache.get(key), put: (key, value) => cache.set(key, value) }) },
    LockService: { getScriptLock: () => ({ tryLock: () => true, releaseLock() {} }) },
    MailApp: { sendEmail: (...mail) => sent.push(mail) },
    ContentService: { MimeType: { JSON: 'json' }, createTextOutput: json => ({ setMimeType: () => json }) },
  });
  vm.runInContext(source, scope);
  return { sent, execute: (overrides = {}, signature) => {
    const payload = JSON.stringify({
      to: 'test@example.test', subject: 'Mã khôi phục mật khẩu',
      body: 'Mã khôi phục mật khẩu của bạn\n1234567890abcdef\nMã có hiệu lực trong 10 phút và chỉ dùng một lần.',
      issuedAt: Math.floor(Date.now() / 1000), nonce: 'abcdefghijklmnop', ...overrides,
    });
    const event = { postData: { contents: JSON.stringify({ payload, signature: signature ?? sign(payload) }) } };
    return JSON.parse(scope.doPost(event)).ok;
  } };
}

test('signed request delivers the Vietnamese template once', () => {
  const mail = relay();
  assert.equal(mail.execute(), true);
  assert.equal(mail.execute(), false);
  assert.equal(mail.sent.length, 1);
  assert.equal(mail.sent[0][0], 'test@example.test');
  assert.match(mail.sent[0][1], /Mã khôi phục mật khẩu$/);
});

test('rejects wrong signatures and expired requests', () => {
  const mail = relay();
  assert.equal(mail.execute({}, 'b'.repeat(64)), false);
  assert.equal(mail.execute({ issuedAt: 1 }), false);
  assert.equal(mail.sent.length, 0);
});

test('rejects bulk recipients and content outside the two templates', () => {
  const mail = relay();
  assert.equal(mail.execute({ to: 'qa@example.test,other@example.test' }), false);
  assert.equal(mail.execute({ body: 'Other unapproved content' }), false);
  assert.equal(mail.sent.length, 0);
});

test('accepts the separate temporary employee password template', () => {
  const mail = relay();
  assert.equal(mail.execute({ subject: 'Mật khẩu tạm thời',
    body: 'Mật khẩu tạm thời của bạn\n0123456789abcdefghijklmn\nĐăng nhập và đổi mật khẩu ngay.' }), true);
  assert.match(mail.sent[0][1], /Mật khẩu tạm thời$/);
});
