import { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useCommerce } from '../../lib/session';
import { ErrorNotice, Icon } from '../../components/ui';

/** Google's "G" mark in its brand colours, as Google's sign-in guidelines require on the button. */
function GoogleLogo() {
  return <svg className="google-logo" viewBox="0 0 48 48" width="20" height="20" aria-hidden="true" focusable="false">
    <path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z" />
    <path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z" />
    <path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z" />
    <path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z" />
  </svg>;
}

export default function LoginPage() {
  const { api, session, setSession } = useCommerce();
  const [error, setError] = useState(null);
  const [mergeError, setMergeError] = useState(null);
  const [busy, setBusy] = useState(false);
  const [mergeDestination, setMergeDestination] = useState(null);
  const [showPassword, setShowPassword] = useState(false);
  const [googleEnabled, setGoogleEnabled] = useState(false);
  const oauthHandled = useRef(false);
  const navigate = useNavigate();
  const location = useLocation();
  const requested = location.state?.returnTo;
  const registeredUsername = location.state?.registeredUsername;
  const allowedReturnTo = value => typeof value === 'string' && /^\/(?:account(?:\/password)?|wishlist|reviews|products\/[a-z0-9-]+|checkout|notifications|orders(?:\/\d+(?:\/(?:payments|returns|print))?)?|admin(?:\/(?:(?:orders(?:\/\d+(?:\/(?:refunds|aftercare|print))?)?|payments(?:\/\d+)?|refunds(?:\/\d+)?)|catalog|dashboard|content|reviews|users|operations|coupons|inventory\/(?:receipts|operations|dispatch|shipments)))?)(?:\?.*)?$/.test(value);
  const hasReturnTo = allowedReturnTo(requested);
  const returnTo = hasReturnTo ? requested : '/sale';
  const oauthResult = new URLSearchParams(location.search).get('oauth');
  useEffect(() => { api.request('/session/providers').then(providers => setGoogleEnabled(!!providers.google)).catch(() => setGoogleEnabled(false)); }, [api]);
  async function merge(destination) {
    try { await api.mergeCart(); navigate(destination, { replace: true }); }
    catch (value) { setMergeError(value); }
  }
  async function submit(event) {
    event.preventDefault(); setBusy(true); setError(null); setMergeError(null);
    const form = new FormData(event.currentTarget);
    try {
      const authenticated = await api.login(form.get('username').trim(), form.get('password'));
      setSession(authenticated);
      const roles = authenticated.user?.roles || [];
      const hasStaffAccess = roles.includes('ADMIN') || roles.includes('STAFF');
      const destination = roles.includes('ADMIN') ? '/admin' : returnTo.startsWith('/admin')
        ? !hasStaffAccess ? '/sale' : returnTo === '/admin/users' && !roles.includes('ADMIN') ? '/admin' : returnTo
        : returnTo;
      setMergeDestination(destination);
      try { await api.mergeCart(); }
      catch (value) {
        if (hasReturnTo) { setMergeError(value); return; }
        navigate('/sale', { replace: true, state: { loginMergeError: value?.message || 'Không thể gộp giỏ hàng lúc này.' } });
        return;
      }
      navigate(destination, { replace: true });
      return;
    }
    catch (value) {
      if (value?.code === 'INVALID_CREDENTIALS') value.message = 'Tên đăng nhập hoặc mật khẩu không đúng.';
      setError(value);
    }
    finally { setBusy(false); }
  }
  useEffect(() => {
    if (!oauthResult || oauthHandled.current) return;
    if (oauthResult === 'success') {
      if (!session?.authenticated) return;
      oauthHandled.current = true;
      try {
        window.sessionStorage.removeItem('commerceGoogleReturnTo');
      } catch { /* Private browsing may disable sessionStorage. */ }
      (async () => {
        let mergeFailure;
        try { await api.mergeCart(); } catch (value) { mergeFailure = value?.message || 'Không thể gộp giỏ hàng lúc này.'; }
        navigate(session.user?.roles?.includes('ADMIN') ? '/admin' : '/sale', { replace: true, state: mergeFailure ? { loginMergeError: mergeFailure } : null });
      })();
      return;
    }
    oauthHandled.current = true;
    try { window.sessionStorage.removeItem('commerceGoogleReturnTo'); } catch { /* Ignore unavailable storage. */ }
    const message = oauthResult === 'account-conflict'
      ? 'Tài khoản cửa hàng đã dùng email này. Hãy đăng nhập bằng mật khẩu; Google chưa được liên kết với tài khoản đó.'
      : oauthResult === 'unavailable'
        ? 'Tài khoản cửa hàng hiện không thể đăng nhập. Vui lòng liên hệ quản trị viên.'
        : 'Không thể đăng nhập bằng Google. Vui lòng thử lại.';
    setError({ message });
    navigate('/login', { replace: true });
  }, [api, oauthResult, session, returnTo, navigate]);
  return <section className="login-layout">
    <div className="login-story"><span className="eyebrow">CHÀO MỪNG VỀ NHÀ</span><h1>Một tài khoản.<br />Cả tổ ấm của bạn.</h1><p>Giữ những lựa chọn yêu thích trong giỏ và tiếp tục hoàn thiện không gian sống theo cách của riêng mình.</p><div className="line-art" aria-hidden="true"><div className="art-window" /><div className="art-lamp" /><div className="art-sofa" /><div className="art-floor" /></div><div className="story-note"><Icon name="leaf" /><span>Không gian đẹp bắt đầu từ những điều giản dị.</span></div></div>
    <div className="login-panel panel"><span className="eyebrow">NẾP NHÀ / TÀI KHOẢN</span><h2>Đăng nhập</h2><p className="muted">Tiếp tục với tài khoản cửa hàng của bạn.</p>
      {registeredUsername && <div className="notice" role="status">Tài khoản đã được tạo. Đăng nhập để tiếp tục.</div>}
      {mergeError ? <><div className="notice">Đã đăng nhập thành công. Giỏ khách chưa gộp được; các sản phẩm vẫn được giữ lại.</div><ErrorNotice error={mergeError} /><button className="button full" disabled={busy} onClick={async () => { setBusy(true); await merge(mergeDestination || returnTo); setBusy(false); }}>Thử gộp lại</button><Link to="/cart" className="text-button block-link">Xem giỏ tài khoản để điều chỉnh</Link></> : session.authenticated ? <div className="notice">Bạn đang đăng nhập với tài khoản <strong>{session.user.username}</strong>. Có thể nhập tài khoản khác bên dưới.</div> : null}
      {!mergeError && <>
        <form onSubmit={submit} className="stack-form"><ErrorNotice error={error} /><label htmlFor="username">Tên đăng nhập</label><input id="username" name="username" autoComplete="username" defaultValue={registeredUsername || ''} required disabled={busy} aria-invalid={!!error?.fieldErrors?.username} aria-describedby={error?.fieldErrors?.username ? 'username-error' : undefined} />{error?.fieldErrors?.username && <span className="field-error" id="username-error">{error.fieldErrors.username}</span>}<label htmlFor="password">Mật khẩu</label><div className="password-field"><input id="password" name="password" type={showPassword ? 'text' : 'password'} autoComplete="current-password" required disabled={busy} /><button type="button" className="text-button" aria-label={showPassword ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'} onClick={() => setShowPassword(value => !value)}><Icon name={showPassword ? 'eye-off' : 'eye'} size={20} /></button></div><p className="form-hint"><Link to="/forgot-password">Quên mật khẩu?</Link></p><button className="button full" disabled={busy}>{busy ? 'Đang đăng nhập và gộp giỏ…' : 'Đăng nhập'}<Icon name="arrow" /></button></form>
        <div className="login-divider"><span>hoặc</span></div>
        <button type="button" className="google-login-button" disabled={busy || !googleEnabled} title={!googleEnabled ? 'Google Login chưa được cấu hình trên máy chủ.' : undefined} onClick={() => { try { window.sessionStorage.setItem('commerceGoogleReturnTo', returnTo); } catch { /* Continue without a saved redirect. */ } window.location.assign('/oauth2/authorization/google'); }}><GoogleLogo />Đăng nhập bằng Google</button>
        {!googleEnabled && <p className="form-hint">Đăng nhập Google chưa được bật. Quản trị viên cần cấu hình GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET và GOOGLE_OAUTH_ENABLED=true.</p>}
        <p className="form-hint"><Icon name="shield" />Giỏ khách được tự động gộp sau khi đăng nhập.</p>
      </>}
      {!session.authenticated && <p className="form-hint">Chưa có tài khoản? <Link to="/register" state={{ returnTo: location.state?.returnTo }}>Đăng ký ngay</Link></p>}
      <Link className="back-link" to="/">← Về trang chủ</Link>
    </div>
  </section>;
}
