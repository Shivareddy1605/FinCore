// FinCore pilot. Store the dedicated secret in Script Properties only.
function doPost(e) {
  try {
    const raw = e.postData.contents;
    if (raw.length > 600) throw Error();
    const [signature, time, id, stage, code, to] = raw.split('\n');
    if (raw.split('\n').length !== 6 || !/^\d{13}$/.test(time) ||
        Math.abs(Date.now() - Number(time)) > 90000 ||
        !/^[a-f0-9-]{36}$/.test(id) || !/^[a-f0-9]{64}$/.test(signature)) throw Error();
    const props = PropertiesService.getScriptProperties();
    const key = props.getProperty('FINCORE_MAIL_SECRET');
    if (!key || !/^[A-Za-z0-9_-]{32,128}$/.test(key)) throw Error();
    const bytes = Utilities.computeHmacSha256Signature(raw.slice(65), key, Utilities.Charset.UTF_8);
    const expected = bytes.map(b => ('0' + (b & 255).toString(16)).slice(-2)).join('');
    let diff = 0;
    for (let i = 0; i < 64; i++) diff |= expected.charCodeAt(i) ^ signature.charCodeAt(i);
    if (diff !== 0 || !/^(email|login|verify|reset)$/.test(stage) ||
        to.length > 254 || !/^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/.test(to)) throw Error();
    const longCode = stage === 'verify' || stage === 'reset';
    if (!(longCode ? /^\d{8}$/ : /^\d{6}$/).test(code)) throw Error();
    const lock = LockService.getScriptLock();
    lock.waitLock(3000);
    try {
      const used = JSON.parse(props.getProperty('used') || '{}');
      for (const k of Object.keys(used)) if (used[k] < Date.now()) delete used[k];
      if (used[id] || Object.keys(used).length >= 100 || MailApp.getRemainingDailyQuota() < 1) throw Error();
      used[id] = Number(time) + 90000;
      props.setProperty('used', JSON.stringify(used));
    } finally {
      lock.releaseLock();
    }
    const title = stage === 'reset' ? 'Reset your FinCore password' :
      stage === 'login' ? 'Sign in to FinCore' : 'Verify your FinCore email';
    MailApp.sendEmail(to, title, title + '. Your code is ' + code +
      '. It expires in ' + (longCode ? 10 : 5) + ' minutes. Never share it.');
    return ContentService.createTextOutput('sent-' + id);
  } catch (_) {
    return ContentService.createTextOutput('rejected');
  }
}
