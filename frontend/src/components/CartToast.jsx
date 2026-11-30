import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { Icon, ProductImage } from './ui';

const CartToastContext = createContext(() => {});
const SHOW_MS = 4500;

/** Call with { name, variant, quantity, imageUrl } after the server confirmed the item was added. */
export function useCartToast() { return useContext(CartToastContext); }

/** One floating "added to cart" message at a time; a new add replaces the previous one. */
export function CartToastProvider({ children }) {
  const [item, setItem] = useState(null);
  const timer = useRef(null);
  const close = useCallback(() => { clearTimeout(timer.current); setItem(null); }, []);
  const show = useCallback(value => {
    clearTimeout(timer.current);
    setItem({ ...value, key: Date.now() });
    timer.current = setTimeout(() => setItem(null), SHOW_MS);
  }, []);
  useEffect(() => () => clearTimeout(timer.current), []);
  return <CartToastContext.Provider value={show}>
    {children}
    {item && <div className="cart-toast" role="status" aria-label="Đã thêm vào giỏ hàng" key={item.key}
      onMouseEnter={() => clearTimeout(timer.current)} onMouseLeave={() => { timer.current = setTimeout(() => setItem(null), SHOW_MS); }}>
      <div className="cart-toast-head"><span className="cart-toast-check"><Icon name="check" size={16} /></span><strong>Đã thêm vào giỏ hàng</strong>
        <button type="button" className="cart-toast-close" onClick={close} aria-label="Đóng thông báo"><Icon name="close" size={16} /></button></div>
      <div className="cart-toast-body">
        <ProductImage thumbnail src={item.imageUrl} name={item.name} />
        <div className="cart-toast-text"><span className="cart-toast-name">{item.name}</span>{(item.variant || item.quantity) && <small>{[item.variant, item.quantity ? `× ${item.quantity}` : null].filter(Boolean).join(' · ')}</small>}</div>
      </div>
      <Link className="button full cart-toast-link" to="/cart" onClick={close}>Xem giỏ hàng</Link>
    </div>}
  </CartToastContext.Provider>;
}
