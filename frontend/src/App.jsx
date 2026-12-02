import { useEffect, useRef, useState } from 'react';
import { Link, Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { createApiClient } from './lib/apiClient';
import { SessionContext } from './lib/session';
import { ErrorNotice, Icon, Loading } from './components/ui';
import SiteFooter from './components/SiteFooter';
import StoreHeader from './components/StoreHeader';
import CartPage from './features/cart/CartPage';
import HomePage from './features/home/HomePage';
import SalePage from './features/catalog/SalePage';
import ProductDetailPage from './features/catalog/ProductDetailPage';
import CatalogAdminPage from './features/catalog/CatalogAdminPage';
import LoginPage from './features/auth/LoginPage';
import RegisterPage from './features/auth/RegisterPage';
import ForgotPasswordPage from './features/auth/ForgotPasswordPage';
import PasswordResetPage from './features/auth/PasswordResetPage';
import AccountPage from './features/account/AccountPage';
import AccountPasswordPage from './features/account/AccountPasswordPage';
import UserAdminPage from './features/accounts/UserAdminPage';
import CouponAdminPage from './features/promotions/CouponAdminPage';
import InventoryReceiptPage from './features/inventory/InventoryReceiptPage';
import StockOperationsPage from './features/inventory/StockOperationsPage';
import OrderDispatchPage from './features/inventory/OrderDispatchPage';
import ShipmentLifecyclePage from './features/inventory/ShipmentLifecyclePage';
import CheckoutPage from './features/checkout/CheckoutPage';
import OrdersPage from './features/orders/OrdersPage';
import OrderDetailPage from './features/orders/OrderDetailPage';
import OrderAdminPage from './features/orders/OrderAdminPage';
import OrderAdminDetailPage from './features/orders/OrderAdminDetailPage';
import OrderPrintPage from './features/orders/OrderPrintPage';
import PaymentPage from './features/payments/PaymentPage';
import PaymentAdminPage from './features/payments/PaymentAdminPage';
import PaymentAdminDetailPage from './features/payments/PaymentAdminDetailPage';
import RefundAdminPage from './features/refunds/RefundAdminPage';
import RefundOrderPage from './features/refunds/RefundOrderPage';
import NotificationsPage from './features/notifications/NotificationsPage';
import OperationsPage from './features/operations/OperationsPage';
import AftercarePage from './features/aftercare/AftercarePage';
import ArticlesPage from './features/content/ArticlesPage';
import ArticleDetailPage from './features/content/ArticleDetailPage';
import ContentAdminPage from './features/content/ContentAdminPage';
import WishlistPage from './features/engagement/WishlistPage';
import ReviewsPage from './features/engagement/ReviewsPage';
import ReviewAdminPage from './features/engagement/ReviewAdminPage';
import DashboardAdminPage from './features/analytics/DashboardAdminPage';
import AdminOverviewPage from './features/analytics/AdminOverviewPage';
import ChatWidget from './features/ai/ChatWidget';
import { CartToastProvider } from './components/CartToast';

function PrivatePage({ session, children }) {
  const location = useLocation();
  return session.authenticated ? children : <section className="access-state panel"><Icon name="shield" size={40} /><h1>Đăng nhập để tiếp tục</h1><p>Giỏ hàng khách vẫn được giữ lại và sẽ gộp vào tài khoản khi đăng nhập.</p><Link to="/login" state={{ returnTo: location.pathname + location.search }} className="button">Đăng nhập</Link></section>;
}
function StaffPage({ isStaff, children }) {
  const location = useLocation();
  return isStaff ? children : <section className="access-state panel"><Icon name="shield" size={40} /><h1>Khu vực dành cho nhân viên</h1><p>Bạn cần tài khoản nhân viên hoặc quản trị viên để sử dụng khu vực này.</p><Link to="/login" state={{ returnTo: location.pathname + location.search }} className="button">Đăng nhập tài khoản khác</Link></section>;
}
function AdminPage({ isAdmin, children }) {
  return isAdmin ? children : <section className="access-state panel"><Icon name="shield" size={40} /><h1>Chỉ ADMIN được quản lý tài khoản</h1><p>Nhân viên không có quyền khóa hoặc mở khóa tài khoản.</p><Link to="/admin/dashboard" className="button">Về bảng điều khiển</Link></section>;
}
function StorefrontPage({ isAdmin, children }) {
  return isAdmin ? <Navigate to="/admin" replace /> : children;
}

export default function App() {
  const [api] = useState(() => createApiClient());
  const [session, setSession] = useState(null);
  const [error, setError] = useState(null);
  const [loginMergeError, setLoginMergeError] = useState(null);
  const [busy, setBusy] = useState(false);
  const [revision, setRevision] = useState(0);
  const googleReturnHandled = useRef(false);
  const location = useLocation();
  const navigate = useNavigate();
  useEffect(() => {
    if (location.state?.loginMergeError) setLoginMergeError(location.state.loginMergeError);
  }, [location.key, location.state]);
  useEffect(() => {
    let active = true;
    setError(null);
    api.request('/session').then(value => { if (active) setSession(value); }).catch(value => { if (active) setError(value); });
    return () => { active = false; };
  }, [api, revision]);
  useEffect(() => {
    if (new URLSearchParams(location.search).get('oauth') !== 'success' || !session || googleReturnHandled.current) return;
    googleReturnHandled.current = true;
    if (!session.authenticated) {
      try { window.sessionStorage.removeItem('commerceGoogleReturnTo'); } catch { /* Storage can be unavailable in private browsing. */ }
      navigate('/login?oauth=failed', { replace: true });
      return;
    }
    try { window.sessionStorage.removeItem('commerceGoogleReturnTo'); } catch { /* Storage can be unavailable in private browsing. */ }
    api.mergeCart().catch(setError).finally(() => navigate(session.user?.roles?.includes('ADMIN') ? '/admin' : '/sale', { replace: true }));
  }, [api, location.search, navigate, session]);
  useEffect(() => {
    if (location.hash && session) document.getElementById(location.hash.slice(1))?.scrollIntoView?.();
  }, [location.pathname, location.hash, session]);
  useEffect(() => { document.title = `${location.pathname === '/' ? 'Trang chủ' : location.pathname === '/sale' ? ({ 'phong-khach': 'Phòng khách', 'phong-an': 'Phòng ăn', 'phong-ngu': 'Phòng ngủ', 'phong-lam-viec': 'Phòng làm việc' }[new URLSearchParams(location.search).get('room')] || 'Sale & sản phẩm') : location.pathname === '/admin/catalog' ? 'Quản lý catalog' : location.pathname.startsWith('/collections/') ? 'Bộ sưu tập' : location.pathname.startsWith('/categories/') ? 'Danh mục' : location.pathname.startsWith('/products/') ? 'Chi tiết sản phẩm' : location.pathname.startsWith('/articles') ? 'Bài viết' : location.pathname === '/forgot-password' ? 'Quên mật khẩu' : location.pathname === '/reset-password' ? 'Đặt lại mật khẩu' : location.pathname === '/account/password' ? 'Đổi mật khẩu' : location.pathname === '/account' ? 'Tài khoản' : location.pathname === '/wishlist' ? 'Yêu thích' : location.pathname === '/reviews' ? 'Đánh giá' : location.pathname === '/admin/users' ? 'Quản lý tài khoản' : location.pathname === '/admin' ? 'Tổng quan quản trị' : location.pathname === '/admin/dashboard' ? 'Thống kê' : location.pathname === '/admin/content' ? 'Quản lý nội dung' : location.pathname === '/admin/reviews' ? 'Kiểm duyệt đánh giá' : /^\/(?:admin\/)?orders\/\d+\/print$/.test(location.pathname) ? 'Phiếu đơn hàng' : location.pathname === '/notifications' ? 'Thông báo' : location.pathname === '/admin/operations' ? 'Vận hành hệ thống' : /^\/admin\/orders\/\d+\/aftercare$/.test(location.pathname) ? 'Hậu mãi đơn hàng' : /^\/orders\/\d+\/returns$/.test(location.pathname) ? 'Trả hàng' : (location.pathname.startsWith('/admin/refunds') || /^\/admin\/orders\/\d+\/refunds$/.test(location.pathname)) ? 'Quản lý hoàn tiền' : location.pathname.startsWith('/admin/payments') ? 'Quản lý thanh toán' : location.pathname.startsWith('/admin/orders') ? 'Quản lý đơn hàng' : location.pathname.startsWith('/admin/inventory/shipments') ? 'Theo dõi vận đơn' : location.pathname.startsWith('/admin/inventory/dispatch') ? 'Xuất kho giao hàng' : location.pathname.startsWith('/admin/inventory/operations') ? 'Điều chỉnh và chuyển kho' : location.pathname.startsWith('/admin/inventory/receipts') ? 'Nhập kho' : location.pathname.startsWith('/admin/coupons') ? 'Quản lý ưu đãi' : location.pathname === '/register' ? 'Đăng ký' : location.pathname === '/login' ? 'Đăng nhập' : location.pathname === '/checkout' ? 'Đặt hàng' : /^\/orders\/\d+\/payments$/.test(location.pathname) ? 'Thanh toán đơn' : location.pathname.startsWith('/orders') ? 'Đơn hàng' : 'Giỏ hàng'} · Nếp Nhà`; }, [location.pathname, location.search]);
  const isAdmin = session?.user?.roles?.includes('ADMIN');
  const isStaff = session?.user?.roles?.some(role => role === 'STAFF' || role === 'ADMIN');
  async function logout() {
    setBusy(true); setError(null);
    try { setSession(await api.logout()); navigate('/'); setRevision(value => value + 1); }
    catch (value) { setError(value); }
    finally { setBusy(false); }
  }
  async function retryLoginCartMerge() {
    try { await api.mergeCart(); setLoginMergeError(null); }
    catch (value) { setLoginMergeError(value?.message || 'Không thể gộp giỏ hàng lúc này.'); }
  }
  return <SessionContext.Provider value={{ api, session, setSession, isStaff, isAdmin }}><CartToastProvider>
    <a className="skip-link" href="#main">Đến nội dung chính</a>
    <StoreHeader session={session} isStaff={isStaff} isAdmin={isAdmin} busy={busy} onLogout={logout} />
    <main id="main" className={location.pathname === '/' ? 'page-shell home-shell' : 'page-shell'} tabIndex="-1">
      <ErrorNotice error={error} onRetry={() => setRevision(value => value + 1)} />
      {location.pathname === '/sale' && loginMergeError && <section className="notice warning" role="status"><p>Đã đăng nhập thành công, nhưng giỏ khách chưa gộp được.</p><ErrorNotice error={{ message: loginMergeError }} /><button className="button" disabled={busy} onClick={retryLoginCartMerge}>Thử gộp lại</button></section>}
      {!session ? !error && <Loading text="Đang kết nối cửa hàng…" /> : <Routes>
        <Route path="/sale" element={<SalePage />} />
        <Route path="/categories/:categorySlug" element={<StorefrontPage isAdmin={isAdmin}><SalePage /></StorefrontPage>} />
        <Route path="/collections/:collectionSlug" element={<StorefrontPage isAdmin={isAdmin}><SalePage /></StorefrontPage>} />
        <Route path="/admin/catalog" element={<StaffPage isStaff={isStaff}><CatalogAdminPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/products/:slug" element={<StorefrontPage isAdmin={isAdmin}><ProductDetailPage /></StorefrontPage>} />
        <Route path="/cart" element={<StorefrontPage isAdmin={isAdmin}><CartPage key={`${session.user?.id ?? 'guest'}-${revision}`} /></StorefrontPage>} />
        <Route path="/login" element={<LoginPage />} />
        <Route path="/forgot-password" element={<ForgotPasswordPage />} />
        <Route path="/reset-password" element={<PasswordResetPage />} />
        <Route path="/register" element={<StorefrontPage isAdmin={isAdmin}><RegisterPage /></StorefrontPage>} />
        <Route path="/account" element={<StorefrontPage isAdmin={isAdmin}><PrivatePage session={session}><AccountPage key={session.user?.id ?? 'guest'} /></PrivatePage></StorefrontPage>} />
        <Route path="/account/password" element={<PrivatePage session={session}><AccountPasswordPage /></PrivatePage>} />
        <Route path="/checkout" element={<StorefrontPage isAdmin={isAdmin}><PrivatePage session={session}><CheckoutPage key={session.user?.id ?? 'guest'} /></PrivatePage></StorefrontPage>} />
        <Route path="/orders" element={<StorefrontPage isAdmin={isAdmin}><PrivatePage session={session}><OrdersPage key={session.user?.id ?? 'guest'} /></PrivatePage></StorefrontPage>} />
        <Route path="/orders/:id" element={<StorefrontPage isAdmin={isAdmin}><PrivatePage session={session}><OrderDetailPage key={session.user?.id ?? 'guest'} /></PrivatePage></StorefrontPage>} />
        <Route path="/orders/:id/print" element={<StorefrontPage isAdmin={isAdmin}><PrivatePage session={session}><OrderPrintPage key={session.user?.id ?? 'guest'} /></PrivatePage></StorefrontPage>} />
        <Route path="/orders/:id/payments" element={<StorefrontPage isAdmin={isAdmin}><PrivatePage session={session}><PaymentPage key={`${session.user?.id ?? 'guest'}-${location.pathname}`} /></PrivatePage></StorefrontPage>} />
        <Route path="/notifications" element={<StorefrontPage isAdmin={isAdmin}><PrivatePage session={session}><NotificationsPage key={`${session.user?.id ?? 'guest'}-${location.pathname}`} /></PrivatePage></StorefrontPage>} />
        <Route path="/admin" element={<StaffPage isStaff={isStaff}><AdminOverviewPage /></StaffPage>} />
        <Route path="/admin/users" element={<StaffPage isStaff={isStaff}><AdminPage isAdmin={isAdmin}><UserAdminPage key={session.user?.id ?? 'guest'} /></AdminPage></StaffPage>} />
        <Route path="/admin/operations" element={<StaffPage isStaff={isStaff}><OperationsPage key={`${session.user?.id ?? 'guest'}-${location.pathname}`} /></StaffPage>} />
        <Route path="/orders/:id/returns" element={<StorefrontPage isAdmin={isAdmin}><PrivatePage session={session}><AftercarePage key={`${session.user?.id ?? 'guest'}-${location.pathname}`} /></PrivatePage></StorefrontPage>} />
        <Route path="/admin/orders/:id/aftercare" element={<StaffPage isStaff={isStaff}><AftercarePage staff key={`${session.user?.id ?? 'guest'}-${location.pathname}`} /></StaffPage>} />
        <Route path="/admin/coupons" element={<StaffPage isStaff={isStaff}><CouponAdminPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/admin/orders" element={<StaffPage isStaff={isStaff}><OrderAdminPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/admin/orders/:id" element={<StaffPage isStaff={isStaff}><OrderAdminDetailPage key={`${session.user?.id ?? 'guest'}-${location.pathname}`} /></StaffPage>} />
        <Route path="/admin/orders/:id/print" element={<StaffPage isStaff={isStaff}><OrderPrintPage staff key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/admin/refunds" element={<StaffPage isStaff={isStaff}><RefundAdminPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/admin/refunds/:id" element={<StaffPage isStaff={isStaff}><RefundOrderPage selected key={`${session.user?.id ?? 'guest'}-${location.pathname}`} /></StaffPage>} />
        <Route path="/admin/orders/:id/refunds" element={<StaffPage isStaff={isStaff}><RefundOrderPage key={`${session.user?.id ?? 'guest'}-${location.pathname}`} /></StaffPage>} />
        <Route path="/admin/payments" element={<StaffPage isStaff={isStaff}><PaymentAdminPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/admin/payments/:id" element={<StaffPage isStaff={isStaff}><PaymentAdminDetailPage key={`${session.user?.id ?? 'guest'}-${location.pathname}`} /></StaffPage>} />
        <Route path="/admin/inventory/receipts" element={<StaffPage isStaff={isStaff}><InventoryReceiptPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/admin/inventory/operations" element={<StaffPage isStaff={isStaff}><StockOperationsPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/admin/inventory/dispatch" element={<StaffPage isStaff={isStaff}><OrderDispatchPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/admin/inventory/shipments" element={<StaffPage isStaff={isStaff}><ShipmentLifecyclePage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/articles" element={<StorefrontPage isAdmin={isAdmin}><ArticlesPage /></StorefrontPage>} />
        <Route path="/articles/:slug" element={<StorefrontPage isAdmin={isAdmin}><ArticleDetailPage /></StorefrontPage>} />
        <Route path="/wishlist" element={<StorefrontPage isAdmin={isAdmin}><PrivatePage session={session}><WishlistPage key={session.user?.id ?? 'guest'} /></PrivatePage></StorefrontPage>} />
        <Route path="/reviews" element={<StorefrontPage isAdmin={isAdmin}><PrivatePage session={session}><ReviewsPage key={session.user?.id ?? 'guest'} /></PrivatePage></StorefrontPage>} />
        <Route path="/admin/content" element={<StaffPage isStaff={isStaff}><ContentAdminPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/admin/reviews" element={<StaffPage isStaff={isStaff}><ReviewAdminPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/admin/dashboard" element={<StaffPage isStaff={isStaff}><DashboardAdminPage key={session.user?.id ?? 'guest'} /></StaffPage>} />
        <Route path="/" element={<StorefrontPage isAdmin={isAdmin}><HomePage /></StorefrontPage>} />
        <Route path="*" element={isAdmin ? <Navigate to="/admin" replace /> : <section className="access-state panel"><h1>Chưa tìm thấy trang này</h1><Link to="/" className="button">Về trang chủ</Link></section>} />
      </Routes>}
    </main>
    {session && !isAdmin && !location.pathname.startsWith('/admin') && <ChatWidget />}
    {!isAdmin && <SiteFooter />}
  </CartToastProvider></SessionContext.Provider>;
}
