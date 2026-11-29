import { test, expect } from '@playwright/test';
import { createHmac, randomUUID } from 'node:crypto';

async function api(page,path,method='GET',data,key){
  const headers={};
  if(method!=='GET'){const csrf=await(await page.request.get('/api/csrf')).json();headers[csrf.headerName]=csrf.token;}
  if(key)headers['Idempotency-Key']=key;
  const response=await page.request.fetch(`/api${path}`,{method,headers,...(data===undefined?{}:{data})});
  expect(response.ok(),`${method} ${path}: ${await response.text()}`).toBeTruthy();
  return response.json();
}
// ADMIN accounts land on /admin after login; customers and staff return to the cart.
const landingAfterLogin = username => username === (process.env.E2E_ADMIN_USER || 'admin') ? /\/admin$/ : /\/cart$/;
async function login(page,username){
  await page.goto('/login');await page.getByLabel('Tên đăng nhập',{exact:true}).fill(username);
  await page.getByLabel('Mật khẩu',{exact:true}).fill(process.env.DEMO_PASSWORD);
  await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();await expect(page).toHaveURL(landingAfterLogin(username));
}

test('SePay QR checkout verifies signed transfers once and permits manual refund proof after cancellation',async({page,request,browser,baseURL})=>{
  test.setTimeout(120000);
  test.skip(!process.env.DEMO_PASSWORD||!process.env.SEPAY_WEBHOOK_SECRET,'Provide isolated demo credentials and a sandbox-only HMAC key.');
  expect((await(await request.get('/api/commerce/runtime')).json()).isolatedData).toBe(true);
  expect((await(await request.get('/api/payments/sepay/config')).json()).enabled).toBe(true);
  page.setDefaultTimeout(10000);
  const errors=[];page.on('pageerror',e=>errors.push(e.message));
  await page.setViewportSize({width:1440,height:1000});await login(page,'customer');
  if(await page.getByRole('button',{name:'Xóa tất cả',exact:true}).isVisible()){
    await page.getByRole('button',{name:'Xóa tất cả',exact:true}).click();await page.getByRole('button',{name:'Đồng ý xóa hết',exact:true}).click();
  }
  // New checkouts no longer offer the webhook QR; older orders still use it. The app under test runs with SEPAY_ACCEPT_NEW=true
  // so this spec can create one such order through the API and keep the legacy flow covered.
  const catalog=await api(page,'/commerce/catalog/variants?query=Oslo&page=0&size=12');
  const variant=catalog.items.find(item=>item.active&&item.availableQuantity>=1);expect(variant).toBeTruthy();
  const cart=await api(page,'/cart/items','POST',{variantId:variant.id,quantity:1});
  const body={cartId:cart.id,paymentMethod:'SEPAY',assemblyRequested:false,shippingAddress:{recipientName:'SePay Browser TEST',phone:'0900000000',addressLine1:'12 Test Sandbox',wardName:'Phường 1',districtName:'Quận 3',provinceName:'Hồ Chí Minh',countryCode:'VN'}};
  const quote=await api(page,'/checkout/quote','POST',body);
  const order=await api(page,'/checkout/orders','POST',{...body,quoteFingerprint:quote.quoteFingerprint},randomUUID());
  await page.goto(`/orders/${order.id}/payments`);
  await expect(page.getByRole('img',{name:/QR thanh toán SePay/})).toBeVisible();
  await expect.poll(()=>page.getByRole('img',{name:/QR thanh toán SePay/}).evaluate(img=>img.complete&&img.naturalWidth>0)).toBe(true);
  let summary=await(await page.request.get(`/api/orders/${order.id}/payments`)).json();const payment=summary.items[0];
  expect(payment.sepay.transferContent).toMatch(/^SEVQR DH[0-9]{8}$/);
  await page.screenshot({path:'test-results/commerce-sepay-qr-desktop.png',fullPage:true});await page.setViewportSize({width:390,height:844});
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1)).toBe(true);await page.screenshot({path:'test-results/commerce-sepay-qr-mobile.png',fullPage:true});
  const id=String(Date.now()),reference='E2E-'+randomUUID();
  const transfer={id,gateway:payment.sepay.bank,transactionDate:new Date().toISOString().slice(0,19).replace('T',' '),accountNumber:payment.sepay.accountNumber,subAccount:null,code:payment.sepay.code,content:payment.sepay.transferContent,transferType:'in',transferAmount:Number(payment.amount),referenceCode:reference};
  async function deliver(value){const body=JSON.stringify(value),timestamp=String(Math.floor(Date.now()/1000));return request.post('/api/payments/sepay/webhook',{headers:{'Content-Type':'application/json','X-SePay-Timestamp':timestamp,'X-SePay-Signature':'sha256='+createHmac('sha256',process.env.SEPAY_WEBHOOK_SECRET).update(timestamp+'.'+body).digest('hex')},data:body});}
  expect((await deliver({...transfer,id:id+'1',transferAmount:transfer.transferAmount+1})).status()).toBe(200);
  summary=await(await page.request.get(`/api/orders/${order.id}/payments`)).json();expect(summary.items[0].status).toBe('PENDING');
  expect((await deliver(transfer)).status()).toBe(200);expect((await deliver(transfer)).status()).toBe(200);
  await page.getByRole('button',{name:'Làm mới thanh toán',exact:true}).click();await expect(page.getByTestId('payment-remaining')).toHaveText('0 ₫');await expect(page.getByRole('img',{name:/QR thanh toán SePay/})).toHaveCount(0);
  const csrf=await(await page.request.get('/api/csrf')).json();const cancelled=await page.request.post(`/api/orders/${order.id}/cancel`,{headers:{[csrf.headerName]:csrf.token},data:{reason:'Sandbox browser verification complete'}});expect(cancelled.ok()).toBe(true);
  const context=await browser.newContext({baseURL});const admin=await context.newPage();await login(admin,'admin');
  const refunds=await(await admin.request.get(`/api/admin/orders/${order.id}/refunds`)).json();expect(refunds.items).toHaveLength(1);
  const refund=refunds.items[0];expect(refund.provider).toBe('SEPAY_SANDBOX');
  await admin.goto(`/admin/refunds/${refund.id}`);await admin.getByLabel('Tham chiếu hoàn tiền',{exact:true}).fill('SANDBOX-REFUND-'+order.id);
  await admin.getByLabel('Tôi đã đối chiếu chứng từ và xác nhận đã trả đủ số tiền này.',{exact:true}).check();await admin.getByRole('button',{name:'Kiểm tra chứng từ hoàn',exact:true}).click();
  await expect(admin.getByRole('button',{name:'Xác nhận đã hoàn tiền',exact:true})).toBeEnabled();await admin.getByRole('button',{name:'Xác nhận đã hoàn tiền',exact:true}).click();
  await expect(admin.getByText('Đã ghi nhận chứng từ hoàn tiền.',{exact:true})).toBeVisible();await context.close();expect(errors).toEqual([]);
});
