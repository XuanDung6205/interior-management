import { useState } from 'react';
import { Link } from 'react-router-dom';
import { ErrorNotice, Icon } from '../../components/ui';
import { useCommerce } from '../../lib/session';

const genericMessage = 'Nếu email có tài khoản đang hoạt động, hướng dẫn đặt lại mật khẩu sẽ được gửi đến hộp thư.';

export default function ForgotPasswordPage() {
  const { api } = useCommerce();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [submitted, setSubmitted] = useState(false);

  async function submit(event) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setBusy(true);
    setError(null);
    setSubmitted(false);
    try {
      await api.request('/session/password/forgot', {
        method: 'POST',
        body: { email: String(form.get('email') || '').trim() },
      });
      setSubmitted(true);
    } catch (value) {
      setError(value);
    } finally {
      setBusy(false);
    }
  }

  return <section className="login-layout">
    <div className="login-story">
      <span className="eyebrow">BẢO MẬT TÀI KHOẢN</span>
      <h1>Lấy lại quyền<br />truy cập an toàn.</h1>
      <p>Chúng tôi sẽ gửi liên kết đặt mật khẩu mới đến email đã đăng ký.</p>
      <div className="line-art" aria-hidden="true"><div className="art-window" /><div className="art-lamp" /><div className="art-sofa" /><div className="art-floor" /></div>
    </div>
    <div className="login-panel panel">
      <span className="eyebrow">NẾP NHÀ / KHÔI PHỤC TÀI KHOẢN</span>
      <h2>Quên mật khẩu</h2>
      <p className="muted">Nhập email bạn đã dùng khi đăng ký.</p>
      <form onSubmit={submit} className="stack-form">
        <ErrorNotice error={error} />
        {submitted && <div className="notice success" role="status">{genericMessage}</div>}
        <label htmlFor="forgot-email">Email</label>
        <input id="forgot-email" name="email" type="email" autoComplete="email" required maxLength={254} disabled={busy} />
        <button className="button full" disabled={busy}>
          {busy ? 'Đang gửi yêu cầu…' : 'Gửi liên kết đặt lại mật khẩu'}<Icon name="arrow" />
        </button>
      </form>
      <Link className="back-link" to="/login">← Trở về đăng nhập</Link>
    </div>
  </section>;
}
