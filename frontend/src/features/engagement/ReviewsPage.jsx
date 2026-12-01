import { useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { ErrorNotice, Loading, ProductImage } from '../../components/ui';
import { formatDate } from '../../lib/format';
import { useCommerce } from '../../lib/session';
import { engagementApi } from './engagementApi';

const STATUS_LABELS = {
  PENDING: 'Chờ duyệt',
  APPROVED: 'Đã hiển thị',
  REJECTED: 'Từ chối',
  HIDDEN: 'Đã ẩn',
};

const MAX_REVIEW_IMAGES = 5;
const MAX_IMAGE_BYTES = 5 * 1024 * 1024;
const ALLOWED_IMAGE_TYPES = new Set(['image/jpeg', 'image/png', 'image/webp', 'image/gif']);

// Trang đánh giá sản phẩm của khách: liệt kê sản phẩm đã giao chưa đánh giá và các đánh giá đã gửi (route /reviews)
export default function ReviewsPage() {
  const { api } = useCommerce();
  const client = useMemo(() => engagementApi(api), [api]);
  const [eligible, setEligible] = useState(null);
  const [mine, setMine] = useState(null);
  const [selected, setSelected] = useState(null);
  const [rating, setRating] = useState('5');
  const [title, setTitle] = useState('');
  const [content, setContent] = useState('');
  const [pickedImages, setPickedImages] = useState([]); // [{ id, file, previewUrl }]
  const fileInputRef = useRef(null);
  const pickedRef = useRef([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [fields, setFields] = useState({});
  const [notice, setNotice] = useState('');
  const [revision, setRevision] = useState(0);

  pickedRef.current = pickedImages;

  useEffect(() => () => {
    pickedRef.current.forEach(item => URL.revokeObjectURL(item.previewUrl));
  }, []);

  function clearPickedImages() {
    pickedRef.current.forEach(item => URL.revokeObjectURL(item.previewUrl));
    setPickedImages([]);
    if (fileInputRef.current) fileInputRef.current.value = '';
  }

  function closeEditor() {
    clearPickedImages();
    setSelected(null);
    setFields({});
  }

  function handleFileChange(event) {
    const incoming = Array.from(event.target.files || []);
    event.target.value = '';
    if (!incoming.length) return;

    const next = [...pickedImages];
    let imageError = '';
    for (const file of incoming) {
      if (next.length >= MAX_REVIEW_IMAGES) {
        imageError = `Tối đa ${MAX_REVIEW_IMAGES} ảnh cho mỗi đánh giá.`;
        break;
      }
      if (!ALLOWED_IMAGE_TYPES.has(file.type)) {
        imageError = 'Chỉ hỗ trợ ảnh định dạng JPG, PNG, WEBP hoặc GIF.';
        continue;
      }
      if (file.size > MAX_IMAGE_BYTES) {
        imageError = 'Mỗi ảnh tối đa 5 MB.';
        continue;
      }
      next.push({
        id: `${file.name}-${file.size}-${file.lastModified}-${Math.random().toString(36).slice(2, 8)}`,
        file,
        previewUrl: URL.createObjectURL(file),
      });
    }
    setPickedImages(next);
    setFields(cur => ({ ...cur, imageUrls: imageError || undefined }));
  }

  function removePickedImage(id) {
    setPickedImages(cur => {
      const target = cur.find(item => item.id === id);
      if (target) URL.revokeObjectURL(target.previewUrl);
      return cur.filter(item => item.id !== id);
    });
    setFields(cur => ({ ...cur, imageUrls: undefined }));
  }

  useEffect(() => {
    const controller = new AbortController();
    setError(null);
    Promise.all([
      client.eligibleReviews(controller.signal),
      client.myReviews(controller.signal),
    ]).then(([e, m]) => {
      setEligible(e);
      setMine(m);
    }).catch(err => {
      if (err.name !== 'AbortError') setError(err);
    });
    return () => controller.abort();
  }, [client, revision]);

  async function submitReview(event) {
    event.preventDefault();
    if (!selected || busy) return;
    setBusy(true);
    setError(null);
    setFields({});
    setNotice('');
    try {
      let imageUrls = [];
      if (pickedImages.length > 0) {
        const uploaded = await client.uploadReviewImages(pickedImages.map(item => item.file));
        imageUrls = uploaded?.urls || [];
      }
      await client.createReview({
        orderItemId: selected.orderItemId,
        rating: Number(rating),
        title,
        content,
        imageUrls,
      });
      clearPickedImages();
      setSelected(null);
      setRating('5');
      setTitle('');
      setContent('');
      setNotice('Cảm ơn bạn đã gửi đánh giá. Cửa hàng sẽ duyệt và hiển thị sớm.');
      setRevision(v => v + 1);
    } catch (err) {
      setError(err);
      setFields(err.fieldErrors || {});
    } finally {
      setBusy(false);
    }
  }

  return <>
    <div className="breadcrumb"><Link to="/orders">Đơn hàng</Link><span>/</span><span>Đánh giá của tôi</span></div>
    <div className="page-heading">
      <div>
        <span className="eyebrow">CHIA SẺ TRẢI NGHIỆM</span>
        <h1>Đánh giá sản phẩm<span className="heading-dot">.</span></h1>
        <p>Chỉ những sản phẩm từ đơn đã giao thành công mới được gửi đánh giá xác thực.</p>
      </div>
    </div>

    <ErrorNotice error={error} onRetry={() => setRevision(v => v + 1)} />
    {notice && <div className="notice success" role="status">{notice}</div>}

    {selected && (
      <section className="panel coupon-editor">
        <div className="panel-heading">
          <h2>Đánh giá: {selected.productName} ({selected.variantName})</h2>
          <button className="text-button" onClick={closeEditor}>Đóng</button>
        </div>
        <form onSubmit={submitReview} className="commerce-form-pad">
          <div className="form-grid">
            <div className="form-field">
              <label htmlFor="rev-rating">Số sao</label>
              <select id="rev-rating" value={rating} onChange={e => setRating(e.target.value)} disabled={busy}>
                <option value="5">5 sao — Rất hài lòng</option>
                <option value="4">4 sao — Hài lòng</option>
                <option value="3">3 sao — Bình thường</option>
                <option value="2">2 sao — Chưa ưng ý</option>
                <option value="1">1 sao — Không hài lòng</option>
              </select>
              {fields.rating && <span className="field-error">{fields.rating}</span>}
            </div>
            <div className="form-field">
              <label htmlFor="rev-title">Tiêu đề ngắn</label>
              <input id="rev-title" value={title} onChange={e => setTitle(e.target.value)} disabled={busy} placeholder="VD: Gỗ chắc chắn, màu rất ấm" />
            </div>
            <div className="form-field wide">
              <label htmlFor="rev-content">Cảm nhận của bạn</label>
              <textarea id="rev-content" rows={4} required value={content} onChange={e => setContent(e.target.value)} disabled={busy} />
              {fields.content && <span className="field-error">{fields.content}</span>}
            </div>
            <div className="form-field wide">
              <label htmlFor="rev-images">Ảnh thực tế từ máy (tối đa {MAX_REVIEW_IMAGES} ảnh, mỗi ảnh ≤ 5 MB)</label>
              <div className="review-upload-box">
                <input
                  ref={fileInputRef}
                  id="rev-images"
                  className="review-upload-input"
                  type="file"
                  accept="image/jpeg,image/png,image/webp,image/gif"
                  multiple
                  onChange={handleFileChange}
                  disabled={busy || pickedImages.length >= MAX_REVIEW_IMAGES}
                />
                <button
                  type="button"
                  className="button secondary"
                  onClick={() => fileInputRef.current?.click()}
                  disabled={busy || pickedImages.length >= MAX_REVIEW_IMAGES}
                >
                  {pickedImages.length >= MAX_REVIEW_IMAGES ? `Đã đủ ${MAX_REVIEW_IMAGES} ảnh` : 'Chọn ảnh từ máy'}
                </button>
                <span className="muted small">
                  {pickedImages.length > 0
                    ? `Đã chọn ${pickedImages.length}/${MAX_REVIEW_IMAGES} ảnh (JPG, PNG, WEBP, GIF)`
                    : `Chưa chọn ảnh nào · Tối đa ${MAX_REVIEW_IMAGES} ảnh (JPG, PNG, WEBP, GIF)`}
                </span>
              </div>
              {pickedImages.length > 0 && (
                <div className="review-upload-previews">
                  {pickedImages.map(item => (
                    <div className="review-upload-thumb" key={item.id}>
                      <img src={item.previewUrl} alt={item.file.name} />
                      <button
                        type="button"
                        className="review-upload-remove"
                        aria-label={`Bỏ ảnh ${item.file.name}`}
                        onClick={() => removePickedImage(item.id)}
                        disabled={busy}
                      >
                        ×
                      </button>
                    </div>
                  ))}
                </div>
              )}
              {fields.imageUrls && <span className="field-error">{fields.imageUrls}</span>}
            </div>
          </div>
          <div className="editor-actions">
            <button type="button" className="button secondary" onClick={closeEditor} disabled={busy}>Hủy</button>
            <button className="button" disabled={busy}>{busy ? 'Đang gửi…' : 'Gửi đánh giá'}</button>
          </div>
        </form>
      </section>
    )}

    {(!eligible || !mine) && !error ? <Loading text="Đang tải danh sách đánh giá…" /> : (
      <div className="aftercare-stack">
        <section className="panel">
          <div className="panel-heading">
            <h2>Chờ bạn đánh giá <span className="count-badge">{eligible?.length ?? 0}</span></h2>
          </div>
          <div className="order-section-body">
            {eligible?.length ? eligible.map(item => (
              <div className="payment-record" key={item.orderItemId}>
                <div className="commerce-inline-item">
                  <div className="commerce-thumb"><ProductImage src={item.imageUrl} name={item.productName} /></div>
                  <div>
                    <strong>{item.productName}</strong>
                    <p className="muted small">{item.variantName} · Đơn {item.orderNumber}</p>
                  </div>
                </div>
                <button className="button secondary" onClick={() => setSelected(item)}>Viết đánh giá</button>
              </div>
            )) : <p className="muted">Hiện chưa có sản phẩm nào chờ đánh giá.</p>}
          </div>
        </section>

        <section className="panel">
          <div className="panel-heading">
            <h2>Đánh giá đã gửi <span className="count-badge">{mine?.length ?? 0}</span></h2>
          </div>
          <div className="order-section-body">
            {mine?.length ? mine.map(rev => (
              <article className="commerce-review-card" key={rev.id}>
                <div className="payment-record">
                  <div>
                    <strong>{rev.productName} · {'★'.repeat(rev.rating)}{'☆'.repeat(5 - rev.rating)}</strong>
                    {rev.title && <p><strong>{rev.title}</strong></p>}
                  </div>
                  <span className={`status-pill ${rev.status === 'APPROVED' ? 'active' : 'inactive'}`}>
                    <span />{STATUS_LABELS[rev.status] || rev.status}
                  </span>
                </div>
                <p>{rev.content}</p>
                {rev.images?.length > 0 && (
                  <div className="commerce-review-photos">
                    {rev.images.map(img => (
                      <img key={img.id} src={img.url} alt={img.altText || `Ảnh đánh giá ${rev.productName}`} loading="lazy" />
                    ))}
                  </div>
                )}
                <p className="muted small">Gửi lúc {formatDate(rev.createdAt)}</p>
                {rev.staffReply && (
                  <div className="notice">
                    <strong>Phản hồi từ Nếp Nhà ({rev.repliedByName || 'Cửa hàng'}):</strong>
                    <p>{rev.staffReply}</p>
                  </div>
                )}
              </article>
            )) : <p className="muted">Bạn chưa gửi đánh giá nào.</p>}
          </div>
        </section>
      </div>
    )}
  </>;
}
