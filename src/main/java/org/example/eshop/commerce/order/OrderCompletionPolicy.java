package org.example.eshop.commerce.order;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.OrderEvidenceRepository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only completion guidance from persisted payment and fulfillment evidence.
 * Lifecycle callers must hold the order root lock; this method joins that same
 * transaction. Every payment/fulfillment writer must acquire and recheck the root
 * before changing evidence. Detail requests may show guidance without the lock,
 * so a transition must always evaluate again while holding it.
 */
@Service
@Transactional(readOnly=true)
public class OrderCompletionPolicy {
    private final OrderEvidenceRepository evidence;
    public OrderCompletionPolicy(OrderEvidenceRepository evidence) {this.evidence=evidence;}

    public record Evaluation(boolean eligible,List<String> reasons) {
        public Evaluation {reasons=List.copyOf(reasons);}
    }

    public Evaluation evaluate(long orderId) {
        Header header=evidence.findHeader(orderId).orElseThrow(()->CommerceException.notFound("Không tìm thấy đơn hàng."));
        var lines=evidence.findLines(orderId);
        BigDecimal netCollected=evidence.netCollected(orderId);
        var shipments=evidence.findShipments(orderId);
        var allocations=evidence.findAllocations(orderId);
        var reservations=evidence.findReservations(orderId);
        var movements=evidence.findShipmentMovements(orderId);

        var reasons=new ArrayList<String>();
        if(lines.isEmpty())reasons.add("Đơn hàng chưa có sản phẩm.");
        if(header.grandTotal().signum()>0 && netCollected.compareTo(header.grandTotal())<0) {
            reasons.add("Thanh toán thành công sau khi trừ hoàn tiền chưa đủ tổng giá trị đơn hàng.");
        }
        if(shipments.isEmpty())reasons.add("Đơn hàng chưa có vận đơn giao hàng chưa hủy.");
        Map<Long,Shipment> byShipment=new LinkedHashMap<>();
        for(var shipment:shipments) {
            byShipment.put(shipment.id(),shipment);
            if(!shipment.delivered())reasons.add("Vận đơn #"+shipment.id()+" chưa được giao thành công hoặc thiếu thời điểm giao hàng.");
        }
        var byLine=new LinkedHashMap<Long,Line>();
        lines.forEach(line -> byLine.put(line.id(),line));
        var delivered=new LinkedHashMap<Long,BigDecimal>();
        var assemblyShipments=new HashSet<Long>();
        for(var allocation:allocations) {
            Shipment shipment=byShipment.get(allocation.shipmentId());
            if(shipment==null || !shipment.delivered())continue;
            delivered.merge(allocation.lineId(),BigDecimal.valueOf(allocation.quantity()),BigDecimal::add);
            Line line=byLine.get(allocation.lineId());
            if(line!=null && line.assemblyRequired())assemblyShipments.add(shipment.id());
        }
        for(var line:lines) {
            BigDecimal expected=BigDecimal.valueOf(line.quantity());
            String item=" sản phẩm "+line.sku()+" (dòng #"+line.id()+")";
            BigDecimal received=delivered.getOrDefault(line.id(),BigDecimal.ZERO);
            if(received.compareTo(expected)!=0)reasons.add("Số lượng giao của"+item+" là "+received.toPlainString()+", cần "+line.quantity()+".");
            ReservationEvidence hold=reservations.getOrDefault(line.id(),new ReservationEvidence(BigDecimal.ZERO,BigDecimal.ZERO));
            if(hold.fulfilled().compareTo(expected)!=0)reasons.add("Số lượng xuất kho của"+item+" là "+hold.fulfilled().toPlainString()+", cần "+line.quantity()+".");
            if(hold.remaining().signum()!=0)reasons.add("Sản phẩm "+line.sku()+" (dòng #"+line.id()+") vẫn còn "+hold.remaining().toPlainString()+" sản phẩm giữ kho chưa xử lý.");
            BigDecimal movement=movements.getOrDefault(line.id(),BigDecimal.ZERO);
            if(movement.compareTo(expected.negate())!=0)reasons.add("Biến động xuất kho của"+item+" là "+movement.toPlainString()+", cần "+expected.negate().toPlainString()+".");
        }
        if(header.assemblyRequested()) {
            for(var shipment:shipments) {
                if(assemblyShipments.contains(shipment.id()) && !shipment.installed()) {
                    reasons.add("Vận đơn #"+shipment.id()+" chưa hoàn tất lắp đặt theo yêu cầu.");
                }
            }
        }
        return new Evaluation(reasons.isEmpty(),reasons);
    }

}
