import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import VectorOperationsPanel from './features/operations/VectorOperationsPanel';

const status = (overrides = {}) => ({ enabled: true, configured: true, model: 'gemini-embedding-001', dimensions: 768, batchSize: 5, intervalSeconds: 60, indexedProducts: 2, outbox: { pending: 3, retry: 1, sent: 2, dead: 0, leased: 0 }, deadEvents: [], ...overrides });
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe('vector operations', () => {
  it('does not call the server before staff requests status and blocks unconfigured work', async () => {
    const api = { request: vi.fn().mockResolvedValue(status({ enabled: false, configured: false })) };
    const user = userEvent.setup(); render(<VectorOperationsPanel api={api} />);
    expect(api.request).not.toHaveBeenCalled();
    await user.click(screen.getByRole('button', { name: 'Xem trạng thái vector' }));
    await screen.findByText(/Chưa bật dịch vụ vector/);
    expect(screen.getByRole('button', { name: 'Lập chỉ mục lại toàn bộ sản phẩm' })).toBeDisabled();
    expect(screen.queryByRole('button', { name: /Xếp 25 sản phẩm/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Chạy một lượt reindex' })).not.toBeInTheDocument();
  });
  it('forces a full catalog reindex across every page and bounded batch', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    let pages = 0, runs = 0, snapshots = 0;
    const api = { request: vi.fn(async (path, options) => {
      if (path.endsWith('/reindex')) {
        pages++;
        if (pages === 1) return { queued: 100, skipped: 0, nextAfterId: 100, hasMore: true };
        return { queued: 4, skipped: 0, nextAfterId: 106, hasMore: false };
      }
      if (path.endsWith('/run')) {
        runs++;
        return { scanned: runs === 1 ? 5 : 1, indexed: runs === 1 ? 5 : 1, deleted: 0, retried: 0, failed: 0 };
      }
      snapshots++;
      return status({ outbox: { pending: snapshots === 2 ? 1 : 0, retry: 0, sent: 106, dead: 0, leased: 0 } });
    }) };
    const user = userEvent.setup(); render(<VectorOperationsPanel api={api} />);
    await user.click(screen.getByRole('button', { name: 'Xem trạng thái vector' }));
    await user.click(await screen.findByRole('button', { name: 'Lập chỉ mục lại toàn bộ sản phẩm' }));
    await screen.findByText('Đã lưu vector: 6.');
    expect(api.request).toHaveBeenCalledWith('/admin/operations/vector/reindex', {
      method: 'POST', body: { afterId: 0, limit: 100, force: true },
    });
    expect(api.request).toHaveBeenCalledWith('/admin/operations/vector/reindex', {
      method: 'POST', body: { afterId: 100, limit: 100, force: true },
    });
    expect(api.request).toHaveBeenCalledWith('/admin/operations/vector/run', { method: 'POST', body: {} });
    expect(runs).toBe(2);
    expect(window.confirm).toHaveBeenCalled();
  });
  it('does not enqueue anything when full reindex is cancelled', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(false);
    const api = { request: vi.fn().mockResolvedValue(status()) };
    const user = userEvent.setup(); render(<VectorOperationsPanel api={api} />);
    await user.click(screen.getByRole('button', { name: 'Xem trạng thái vector' }));
    await user.click(await screen.findByRole('button', { name: 'Lập chỉ mục lại toàn bộ sản phẩm' }));
    expect(api.request).toHaveBeenCalledTimes(1);
    expect(api.request).toHaveBeenCalledWith('/admin/operations/vector');
  });
  it('requires a reason for DEAD retry and releases the form after definitive validation', async () => {
    let rejected = false;
    const snapshot = status({ deadEvents: [{ id: 8, productId: 41, attempts: 8, lastError: 'EMBEDDING_UNAVAILABLE', updatedAt: '2026-11-26T10:00:00Z' }] });
    const api = { request: vi.fn(async (path, options) => {
      if (path.endsWith('/events/8/retry')) { if (!rejected) { rejected = true; throw { status: 400, message: 'Cần ghi rõ lý do' }; } return snapshot; }
      return snapshot;
    }) };
    const user = userEvent.setup(); render(<VectorOperationsPanel api={api} />);
    await user.click(screen.getByRole('button', { name: 'Xem trạng thái vector' }));
    const reason = await screen.findByLabelText('Lý do xếp lại tác vụ vector #8');
    expect(screen.getByRole('button', { name: 'Xếp lại tác vụ vector #8' })).toBeDisabled();
    await user.type(reason, 'Đã khôi phục kết nối AI');
    await user.click(screen.getByRole('button', { name: 'Xếp lại tác vụ vector #8' }));
    await screen.findByRole('alert'); await waitFor(() => expect(reason).toBeEnabled());
    await user.clear(reason); await user.type(reason, 'Đã kiểm tra cấu hình');
    await user.click(screen.getByRole('button', { name: 'Xếp lại tác vụ vector #8' }));
    await waitFor(() => expect(api.request).toHaveBeenCalledWith('/admin/operations/vector/events/8/retry', { method: 'POST', body: { reason: 'Đã kiểm tra cấu hình' } }));
  });
});
