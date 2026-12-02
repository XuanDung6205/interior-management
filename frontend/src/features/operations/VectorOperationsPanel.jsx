import { useRef, useState } from 'react';
import { ErrorNotice } from '../../components/ui';
import { formatDate } from '../../lib/format';

const PREFIX = '/admin/operations/vector';
const errorLabels = { EMBEDDING_UNAVAILABLE: 'Chưa kết nối được dịch vụ embedding.', EMBEDDING_INVALID: 'Dịch vụ trả dữ liệu vector chưa hợp lệ.', CATALOG_CHANGED: 'Sản phẩm đã đổi; cần lập chỉ mục lại.', LEASE_EXPIRED: 'Tác vụ bị gián đoạn và có thể chạy lại.' };

export default function VectorOperationsPanel({ api }) {
  const [data, setData] = useState(null), [error, setError] = useState(null), [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false), [reasons, setReasons] = useState({}), [syncProgress, setSyncProgress] = useState('');
  const lock = useRef(false);
  const ready = data?.enabled === true && data?.configured === true;
  async function perform(action = 'status', eventId) {
    if (lock.current || action !== 'status' && !ready) return;
    const reason = reasons[eventId]?.trim();
    if (action === 'retry' && (!reason || reason.length > 1000)) return;
    lock.current = true; setBusy(true); setError(null);
    try {
      if (action === 'status') setData(await api.request(PREFIX));
      else {
        const path = `/events/${encodeURIComponent(eventId)}/retry`;
        const response = await api.request(PREFIX + path, { method: 'POST', body: { reason } });
        setResult({ action, ...response });
        if (action === 'retry') setReasons(value => ({ ...value, [eventId]: '' }));
        setData(action === 'retry' && response.outbox ? response : await api.request(PREFIX));
      }
    } catch (failure) { setError(failure); }
    finally { lock.current = false; setBusy(false); }
  }
  async function syncAll() {
    if (lock.current || !ready || !window.confirm('Tạo lại embedding cho toàn bộ sản phẩm trong database? Việc này gọi dịch vụ Gemini và có thể phát sinh quota hoặc chi phí.')) return;
    lock.current = true; setBusy(true); setError(null); setResult(null);
    let failure = null, afterId = 0, queued = 0, skipped = 0, indexed = 0, retried = 0, failed = 0;
    try {
      setSyncProgress('Đang quét catalog và xếp công việc vector…');
      while (true) {
        const page = await api.request(PREFIX + '/reindex', { method: 'POST', body: { afterId, limit: 100, force: true } });
        if (!Number.isSafeInteger(page.nextAfterId) || page.nextAfterId < afterId || typeof page.hasMore !== 'boolean' || page.hasMore && page.nextAfterId === afterId) {
          throw new Error('Phản hồi phân trang vector không hợp lệ. Công việc đã xếp vẫn được giữ trong hàng đợi.');
        }
        queued += Number(page.queued) || 0;
        skipped += Number(page.skipped) || 0;
        afterId = page.nextAfterId;
        setSyncProgress(`Đã duyệt đến sản phẩm #${afterId}; đang xếp tác vụ đồng bộ…`);
        if (!page.hasMore) break;
      }

      while (true) {
        const batch = await api.request(PREFIX + '/run', { method: 'POST', body: {} });
        indexed += Number(batch.indexed) || 0;
        retried += Number(batch.retried) || 0;
        failed += Number(batch.failed) || 0;
        const snapshot = await api.request(PREFIX);
        setData(snapshot);
        const open = ['pending', 'retry', 'leased'].reduce((total, key) => total + (Number(snapshot.outbox?.[key]) || 0), 0);
        setSyncProgress(`Đã lập chỉ mục ${indexed} · còn ${open} tác vụ đang chờ.`);
        if (open === 0 || batch.scanned === 0 || batch.failed > 0 || batch.retried > 0 || Number(batch.indexed) === 0) {
          setResult({ action: 'sync', queued, skipped, indexed, retried, failed, open });
          break;
        }
      }
    } catch (caught) {
      failure = caught;
    } finally {
      try { setData(await api.request(PREFIX)); }
      catch (refreshFailure) { if (!failure) failure = refreshFailure; }
      lock.current = false;
      setBusy(false);
      setSyncProgress('');
    }
    if (failure) setError(failure);
  }
  return <section className="panel order-section-body" aria-labelledby="vector-operations-title">
    <div className="panel-heading"><h2 id="vector-operations-title">Vector catalog và reindex</h2><button className="button secondary" disabled={busy} onClick={() => perform()}>{busy ? 'Đang xử lý vector…' : 'Xem trạng thái vector'}</button></div>
    <p>Lập chỉ mục mọi sản phẩm để hỗ trợ tìm kiếm theo ý nghĩa; sản phẩm nháp/ngừng bán và danh mục ẩn không xuất hiện trong kết quả. Giá, trạng thái bán và tồn kho vẫn được lấy từ database hiện hành.</p>
    <ErrorNotice error={error} />
    {data && <>
      {!data.enabled ? <p className="notice warning">Chưa bật dịch vụ vector. Các chức năng catalog và đặt hàng vẫn sử dụng dữ liệu hiện hành.</p> : !data.configured ? <p className="notice warning">Dịch vụ vector chưa có khóa AI. Nhờ quản trị viên cấu hình trên máy chủ trước khi chạy.</p> : <p className="notice">Dịch vụ vector đã sẵn sàng. Mỗi lượt xử lý tối đa {data.batchSize} tác vụ.</p>}
      <p className="muted small">Mô hình: {data.model} · {data.dimensions} chiều · Chu kỳ {data.intervalSeconds} giây.</p>
      <dl className="operations-metrics">{[['Sản phẩm đã lập chỉ mục', data.indexedProducts], ['Chờ xử lý', data.outbox?.pending], ['Chờ thử lại', data.outbox?.retry], ['Đã xử lý', data.outbox?.sent], ['Cần xử lý', data.outbox?.dead], ['Đang chạy', data.outbox?.leased]].map(([name, value]) => <div key={name}><dt>{name}</dt><dd>{value ?? '—'}</dd></div>)}</dl>
      <p>Nút đồng bộ sẽ duyệt hết sản phẩm theo trang và chạy các batch liên tiếp. Tác vụ còn chờ thử lại được giữ trong hàng đợi để worker tự tiếp tục.</p>
      <div className="actions"><button className="button primary" disabled={busy || !ready} onClick={syncAll}>{busy && syncProgress ? 'Đang đồng bộ vector…' : 'Lập chỉ mục lại toàn bộ sản phẩm'}</button></div>
      {syncProgress && <p className="notice" role="status" aria-live="polite">{syncProgress}</p>}
      {(data.deadEvents || []).map(item => <form key={item.id} className="receipt-review" onSubmit={event => { event.preventDefault(); perform('retry', item.id); }}>
        <h3>Tác vụ vector #{item.id} · Sản phẩm #{item.productId}</h3>
        <p>{item.attempts} lần thử · {errorLabels[item.lastError] || 'Tác vụ chưa hoàn tất; cần kiểm tra rồi xếp lại.'}{item.updatedAt ? ` · ${formatDate(item.updatedAt)}` : ''}</p>
        <label htmlFor={`vector-retry-${item.id}`}>Lý do xếp lại tác vụ vector #{item.id}</label><textarea id={`vector-retry-${item.id}`} required maxLength={1000} disabled={busy} value={reasons[item.id] || ''} onChange={event => setReasons(value => ({ ...value, [item.id]: event.target.value }))} />
        <button className="button secondary" disabled={busy || !ready || !reasons[item.id]?.trim()}>Xếp lại tác vụ vector #{item.id}</button>
      </form>)}
    </>}
    {result && <div className="notice" role="status" aria-atomic="true">{result.action === 'sync' ? <><p>Đã xếp tác vụ: {result.queued} · Không cần tạo mới: {result.skipped}.</p><p>Đã lưu vector: {result.indexed}.</p>{result.open > 0 ? <p>Còn {result.open} tác vụ đang chờ hoặc thử lại; worker sẽ tiếp tục tự động.</p> : <p>Đã xử lý hết hàng đợi hiện tại.</p>}{(result.retried > 0 || result.failed > 0) && <p>Thử lại: {result.retried} · Lỗi: {result.failed}. Kiểm tra trạng thái và tác vụ cần xử lý.</p>}</> : <p>Đã nhận yêu cầu xếp lại tác vụ. Tải trạng thái để theo dõi kết quả.</p>}</div>}
  </section>;
}
