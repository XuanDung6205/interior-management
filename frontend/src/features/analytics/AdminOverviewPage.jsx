import { Link } from 'react-router-dom';
import { Icon } from '../../components/ui';
import { useCommerce } from '../../lib/session';

// [path, icon, title, description]; groups keep related tools together on the admin home.
const groups = [
  { title: 'Bán hàng', icon: 'orders', items: [
    ['/admin/dashboard', 'ticket', 'Thống kê', 'Theo dõi doanh thu, đơn hàng, sản phẩm và tồn kho thấp.'],
    ['/admin/orders', 'orders', 'Quản lý đơn hàng', 'Tra cứu đơn, cập nhật trạng thái và xử lý hậu mãi.'],
    ['/admin/payments', 'shield', 'Khoản thu', 'Đối soát các khoản thanh toán của khách hàng.'],
    ['/admin/refunds', 'returns', 'Hoàn tiền', 'Theo dõi và xử lý các yêu cầu hoàn tiền.'],
    ['/admin/coupons', 'ticket', 'Ưu đãi', 'Tạo, cập nhật và kiểm soát mã ưu đãi.'],
  ] },
  { title: 'Kho & giao hàng', icon: 'truck', items: [
    ['/admin/inventory/receipts', 'box', 'Nhập kho', 'Ghi nhận hàng hóa nhập vào kho.'],
    ['/admin/inventory/operations', 'wardrobe', 'Điều chuyển', 'Điều chỉnh hoặc chuyển tồn giữa các kho.'],
    ['/admin/inventory/dispatch', 'truck', 'Xuất kho', 'Xử lý xuất kho cho các đơn cần giao.'],
    ['/admin/inventory/shipments', 'map-pin', 'Vận đơn', 'Theo dõi giao hàng và cập nhật kết quả.'],
  ] },
  { title: 'Sản phẩm & nội dung', icon: 'sofa', items: [
    ['/admin/catalog', 'sofa', 'Sản phẩm & catalog', 'Quản lý sản phẩm, SKU, ảnh và phân loại.'],
    ['/admin/content', 'leaf', 'Nội dung', 'Quản lý banner và bài viết trên cửa hàng.'],
    ['/admin/reviews', 'heart', 'Duyệt đánh giá', 'Kiểm duyệt đánh giá sản phẩm của khách hàng.'],
  ] },
  { title: 'Hệ thống', icon: 'tools', items: [
    ['/admin/operations', 'tools', 'Vận hành', 'Theo dõi và xử lý tác vụ vận hành hệ thống.'],
  ] },
];

export default function AdminOverviewPage() {
  const { isAdmin } = useCommerce();
  const visibleGroups = groups.map(group => group.title === 'Hệ thống' && isAdmin
    ? { ...group, items: [...group.items, ['/admin/users', 'user', 'Quản lý tài khoản', 'Tìm kiếm, phân quyền và khóa/mở tài khoản.']] }
    : group);

  return <>
    <div className="breadcrumb"><span>Quản trị</span><span>/</span><span>Tổng quan</span></div>
    <div className="page-heading">
      <div>
        <span className="eyebrow">KHÔNG GIAN QUẢN TRỊ</span>
        <h1>Tổng quan quản trị<span className="heading-dot">.</span></h1>
        <p>Chọn một chức năng quản lý để bắt đầu công việc.</p>
      </div>
    </div>
    <nav className="admin-overview" aria-label="Các chức năng quản trị">
      {visibleGroups.map(group => <section className="admin-overview-group" key={group.title} aria-label={group.title}>
        <h2 className="admin-overview-group-title"><Icon name={group.icon} size={18} />{group.title}</h2>
        <div className="admin-overview-grid">
          {group.items.map(([path, icon, title, description]) => <Link className="panel admin-overview-card" key={path} to={path}>
            <span className="admin-overview-icon" aria-hidden="true"><Icon name={icon} size={22} /></span>
            <span className="admin-overview-card-title">{title}<Icon name="arrow" size={18} /></span>
            <span className="muted">{description}</span>
          </Link>)}
        </div>
      </section>)}
    </nav>
  </>;
}
