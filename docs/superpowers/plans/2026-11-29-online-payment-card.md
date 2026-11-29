# Online card payment (SePay gateway, sandbox) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans (native, inline). Steps use checkbox syntax.

**Goal:** Checkout offers COD or online payment; online payment happens on SePay's sandbox page by card, QR or NAPAS QR. Manual bank transfer and the webhook QR flow are no longer offered for new payments (old rows keep working).

**Architecture:** A new `ONLINE` method maps to `payments.method='GATEWAY'`, `provider='SEPAY_PG_SANDBOX'`. The server signs the hosted-checkout form and confirms collection only by reading SePay's order API (on demand, from page polling and from a job). No migration.

**Tech Stack:** Spring Boot, JdbcTemplate, java.net.http, React, Vitest, Playwright.

**Spec:** `docs/superpowers/specs/2026-11-29-online-payment-card-design.md`

## Global Constraints

- Sandbox only: checkout `https://pay-sandbox.sepay.vn/v1/checkout/init`, API `https://pgapi-sandbox.sepay.vn/v1/`; enabled only with `SP-TEST-…` merchant and `spsk_test_…` secret.
- Disabled by default (`SEPAY_PG_ENABLED=false`). Secrets stay server-side, never logged.
- Invoice = `{orderNumber}-{paymentId}`.
- Signature: Base64 HMAC-SHA256 over `name=value` joined by `,` in submit order: merchant, operation, payment_method, order_invoice_number, order_amount, currency, order_description, success_url, error_url, cancel_url (absent fields omitted).
- Return URLs only for a configured public https base URL.
- Collect only when `order_status=CAPTURED`, same invoice, same amount, VND, and a `PAYMENT`/`APPROVED` transaction.
- New `BANK_TRANSFER` / `SEPAY` are refused unless `commerce.payments.bank.accept-new` / `commerce.payments.sepay.accept-new` is true (default false; set by the retained legacy-flow tests).
- The form endpoint takes `channel` ∈ `CARD|BANK_TRANSFER|NAPAS_BANK_TRANSFER`; endpoints live under `/gateway/`, config at `GET /api/payments/sepay-gateway/config`.

## Review Focus

- Paying the same transaction twice or concurrently records one collection. (Task 2)
- A CAPTURED answer with a different amount or invoice changes nothing. (Task 2)
- Money arriving after cancellation records the collection and one pending refund. (Task 2)
- A slow/failing SePay API never changes payment state and never holds a DB lock. (Task 2)
- A popup blocker must not stop the card page from opening: the form is a real submit button. (Task 4)

## Task 1: Settings, signature, API client
Files: `payment/SePayGatewaySettings.java`, `payment/SePayGatewaySignature.java`, `payment/SePayGatewayClient.java`, `application-commerce.properties`; test `commerce/payment/SePayGatewayUnitTest.java`.
- [ ] Failing tests: signature of a fixed field map equals the value computed independently; live keys rejected; localhost return URL ignored; client parses CAPTURED detail, returns empty on 404, throws on 500/oversize.
- [ ] Implement; run `-Dtest=SePayGatewayUnitTest`.

## Task 2: Create, verify, refund
Files: `payment/SePayGatewayPayments.java` (insert + form + view), `payment/SePayGatewayService.java` (verify), `payment/SePayGatewayCollection.java` (transaction), `payment/SePayGatewayController.java`, `payment/SePayGatewayJob.java`; modify `PaymentService`, `PaymentQueryService`, `RefundPolicy`, `CheckoutService`, `CheckoutQuoteService`, `OrderNotifications`; test `commerce/SePayGatewayIntegrationTest.java` with a mocked client.
- [ ] Failing integration tests for: create via checkout and retry; owner-only form; pending/mismatch/confirmed/repeat/late/API error; manual refund of a card collection; BANK_TRANSFER and SEPAY refused for new payments; disabled keys refuse ONLINE; unknown channel rejected.
- [x] Add `commerce.payments.bank.accept-new=true` and `commerce.payments.sepay.accept-new=true` to the existing legacy-flow tests.
- [ ] Implement; run the Java suite on a fresh test DB.

## Task 3: Frontend
Files: `CheckoutPage.jsx`, `PaymentPage.jsx`, `PaymentParts.jsx`, new `GatewayPayment.jsx`, `paymentApi.js`, `OrderParts.jsx`, `PaymentAdminDetailPage.jsx`, `RefundCreate.jsx`, `RefundResolve.jsx`; tests `GatewayPayment.test.jsx` plus updated suites.
- [ ] Failing tests: checkout shows COD and "Thanh toán online" (only when enabled), no bank transfer; payment page shows three buttons (Thẻ, Quét mã QR, QR NAPAS), each a real POST form with `target="_blank"` and the server fields for that channel; "Kiểm tra với SePay" updates the status.
- [ ] Implement; `npx vitest run`.

## Task 4: Scripts, docs, e2e, live check
Files: `scripts/sepay_sandbox.py` (+ operations test), `.env.example`, `docs/SEPAY_SANDBOX.md`, `frontend/e2e/manual-payments.spec.js`, `frontend/e2e/manual-refunds.spec.js`.
- [ ] Script loads optional `.env.sepaypg.local` (`SEPAY_PG_MERCHANT_ID`, `SEPAY_PG_SECRET_KEY`).
- [ ] Move the manual e2e specs to COD; run operations tests and Playwright on a fresh test DB.
- [ ] Live sandbox run from the web: user pays one card order and one QR order (button "Giả lập thanh toán"); verify both become "Đã thu tiền". Then PR.
