import React from 'react';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';
import { MemoryRouter } from 'react-router-dom';
import App from './App';
import { emptyCart, staff } from './test/fixtures';
import { customerSession, payment, paymentSummary, staffPayment, staffPaymentSummary } from './test/paymentFixtures';

afterEach(() => { vi.useRealTimers(); vi.unstubAllGlobals(); sessionStorage.clear(); });
function mount(path, handlers = {}, session = customerSession) {
  const calls = [];
  vi.stubGlobal('fetch', vi.fn(async (url, options = {}) => {
    const method = options.method || 'GET'; calls.push({ url, ...options, method });
    const handler = handlers[`${method} ${url}`]; let value;
    if (handler) value = typeof handler === 'function' ? await handler(options) : handler;
    else if (url === '/api/session') value = session;
    else if (url === '/api/csrf') value = { token: 'csrf', headerName: 'X-CSRF-TOKEN' };
    else if (url === '/api/session/login') value = session.authenticated ? session : staff;
    else if (url === '/api/cart/merge') value = emptyCart;
    else throw new Error(`Unexpected HTTP ${method} ${url}`);
    return new Response(JSON.stringify(value.body ?? value), { status: Object.hasOwn(value, 'body') ? value.status : 200, headers: { 'Content-Type': 'application/json' } });
  }));
  return { ...render(<MemoryRouter initialEntries={[path]}><App /></MemoryRouter>), calls };
}

const channels = ['CARD', 'BANK_TRANSFER', 'NAPAS_BANK_TRANSFER'];
const gatewayPayment = { ...payment, method: 'GATEWAY', provider: 'SEPAY_PG_SANDBOX', gateway: { environment: 'SANDBOX', channels, canVerify: true, payable: true } };
const gatewaySummary = { ...paymentSummary, gateway: { enabled: true, environment: 'SANDBOX', channels }, items: [gatewayPayment], canCreate: false, createBlockReason: 'PAYMENT_PENDING_EXISTS' };
const paid = { ...gatewaySummary, collectedAmount: '2550000.00', remainingAmount: '0.00', items: [{ ...gatewayPayment, status: 'SUCCEEDED', reference: 'PG-tx-1', gateway: { ...gatewayPayment.gateway, payable: false } }] };
const form = channel => ({ action: 'https://pay-sandbox.sepay.vn/v1/checkout/init', fields: [{ name: 'merchant', value: 'SP-TEST-DEMO' }, { name: 'payment_method', value: channel }, { name: 'order_invoice_number', value: 'NN-101-31' }, { name: 'signature', value: `sig-${channel}` }] });
const formHandlers = Object.fromEntries(channels.map(channel => [`GET /api/orders/101/payments/31/gateway/checkout?channel=${channel}`, form(channel)]));

it('shows three real POST forms to the SePay sandbox page, one per channel, with server-signed fields', async () => {
  const { calls } = mount('/orders/101/payments', { 'GET /api/orders/101/payments': gatewaySummary, ...formHandlers });
  const section = await screen.findByRole('region', { name: 'Thanh toán online qua SePay' });
  for (const [channel, label] of [['CARD', 'Thẻ'], ['BANK_TRANSFER', 'Quét mã QR'], ['NAPAS_BANK_TRANSFER', 'QR NAPAS']]) {
    const button = await within(section).findByRole('button', { name: label });
    await waitFor(() => expect(button).toBeEnabled());
    const element = within(section).getByRole('form', { name: label });
    expect(element).toHaveAttribute('method', 'post');
    expect(element).toHaveAttribute('target', '_blank');
    expect(element).toHaveAttribute('action', 'https://pay-sandbox.sepay.vn/v1/checkout/init');
    expect(element.querySelector('input[name="payment_method"]')).toHaveValue(channel);
    expect(element.querySelector('input[name="signature"]')).toHaveValue(`sig-${channel}`);
  }
  expect(screen.getByText(/Giả lập thanh toán/)).toBeInTheDocument();
  expect(screen.getByRole('heading', { name: 'SePay Sandbox · Không dùng tiền thật' })).toBeInTheDocument();
  expect(calls.filter(call => call.method === 'POST')).toHaveLength(0);
});

it('"Kiểm tra với SePay" asks the server and shows the verified result', async () => {
  const user = userEvent.setup();
  const { calls } = mount('/orders/101/payments', { 'GET /api/orders/101/payments': gatewaySummary, ...formHandlers,
    'POST /api/orders/101/payments/31/gateway/verify': { ...paid, verification: { result: 'CONFIRMED' } } });
  await user.click(await screen.findByRole('button', { name: 'Kiểm tra với SePay' }));
  expect(await screen.findByText(/SePay đã xác nhận thanh toán/)).toBeInTheDocument();
  expect(screen.getAllByText('Đã thu tiền').length).toBeGreaterThan(0);
  expect(screen.queryByRole('button', { name: 'Thẻ' })).not.toBeInTheDocument();
  expect(calls.filter(call => call.url === '/api/orders/101/payments/31/gateway/verify')).toHaveLength(1);
});

it('a pending answer keeps the payment open and says so', async () => {
  const user = userEvent.setup();
  mount('/orders/101/payments', { 'GET /api/orders/101/payments': gatewaySummary, ...formHandlers,
    'POST /api/orders/101/payments/31/gateway/verify': { ...gatewaySummary, verification: { result: 'PENDING' } } });
  await user.click(await screen.findByRole('button', { name: 'Kiểm tra với SePay' }));
  expect(await screen.findByText(/SePay chưa ghi nhận thanh toán/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: 'Quét mã QR' })).toBeInTheDocument();
});

it('checks with SePay automatically every 10 seconds while the page is open', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  let verifies = 0;
  const { calls } = mount('/orders/101/payments', { 'GET /api/orders/101/payments': gatewaySummary, ...formHandlers,
    'POST /api/orders/101/payments/31/gateway/verify': () => { verifies++; return { ...gatewaySummary, verification: { result: 'PENDING' } }; } });
  await screen.findByRole('button', { name: 'Kiểm tra với SePay' });
  expect(verifies).toBe(0);
  await act(async () => { await vi.advanceTimersByTimeAsync(10_000); });
  await waitFor(() => expect(verifies).toBe(1));
  await act(async () => { await vi.advanceTimersByTimeAsync(10_000); });
  await waitFor(() => expect(verifies).toBe(2));
  expect(screen.queryByText(/SePay chưa ghi nhận/)).not.toBeInTheDocument();
  expect(calls.some(call => call.url.includes('/sepay/'))).toBe(false);
});

it('staff can re-check a gateway payment with SePay but cannot confirm it by hand', async () => {
  const user = userEvent.setup();
  const staffGateway = { ...staffPayment, method: 'GATEWAY', provider: 'SEPAY_PG_SANDBOX', canConfirm: false, gateway: gatewayPayment.gateway };
  const detail = { ...staffPaymentSummary, items: [staffGateway] };
  const { calls } = mount('/admin/payments/31', { 'GET /api/admin/payments/31': detail,
    'POST /api/admin/payments/31/gateway/verify': { ...detail, items: [{ ...staffGateway, status: 'SUCCEEDED' }], verification: { result: 'CONFIRMED' } } }, staff);
  await user.click(await screen.findByRole('button', { name: 'Kiểm tra với SePay' }));
  expect(await screen.findByText(/SePay đã xác nhận thanh toán/)).toBeInTheDocument();
  expect(screen.queryByLabelText('Mã chứng từ / tham chiếu')).not.toBeInTheDocument();
  expect(calls.filter(call => call.url === '/api/admin/payments/31/gateway/verify')).toHaveLength(1);
});
