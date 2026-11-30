import { formatMoney } from '../../lib/format';

/** "2029-12-31T23:59:59" -> "31/12/2029", without shifting the date through the browser time zone. */
function day(value) {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(value || '');
  return match ? `${match[3]}/${match[2]}/${match[1]}` : '';
}

export function couponBenefit(offer) {
  const cap = offer.maxDiscountAmount ? ` (tối đa ${formatMoney(offer.maxDiscountAmount)})` : '';
  return offer.discountType === 'PERCENT' ? `Giảm ${Number(offer.discountValue)}%${cap}` : `Giảm ${formatMoney(offer.discountValue)}`;
}

/**
 * Codes the customer can still use. Only a shortcut for filling the field: the server prices the chosen code again
 * when previewing and placing the order.
 */
export default function CouponPicker({ offers, subtotal, selected, disabled, onPick }) {
  if (!offers?.length) return null;
  const merchandise = Number(subtotal || 0);
  return <div className="coupon-picker" role="group" aria-label="Mã ưu đãi đang có">
    <p className="coupon-picker-title">Mã ưu đãi đang có</p>
    <ul>{offers.map(offer => {
      const missing = Number(offer.minimumOrderAmount || 0) - merchandise;
      const chosen = selected?.trim().toUpperCase() === offer.code;
      const conditions = [Number(offer.minimumOrderAmount) > 0 ? `Đơn từ ${formatMoney(offer.minimumOrderAmount)}` : 'Mọi đơn hàng', day(offer.endsAt) && `HSD ${day(offer.endsAt)}`].filter(Boolean).join(' · ');
      return <li key={offer.code} className={`coupon-offer ${chosen ? 'chosen' : ''} ${missing > 0 ? 'locked' : ''}`}>
        <span className="coupon-offer-code">{offer.code}</span>
        <span className="coupon-offer-text"><strong>{couponBenefit(offer)}</strong><small>{conditions}</small>{missing > 0 && <small className="coupon-offer-missing">Mua thêm {formatMoney(missing.toFixed(2))} để dùng mã này</small>}</span>
        {chosen
          ? <button type="button" className="text-button" disabled={disabled} onClick={() => onPick('')} aria-label={`Bỏ chọn mã ${offer.code}`}>Bỏ chọn</button>
          : <button type="button" className="button secondary coupon-offer-use" disabled={disabled || missing > 0} onClick={() => onPick(offer.code)} aria-label={`Dùng mã ${offer.code}`}>Dùng</button>}
      </li>;
    })}</ul>
  </div>;
}
