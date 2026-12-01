package org.example.eshop.commerce.aftercare;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.CheckoutQuoteService;
import org.example.eshop.commerce.order.OrderAdminAccess;
import org.example.eshop.commerce.order.OrderStore;
import org.example.eshop.commerce.port.OrderAuditPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AftercareWorkflowService {
    public record WarrantyRequest(Long orderItemId, Integer quantity, String issueDescription,
                                  String contactName, String contactPhone, String serviceAddress) {}
    public record WarrantyAction(String action, Long assigneeId, String scheduledAt, String note) {}
    public record TicketAction(String action, Long assigneeId, Long warehouseId,
                               String carrier, String trackingNumber, String note, Boolean acknowledged) {}

    private final OrderStore store;
    private final OrderAdminAccess access;
    private final CheckoutQuoteService actors;
    private final OrderAuditPort audit;
    private final Clock clock;

    public AftercareWorkflowService(OrderStore store, OrderAdminAccess access,
            CheckoutQuoteService actors, OrderAuditPort audit, Clock clock) {
        this.store=store; this.access=access; this.actors=actors; this.audit=audit; this.clock=clock;
    }

    public List<Map<String,Object>> warranties(long orderId, boolean staff) {
        var rows=store.rows("""
                SELECT wc.id,wc.case_number AS caseNumber,wc.order_item_id AS orderItemId,
                  oi.product_name AS productName,oi.sku,wc.quantity,wc.issue_description AS issueDescription,
                  wc.contact_name AS contactName,wc.contact_phone AS contactPhone,
                  wc.service_address AS serviceAddress,wc.status,wc.assigned_to AS assigneeId,
                  u.full_name AS assigneeName,wc.scheduled_at AS scheduledAt,
                  wc.resolution_note AS resolutionNote,wc.requested_at AS requestedAt,
                  wc.resolved_at AS resolvedAt
                FROM warranty_requests wc JOIN order_items oi ON oi.id=wc.order_item_id
                LEFT JOIN users u ON u.id=wc.assigned_to WHERE wc.order_id=? ORDER BY wc.id DESC
                """, orderId);
        if(!staff) rows.forEach(row -> row.remove("assigneeId"));
        return rows;
    }

    public List<Map<String,Object>> tickets(long orderId, boolean staff) {
        var rows=store.rows("""
                SELECT t.id,t.return_item_id AS returnItemId,rr.id AS returnId,
                  rr.return_number AS returnNumber,t.resolution,t.quantity,oi.sku,
                  oi.product_name AS productName,t.status,t.assigned_to AS assigneeId,
                  u.full_name AS assigneeName,t.warehouse_id AS warehouseId,
                  t.carrier,t.tracking_number AS trackingNumber,t.service_note AS serviceNote,
                  t.dispatched_at AS dispatchedAt,t.completed_at AS completedAt
                FROM return_service_tickets t JOIN return_items ri ON ri.id=t.return_item_id
                JOIN return_requests rr ON rr.id=ri.return_request_id
                JOIN order_items oi ON oi.id=ri.order_item_id
                LEFT JOIN users u ON u.id=t.assigned_to
                WHERE rr.order_id=? ORDER BY t.id DESC
                """, orderId);
        if(!staff) rows.forEach(row -> { row.remove("assigneeId"); row.remove("warehouseId"); row.remove("serviceNote"); });
        return rows;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public long requestWarranty(long orderId, WarrantyRequest body, String key) {
        long actor=actors.actorId();
        store.owned(orderId, actor, false);
        if(body==null || body.orderItemId()==null || body.orderItemId()<=0 || body.quantity()==null || body.quantity()<=0)
            throw invalid("Sản phẩm hoặc số lượng bảo hành không hợp lệ.");
        String issue=text(body.issueDescription(),1000,true), name=text(body.contactName(),150,true),
                phone=text(body.contactPhone(),30,true), address=text(body.serviceAddress(),1000,false);
        if(key==null || !key.matches("[A-Za-z0-9_-]{8,64}"))throw invalid("Idempotency-Key không hợp lệ.");
        String number="WR-"+actors.hash(List.of(actor,key)).substring(0,32);
        access.lock(orderId,actor);
        store.owned(orderId,actor,false);
        var previous=store.rows("SELECT id,order_id AS orderId,order_item_id AS itemId,quantity,issue_description AS issue,contact_name AS name,contact_phone AS phone,service_address AS address FROM warranty_requests WHERE case_number=?",number);
        if(!previous.isEmpty()) {
            var row=previous.get(0);
            if(num(row,"orderId")!=orderId || num(row,"itemId")!=body.orderItemId() || num(row,"quantity")!=body.quantity()
                    || !issue.equals(row.get("issue")) || !name.equals(row.get("name"))
                    || !phone.equals(row.get("phone")) || !address.equals(row.get("address")))
                throw CommerceException.conflict("IDEMPOTENCY_CONFLICT","Mã yêu cầu bảo hành đã dùng với nội dung khác.");
            return orderId;
        }
        var lines=store.rows("SELECT id,quantity,warranty_months AS months FROM order_items WHERE id=? AND order_id=?",body.orderItemId(),orderId);
        if(lines.isEmpty())throw invalid("Sản phẩm không thuộc đơn hàng.");
        var line=lines.get(0);
        if(num(line,"months")<=0)throw CommerceException.conflict("WARRANTY_UNAVAILABLE","Sản phẩm không có thời hạn bảo hành.");
        var eligibleSince=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC).minusMonths(num(line,"months"));
        var delivered=store.rows("""
                SELECT COALESCE(SUM(si.quantity),0) AS quantity,
                  COALESCE(SUM(CASE WHEN s.delivered_at>=? THEN si.quantity ELSE 0 END),0) AS eligibleQuantity
                FROM shipment_items si JOIN shipments s ON s.id=si.shipment_id
                WHERE si.order_item_id=? AND s.order_id=? AND s.status='DELIVERED' AND s.delivered_at IS NOT NULL
                """,eligibleSince,body.orderItemId(),orderId).get(0);
        if(body.quantity()>num(delivered,"quantity")
                || body.quantity()>num(line,"quantity"))
            throw CommerceException.conflict("WARRANTY_NOT_DELIVERED","Chỉ có thể bảo hành số lượng đã giao.");
        if(body.quantity()>num(delivered,"eligibleQuantity"))
            throw CommerceException.conflict("WARRANTY_EXPIRED","Sản phẩm đã hết thời hạn bảo hành.");
        int active=store.jdbc().queryForObject("SELECT COALESCE(SUM(quantity),0) FROM warranty_requests WHERE order_item_id=? AND status IN ('REQUESTED','APPROVED','IN_PROGRESS')",Integer.class,body.orderItemId());
        if((long)active+body.quantity()>num(delivered,"eligibleQuantity"))
            throw CommerceException.conflict("WARRANTY_QUANTITY_EXCEEDED","Số lượng bảo hành đang xử lý vượt phần đã giao.");
        var now=now();
        long id=store.insert("""
                INSERT INTO warranty_requests(case_number,order_id,order_item_id,requested_by,quantity,
                  issue_description,contact_name,contact_phone,service_address,status,requested_at,updated_at)
                VALUES(?,?,?,?,?,?,?,?,?,'REQUESTED',?,?)
                """,number,orderId,body.orderItemId(),actor,body.quantity(),issue,name,phone,address,now,now);
        audit.append(actor,orderId,"WARRANTY_REQUESTED",Map.of(),Map.of("warrantyId",id,"status","REQUESTED"));
        return orderId;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public long updateWarranty(long id, WarrantyAction body) {
        long actor=access.requireStaff();
        if(body==null || body.action()==null || !Set.of("APPROVE","REJECT","START","COMPLETE").contains(body.action()))throw invalid("Thao tác bảo hành không hợp lệ.");
        var hints=store.jdbc().queryForList("SELECT order_id FROM warranty_requests WHERE id=?",Long.class,id);
        if(hints.isEmpty())throw CommerceException.notFound("Không tìm thấy phiếu bảo hành.");
        long orderId=hints.get(0);access.lock(orderId,actor);
        var row=store.rows("SELECT status,assigned_to AS assigneeId FROM warranty_requests WHERE id=? AND order_id=? FOR UPDATE",id,orderId).get(0);
        String current=(String)row.get("status"), action=body.action();
        String next=switch(action){case "APPROVE"->"APPROVED";case "REJECT"->"REJECTED";case "START"->"IN_PROGRESS";default->"COMPLETED";};
        String requiredStatus=switch(action){case "APPROVE","REJECT"->"REQUESTED";case "START"->"APPROVED";default->"IN_PROGRESS";};
        if(!requiredStatus.equals(current))throw CommerceException.conflict("WARRANTY_STATE_CHANGED","Trạng thái bảo hành đã thay đổi.");
        String note=text(body.note(),1000,!"APPROVE".equals(action));
        Long assignee=null; LocalDateTime schedule=null;
        if("APPROVE".equals(action)) {
            assignee=body.assigneeId();
            if(assignee==null || !staff(assignee))throw invalid("Chọn nhân viên đang hoạt động.");
            schedule=future(body.scheduledAt());
        }
        if("START".equals(action) && row.get("assigneeId")==null)
            throw CommerceException.conflict("WARRANTY_UNASSIGNED","Phiếu bảo hành chưa được phân công.");
        var now=now();
        store.jdbc().update("UPDATE warranty_requests SET status=?,assigned_to=COALESCE(?,assigned_to),scheduled_at=COALESCE(?,scheduled_at),resolution_note=?,resolved_at=?,updated_at=? WHERE id=?",
                next,assignee,schedule,note,Set.of("REJECTED","COMPLETED").contains(next)?now:null,now,id);
        audit.append(actor,orderId,"WARRANTY_"+next,Map.of("warrantyId",id,"status",current),Map.of("warrantyId",id,"status",next,"note",note));
        return orderId;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public long updateTicket(long id, TicketAction body) {
        long actor=access.requireStaff();
        if(body==null || body.action()==null || !Set.of("START","DISPATCH","COMPLETE").contains(body.action())
                || !Boolean.TRUE.equals(body.acknowledged()))throw invalid("Xác nhận thao tác và bằng chứng thực tế.");
        var hints=store.jdbc().queryForList("""
                SELECT rr.order_id FROM return_service_tickets t
                JOIN return_items ri ON ri.id=t.return_item_id JOIN return_requests rr ON rr.id=ri.return_request_id
                WHERE t.id=?
                """,Long.class,id);
        if(hints.isEmpty())throw CommerceException.notFound("Không tìm thấy phiếu đổi/sửa.");
        long orderId=hints.get(0);access.lock(orderId,actor);
        var row=store.rows("SELECT id,resolution,status,quantity,variant_id AS variantId FROM return_service_tickets WHERE id=? FOR UPDATE",id).get(0);
        String action=body.action(), current=(String)row.get("status"), resolution=(String)row.get("resolution");
        String next;
        if("START".equals(action) && "REPAIR".equals(resolution) && "PENDING".equals(current))next="IN_PROGRESS";
        else if("DISPATCH".equals(action) && "EXCHANGE".equals(resolution) && "PENDING".equals(current))next="DISPATCHED";
        else if("COMPLETE".equals(action) && ("REPAIR".equals(resolution)&&"IN_PROGRESS".equals(current)
                || "EXCHANGE".equals(resolution)&&"DISPATCHED".equals(current)))next="COMPLETED";
        else throw CommerceException.conflict("SERVICE_TICKET_STATE_CHANGED","Trạng thái phiếu đổi/sửa đã thay đổi.");
        String note=text(body.note(),1000,true);var now=now();
        if("START".equals(action)) {
            if(body.assigneeId()==null || !staff(body.assigneeId()))throw invalid("Chọn nhân viên sửa chữa đang hoạt động.");
            store.jdbc().update("UPDATE return_service_tickets SET status=?,assigned_to=?,service_note=?,updated_at=? WHERE id=?",next,body.assigneeId(),note,now,id);
        } else if("DISPATCH".equals(action)) {
            if(body.warehouseId()==null || body.warehouseId()<=0)throw invalid("Chọn kho xuất hàng thay thế.");
            String carrier=text(body.carrier(),100,true), tracking=text(body.trackingNumber(),150,true);
            long warehouse=body.warehouseId(), variant=num(row,"variantId"), quantity=num(row,"quantity");
            if(store.jdbc().queryForList("SELECT id FROM warehouses WHERE id=? AND is_active=1",Long.class,warehouse).isEmpty())throw invalid("Kho không hoạt động.");
            var balance=store.rows("SELECT on_hand_quantity AS onHand,reserved_quantity AS reserved,version FROM inventory_balances WHERE warehouse_id=? AND variant_id=? FOR UPDATE",warehouse,variant);
            if(balance.isEmpty() || num(balance.get(0),"onHand")-num(balance.get(0),"reserved")<quantity)
                throw CommerceException.conflict("REPLACEMENT_STOCK_UNAVAILABLE","Tồn khả dụng không đủ để xuất hàng thay thế.");
            int changed=store.jdbc().update("UPDATE inventory_balances SET on_hand_quantity=on_hand_quantity-?,version=version+1 WHERE warehouse_id=? AND variant_id=? AND version=?",quantity,warehouse,variant,num(balance.get(0),"version"));
            if(changed!=1)throw CommerceException.conflict("STOCK_CHANGED","Tồn kho vừa thay đổi.");
            store.jdbc().update("INSERT INTO inventory_movements(warehouse_id,variant_id,movement_type,quantity_delta,reference_code,idempotency_key,reason,performed_by,created_at) VALUES(?,?,'SHIPMENT',?,?,?,?,?,?)",
                    warehouse,variant,-quantity,"SR-"+id,"service-ticket:"+id,note,actor,now);
            store.jdbc().update("UPDATE return_service_tickets SET status=?,warehouse_id=?,carrier=?,tracking_number=?,service_note=?,dispatched_at=?,updated_at=? WHERE id=?",
                    next,warehouse,carrier,tracking,note,now,now,id);
        } else store.jdbc().update("UPDATE return_service_tickets SET status=?,service_note=?,completed_at=?,updated_at=? WHERE id=?",next,note,now,now,id);
        audit.append(actor,orderId,"SERVICE_TICKET_"+next,Map.of("ticketId",id,"status",current),Map.of("ticketId",id,"status",next,"note",note));
        if("COMPLETED".equals(next)) {
            Integer pending=store.jdbc().queryForObject("""
                    SELECT COUNT(*) FROM return_service_tickets t JOIN return_items ri ON ri.id=t.return_item_id
                    WHERE ri.return_request_id=(SELECT return_request_id FROM return_items WHERE id=(SELECT return_item_id FROM return_service_tickets WHERE id=?))
                      AND t.status<>'COMPLETED'
                    """,Integer.class,id);
            if(pending!=null && pending==0)store.jdbc().update("""
                    UPDATE return_requests SET status='COMPLETED',updated_at=? WHERE id=(
                      SELECT return_request_id FROM return_items WHERE id=(SELECT return_item_id FROM return_service_tickets WHERE id=?))
                    """,now,id);
        }
        return orderId;
    }

    private boolean staff(long id) {
        return !store.jdbc().queryForList("""
                SELECT u.id FROM users u WHERE u.id=? AND u.status='ACTIVE' AND EXISTS (
                  SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id
                  WHERE ur.user_id=u.id AND r.code IN ('ADMIN','STAFF'))
                """,Long.class,id).isEmpty();
    }
    private LocalDateTime future(String value) {
        try {
            Instant at=Instant.parse(value);
            if(!at.isAfter(clock.instant()) || at.isAfter(clock.instant().plusSeconds(90L*86400)))throw invalid("Lịch phải trong 90 ngày tới.");
            return LocalDateTime.ofInstant(at,ZoneOffset.UTC);
        } catch(DateTimeParseException | NullPointerException e) { throw invalid("Ngày hẹn không hợp lệ."); }
    }
    private static String text(String value,int max,boolean required) {
        String result=value==null?"":value.trim();
        if(result.length()>max || required&&result.isEmpty())throw invalid("Thông tin bắt buộc hoặc quá dài.");
        return result;
    }
    private static long num(Map<String,Object> row,String key) {
        Object value=row.get(key);
        return value instanceof Number n?n.longValue():new java.math.BigDecimal(value.toString()).longValueExact();
    }
    private static CommerceException invalid(String message) {return CommerceException.badRequest("INVALID_AFTERCARE",message);}
    private LocalDateTime now() {return LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);}
}
