package org.example.eshop.commerce.aftercare;

import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.CheckoutQuoteService;
import org.example.eshop.commerce.order.OrderAdminAccess;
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

    private final ServiceCaseRepository cases;
    private final OrderAdminAccess access;
    private final CheckoutQuoteService actors;
    private final OrderAuditPort audit;
    private final Clock clock;

    public AftercareWorkflowService(ServiceCaseRepository cases, OrderAdminAccess access,
            CheckoutQuoteService actors, OrderAuditPort audit, Clock clock) {
        this.cases=cases; this.access=access; this.actors=actors; this.audit=audit; this.clock=clock;
    }

    public List<Map<String,Object>> warranties(long orderId, boolean staff) {
        var rows=cases.findWarranties(orderId);
        if(!staff) rows.forEach(row -> row.remove("assigneeId"));
        return rows;
    }

    public List<Map<String,Object>> tickets(long orderId, boolean staff) {
        var rows=cases.findTickets(orderId);
        if(!staff) rows.forEach(row -> { row.remove("assigneeId"); row.remove("warehouseId"); row.remove("serviceNote"); });
        return rows;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public long requestWarranty(long orderId, WarrantyRequest body, String key) {
        long actor=actors.actorId();
        cases.findOwnedOrder(orderId, actor);
        if(body==null || body.orderItemId()==null || body.orderItemId()<=0 || body.quantity()==null || body.quantity()<=0)
            throw invalid("Sản phẩm hoặc số lượng bảo hành không hợp lệ.");
        String issue=text(body.issueDescription(),1000,true), name=text(body.contactName(),150,true),
                phone=text(body.contactPhone(),30,true), address=text(body.serviceAddress(),1000,false);
        if(key==null || !key.matches("[A-Za-z0-9_-]{8,64}"))throw invalid("Idempotency-Key không hợp lệ.");
        String number="WR-"+actors.hash(List.of(actor,key)).substring(0,32);
        access.lock(orderId,actor);
        cases.findOwnedOrder(orderId,actor);
        var previous=cases.findWarrantyByNumber(number);
        if(!previous.isEmpty()) {
            var row=previous.get(0);
            if(num(row,"orderId")!=orderId || num(row,"itemId")!=body.orderItemId() || num(row,"quantity")!=body.quantity()
                    || !issue.equals(row.get("issue")) || !name.equals(row.get("name"))
                    || !phone.equals(row.get("phone")) || !address.equals(row.get("address")))
                throw CommerceException.conflict("IDEMPOTENCY_CONFLICT","Mã yêu cầu bảo hành đã dùng với nội dung khác.");
            return orderId;
        }
        var lines=cases.findOrderItem(body.orderItemId(),orderId);
        if(lines.isEmpty())throw invalid("Sản phẩm không thuộc đơn hàng.");
        var line=lines.get(0);
        if(num(line,"months")<=0)throw CommerceException.conflict("WARRANTY_UNAVAILABLE","Sản phẩm không có thời hạn bảo hành.");
        var eligibleSince=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC).minusMonths(num(line,"months"));
        var delivered=cases.findDeliveredQuantities(body.orderItemId(),orderId,eligibleSince);
        if(body.quantity()>num(delivered,"quantity")
                || body.quantity()>num(line,"quantity"))
            throw CommerceException.conflict("WARRANTY_NOT_DELIVERED","Chỉ có thể bảo hành số lượng đã giao.");
        if(body.quantity()>num(delivered,"eligibleQuantity"))
            throw CommerceException.conflict("WARRANTY_EXPIRED","Sản phẩm đã hết thời hạn bảo hành.");
        int active=cases.countOpenWarrantyQuantity(body.orderItemId());
        if((long)active+body.quantity()>num(delivered,"eligibleQuantity"))
            throw CommerceException.conflict("WARRANTY_QUANTITY_EXCEEDED","Số lượng bảo hành đang xử lý vượt phần đã giao.");
        var now=now();
        long id=cases.insertWarranty(number,orderId,body.orderItemId(),actor,body.quantity(),issue,name,phone,address,now);
        audit.append(actor,orderId,"WARRANTY_REQUESTED",Map.of(),Map.of("warrantyId",id,"status","REQUESTED"));
        return orderId;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public long updateWarranty(long id, WarrantyAction body) {
        long actor=access.requireStaff();
        if(body==null || body.action()==null || !Set.of("APPROVE","REJECT","START","COMPLETE").contains(body.action()))throw invalid("Thao tác bảo hành không hợp lệ.");
        long orderId=cases.findOrderIdOfWarranty(id).orElseThrow(()->CommerceException.notFound("Không tìm thấy phiếu bảo hành."));access.lock(orderId,actor);
        var row=cases.lockWarranty(id,orderId);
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
        cases.updateWarranty(id,next,assignee,schedule,note,Set.of("REJECTED","COMPLETED").contains(next)?now:null,now);
        audit.append(actor,orderId,"WARRANTY_"+next,Map.of("warrantyId",id,"status",current),Map.of("warrantyId",id,"status",next,"note",note));
        return orderId;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public long updateTicket(long id, TicketAction body) {
        long actor=access.requireStaff();
        if(body==null || body.action()==null || !Set.of("START","DISPATCH","COMPLETE").contains(body.action())
                || !Boolean.TRUE.equals(body.acknowledged()))throw invalid("Xác nhận thao tác và bằng chứng thực tế.");
        long orderId=cases.findOrderIdOfTicket(id).orElseThrow(()->CommerceException.notFound("Không tìm thấy phiếu đổi/sửa."));access.lock(orderId,actor);
        var row=cases.lockTicket(id);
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
            cases.startTicket(id,next,body.assigneeId(),note,now);
        } else if("DISPATCH".equals(action)) {
            if(body.warehouseId()==null || body.warehouseId()<=0)throw invalid("Chọn kho xuất hàng thay thế.");
            String carrier=text(body.carrier(),100,true), tracking=text(body.trackingNumber(),150,true);
            long warehouse=body.warehouseId(), variant=num(row,"variantId"), quantity=num(row,"quantity");
            if(!cases.isActiveWarehouse(warehouse))throw invalid("Kho không hoạt động.");
            var balance=cases.lockBalance(warehouse,variant);
            if(balance.isEmpty() || num(balance.get(0),"onHand")-num(balance.get(0),"reserved")<quantity)
                throw CommerceException.conflict("REPLACEMENT_STOCK_UNAVAILABLE","Tồn khả dụng không đủ để xuất hàng thay thế.");
            int changed=cases.takeReplacementStock(warehouse,variant,quantity,num(balance.get(0),"version"));
            if(changed!=1)throw CommerceException.conflict("STOCK_CHANGED","Tồn kho vừa thay đổi.");
            cases.insertReplacementMovement(warehouse,variant,quantity,id,note,actor,now);
            cases.dispatchTicket(id,next,warehouse,carrier,tracking,note,now);
        } else cases.completeTicket(id,next,note,now);
        audit.append(actor,orderId,"SERVICE_TICKET_"+next,Map.of("ticketId",id,"status",current),Map.of("ticketId",id,"status",next,"note",note));
        if("COMPLETED".equals(next)) {
            Integer pending=cases.countOpenTicketsOfSameReturn(id);
            if(pending!=null && pending==0)cases.completeReturnOfTicket(id,now);
        }
        return orderId;
    }

    private boolean staff(long id) {
        return cases.isActiveStaff(id);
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
