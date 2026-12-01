import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { MemoryRouter } from 'react-router-dom';
import App from './App';
import { guest, emptyCart } from './test/fixtures';

afterEach(() => { vi.unstubAllGlobals(); sessionStorage.clear(); });
function mount(google) {
  vi.stubGlobal('fetch', vi.fn(async url => {
    const value = url === '/api/session' ? guest
      : url === '/api/session/providers' ? { google }
      : url === '/api/csrf' ? { token: 'csrf', headerName: 'X-CSRF-TOKEN' }
      : url === '/api/cart' ? emptyCart : {};
    return new Response(JSON.stringify(value), { status: 200, headers: { 'Content-Type': 'application/json' } });
  }));
  return render(<MemoryRouter initialEntries={['/login']}><App /></MemoryRouter>);
}

it('places the Google button with its colour logo below the password sign-in button', async () => {
  mount(true);
  const google = await screen.findByRole('button', { name: 'Đăng nhập bằng Google' });
  await waitFor(() => expect(google).toBeEnabled());
  const submit = screen.getByRole('button', { name: 'Đăng nhập' });
  expect(submit.compareDocumentPosition(google) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  expect(screen.getByText('hoặc')).toBeInTheDocument();
  const colours = [...google.querySelectorAll('svg path')].map(path => path.getAttribute('fill'));
  expect(colours).toEqual(['#EA4335', '#4285F4', '#FBBC05', '#34A853']);
  expect(google.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');
});
