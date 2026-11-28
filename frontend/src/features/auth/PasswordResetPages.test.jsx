import { afterEach, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { SessionContext } from '../../lib/session';
import ForgotPasswordPage from './ForgotPasswordPage';
import PasswordResetPage from './PasswordResetPage';

afterEach(() => vi.restoreAllMocks());

function mount(page, path, request = vi.fn(async () => undefined)) {
  const session = { authenticated: false, user: null };
  render(
    <MemoryRouter initialEntries={[path]}>
      <SessionContext.Provider value={{ api: { request }, session, setSession: vi.fn() }}>
        {page}
      </SessionContext.Provider>
    </MemoryRouter>,
  );
  return { request, user: userEvent.setup() };
}

it('submits the token and matching new password from the email link', async () => {
  const { request, user } = mount(<PasswordResetPage />, '/reset-password?token=single-use-token');
  await user.type(screen.getByLabelText('Mật khẩu mới'), 'new-secret-123');
  await user.type(screen.getByLabelText('Nhập lại mật khẩu mới'), 'new-secret-123');
  await user.click(screen.getByRole('button', { name: 'Đặt lại mật khẩu' }));

  expect(await screen.findByRole('status')).toHaveTextContent('Mật khẩu đã được đặt lại.');
  expect(request).toHaveBeenCalledWith('/session/password/reset', {
    method: 'POST',
    body: {
      token: 'single-use-token',
      newPassword: 'new-secret-123',
      confirmPassword: 'new-secret-123',
    },
  });
});

it('does not show a password form when the reset link has no token', () => {
  mount(<PasswordResetPage />, '/reset-password');
  expect(screen.getByRole('alert')).toHaveTextContent('Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn.');
  expect(screen.queryByLabelText('Mật khẩu mới')).not.toBeInTheDocument();
});

it('shows a neutral result for a forgot-password request', async () => {
  const { user } = mount(<ForgotPasswordPage />, '/forgot-password');
  await user.type(screen.getByLabelText('Email'), 'customer@example.invalid');
  await user.click(screen.getByRole('button', { name: 'Gửi liên kết đặt lại mật khẩu' }));

  expect(await screen.findByRole('status')).toHaveTextContent('Nếu email có tài khoản đang hoạt động');
});
