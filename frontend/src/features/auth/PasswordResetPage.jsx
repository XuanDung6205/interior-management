import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { ErrorNotice, Icon } from '../../components/ui';
import { useCommerce } from '../../lib/session';

export default function PasswordResetPage() {
  const { api } = useCommerce();
  const [searchParams] = useSearchParams();
  const token = searchParams.get('token') || '';
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [completed, setCompleted] = useState(false);

  async function submit(event) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setBusy(true);
    setError(null);
    try {
      await api.request('/session/password/reset', {
        method: 'POST',
        body: {
          token,
          newPassword: String(form.get('newPassword') || ''),
          confirmPassword: String(form.get('confirmPassword') || ''),
        },
      });
      setCompleted(true);
    } catch (value) {
      setError(value);
    } finally {
      setBusy(false);
    }
  }

  return <section className="login-layout">
    <div className="login-story">
      <span className="eyebrow">BẢO MẬT TÀI KHOẢN</span>
      <h1>Mật khẩu mới,<br />bắt đầu an tâm.</h1>
      <p>Liên kết chỉ dùng một lần và có thời hạn để bảo vệ tài khoản của bạn.</p>
      <div className="line-art" aria-hidden="true"><div className="art-window" /><div className="art-lamp" /><div className="art-sofa" /><div className="art-floor" /></div>
    </div>
    <div className="login-panel panel">
      <span className="eyebrow">NẾP NHÀ / KHÔI PHỤC TÀI KHOẢN</span>
      <h2>Đặt mật khẩu mới</h2>
      {!token ? <div className="notice warning" role="alert">Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn.</div>
        : completed ? <div className="notice success" role="status">Mật khẩu đã được đặt lại. Hãy đăng nhập bằng mật khẩu mới.</div>
          : <form onSubmit={submit} className="stack-form">
            <ErrorNotice error={error} />
            <label htmlFor="reset-new-password">Mật khẩu mới</label>
            <input id="reset-new-password" name="newPassword" type="password" autoComplete="new-password"
              required minLength={8} maxLength={72} disabled={busy} aria-invalid={!!error?.fieldErrors?.newPassword} />
            {error?.fieldErrors?.newPassword && <span className="field-error">{error.fieldErrors.newPassword}</span>}
            <label htmlFor="reset-confirm-password">Nhập lại mật khẩu mới</label>
            <input id="reset-confirm-password" name="confirmPassword" type="password" autoComplete="new-password"
              required minLength={8} maxLength={72} disabled={busy} aria-invalid={!!error?.fieldErrors?.confirmPassword} />
            {error?.fieldErrors?.confirmPassword && <span className="field-error">{error.fieldErrors.confirmPassword}</span>}
            <button className="button full" disabled={busy}>
              {busy ? 'Đang cập nhật…' : 'Đặt lại mật khẩu'}<Icon name="arrow" />
            </button>
          </form>}
      <Link className="back-link" to="/login">← Trở về đăng nhập</Link>
    </div>
  </section>;
}
