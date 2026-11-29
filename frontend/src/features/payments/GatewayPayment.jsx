import { useCallback, useEffect, useRef, useState } from 'react';
import { ErrorNotice, Icon } from '../../components/ui';
import { formatMoney } from '../../lib/format';

export const GATEWAY_PROVIDER = 'SEPAY_PG_SANDBOX';
/** Button labels in display order; keys are SePay's payment_method codes. */
export const gatewayChannels = { CARD: 'Thẻ', BANK_TRANSFER: 'Quét mã QR', NAPAS_BANK_TRANSFER: 'QR NAPAS' };
const channelDetails = {
  CARD: { icon: 'card', hint: 'Thẻ tín dụng / ghi nợ' },
  BANK_TRANSFER: { icon: 'qr', hint: 'VietQR qua app ngân hàng' },
  NAPAS_BANK_TRANSFER: { icon: 'bank', hint: 'QR liên ngân hàng NAPAS' },
};
export const gatewayResults = {
  CONFIRMED: 'SePay đã xác nhận thanh toán. Khoản thu đã được ghi nhận.',
  PENDING: 'SePay chưa ghi nhận thanh toán cho khoản này. Nếu bạn vừa trả xong, đợi vài giây rồi kiểm tra lại.',
  MISMATCH: 'Kết quả từ SePay không khớp với khoản này nên chưa được ghi nhận. Vui lòng liên hệ cửa hàng.',
};
const AUTO_EVERY_MS = 10_000;
const AUTO_FOR_MS = 15 * 60 * 1000;

/** Pays a pending gateway payment on SePay's sandbox page; the order only counts as paid after the server asks SePay. */
export default function GatewayPayment({ summary, client, orderId, lock, onSummary }) {
  const payment = summary.items.find(item => item.provider === GATEWAY_PROVIDER && item.status === 'PENDING');
  const paymentId = payment?.id; const payable = payment?.gateway?.payable === true;
  const channels = (payment?.gateway?.channels || []).filter(channel => Object.hasOwn(gatewayChannels, channel));
  const channelKey = channels.join(',');
  const [forms, setForms] = useState({}); const [formError, setFormError] = useState(null);
  const [checking, setChecking] = useState(false); const [message, setMessage] = useState(''); const [error, setError] = useState(null); const [warning, setWarning] = useState('');
  const opened = useRef(false);

  useEffect(() => {
    setForms({}); setFormError(null);
    if (!payable || !channelKey) return undefined;
    const controller = new AbortController();
    // Forms are fetched up front so each button is a real submit: popup blockers allow it and the secret never leaves the server.
    Promise.all(channelKey.split(',').map(channel => client.gatewayForm(orderId, paymentId, channel, controller.signal).then(form => [channel, form])))
      .then(entries => { if (!controller.signal.aborted) setForms(Object.fromEntries(entries)); })
      .catch(failure => { if (!controller.signal.aborted && failure.name !== 'AbortError') setFormError(failure); });
    return () => controller.abort();
  }, [client, orderId, paymentId, payable, channelKey]);

  const verify = useCallback(async manual => {
    if (lock.current) return; lock.current = true;
    if (manual) { setChecking(true); setError(null); setMessage(''); }
    try {
      const value = await client.gatewayVerify(orderId, paymentId);
      const result = value.verification?.result;
      onSummary(value); setWarning('');
      if (manual || result === 'CONFIRMED') setMessage(gatewayResults[result] || '');
    } catch (failure) {
      if (manual) setError(failure); else setWarning('Chưa kiểm tra được với SePay. Bạn có thể bấm “Kiểm tra với SePay” để thử lại.');
    } finally { lock.current = false; if (manual) setChecking(false); }
  }, [client, lock, onSummary, orderId, paymentId]);

  useEffect(() => {
    if (!paymentId || !payment?.gateway?.canVerify) return undefined;
    const deadline = Date.now() + AUTO_FOR_MS;
    const tick = () => {
      if (document.hidden) return;
      if (Date.now() >= deadline) { clearInterval(timer); setWarning('Đã tạm dừng tự kiểm tra. Bấm “Kiểm tra với SePay” sau khi thanh toán xong.'); return; }
      verify(false);
    };
    const timer = setInterval(tick, AUTO_EVERY_MS);
    const focus = () => { if (opened.current) tick(); };
    window.addEventListener('focus', focus);
    return () => { clearInterval(timer); window.removeEventListener('focus', focus); };
  }, [paymentId, payment?.gateway?.canVerify, verify]);

  if (!payment) return message ? <div className="notice success" role="status">{message}</div> : null;
  return <section className="panel gateway-payment" aria-label="Thanh toán online qua SePay">
    <div className="panel-heading gateway-heading">
      <div><span className="eyebrow">THANH TOÁN ONLINE</span><h2>Chọn cách thanh toán</h2></div>
      <div className="gateway-amount"><span>Số tiền</span><strong>{formatMoney(payment.amount)}</strong></div>
    </div>
    <div className="gateway-body">
      <p className="gateway-sandbox"><span className="gateway-badge">SANDBOX</span>Môi trường thử nghiệm của SePay, không dùng tiền thật. Trang thanh toán mở ở thẻ mới.</p>
      {payable ? <div className="gateway-options">{channels.map(channel => {
        const form = forms[channel]; const option = channelDetails[channel];
        return <form key={channel} method="post" action={form?.action} target="_blank" rel="noopener" onSubmit={() => { opened.current = true; }} aria-label={gatewayChannels[channel]}>
          {(form?.fields || []).map(field => <input key={field.name} type="hidden" name={field.name} value={field.value} />)}
          <button className="gateway-option" type="submit" disabled={!form} aria-label={gatewayChannels[channel]}>
            <span className="gateway-option-icon"><Icon name={option.icon} size={22} /></span>
            <span className="gateway-option-text"><strong>{gatewayChannels[channel]}</strong><small>{form ? option.hint : 'Đang chuẩn bị…'}</small></span>
            <Icon className="gateway-option-arrow" name="arrow" size={18} />
          </button>
        </form>;
      })}</div> : <p className="notice warning">Khoản này hiện không thể thanh toán online. Hãy làm mới trang hoặc liên hệ cửa hàng.</p>}
      <ErrorNotice error={formError || error} />
      {warning && <p className="notice warning" role="status">{warning}</p>}
      {message && <p className="notice" role="status">{message}</p>}
      <div className="gateway-footer">
        <p className="muted small">{payable && channels.includes('BANK_TRANSFER') ? 'Với QR, bấm “Giả lập thanh toán” trên trang SePay, không quét bằng app ngân hàng thật. ' : ''}Đơn tự cập nhật sau khi SePay xác nhận.</p>
        {payment.gateway?.canVerify && <button className="button secondary gateway-verify" type="button" disabled={checking} onClick={() => verify(true)}><Icon name="check" size={16} />{checking ? 'Đang kiểm tra…' : 'Kiểm tra với SePay'}</button>}
      </div>
    </div>
  </section>;
}

/** Staff re-check of one gateway payment; never marks it paid without SePay's answer. */
export function GatewayStaffVerify({ selected, client, onUpdated }) {
  const [busy, setBusy] = useState(false); const [error, setError] = useState(null); const [message, setMessage] = useState('');
  const active = selected?.provider === GATEWAY_PROVIDER && selected.gateway?.canVerify && selected.status !== 'SUCCEEDED';
  if (!active) return message ? <div className="notice success" role="status">{message}</div> : null;
  async function check() {
    setBusy(true); setError(null); setMessage('');
    try { const value = await client.staffGatewayVerify(selected.id); onUpdated(value); setMessage(gatewayResults[value.verification?.result] || ''); }
    catch (failure) { setError(failure); }
    finally { setBusy(false); }
  }
  return <section className="panel gateway-staff-verify"><div className="panel-heading"><h2>Kiểm tra với SePay</h2></div><div className="order-section-body">
    <p className="muted small">Hỏi SePay Sandbox trạng thái khoản này. Chỉ ghi nhận khi đúng mã, đúng số tiền và SePay báo đã thu.</p>
    <ErrorNotice error={error} />{message && <p className="notice" role="status">{message}</p>}
    <button className="button full" disabled={busy} onClick={check}>{busy ? 'Đang kiểm tra…' : 'Kiểm tra với SePay'}</button>
  </div></section>;
}
