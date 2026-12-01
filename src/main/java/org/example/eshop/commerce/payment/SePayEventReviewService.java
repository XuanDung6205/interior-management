package org.example.eshop.commerce.payment;
import org.example.eshop.commerce.order.*;
import org.example.eshop.commerce.common.CommerceException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;
@Service
public class SePayEventReviewService {
    private final SePayRepository sepay;private final OrderAdminAccess access;private final Clock clock;
    public SePayEventReviewService(SePayRepository sepay,OrderAdminAccess access,Clock clock){this.sepay=sepay;this.access=access;this.clock=clock;}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> review(long id,String note,String expected){
        long actor=access.requireStaff();if(note==null||note.isBlank()||note.trim().length()>1000||note.codePoints().anyMatch(c->Character.isISOControl(c)&&c!='\n')||!"OPEN".equals(expected))throw CommerceException.invalid(Map.of("note","Nhập ghi chú kiểm tra từ 1 đến 1000 ký tự."));note=note.trim();
        var rows=sepay.lockEventForReview(id);if(rows.isEmpty())throw CommerceException.notFound("Không tìm thấy sự kiện SePay.");var row=rows.get(0);
        if(!Set.of("FAILED","IGNORED").contains(row.get("status")))throw CommerceException.conflict("SEPAY_EVENT_NOT_REVIEWABLE","Chỉ kiểm tra sự kiện lỗi hoặc chưa khớp mã thanh toán.");
        if(row.get("reviewedAt")!=null){if(!note.equals(row.get("reviewNote"))||((Number)row.get("reviewedBy")).longValue()!=actor)throw CommerceException.conflict("SEPAY_REVIEW_CONFLICT","Sự kiện đã có ghi chú kiểm tra. Không thể thay đổi.");}
        else sepay.markEventReviewed(id,note,actor,LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC));
        return sepay.findReviewedEvent(id);
    }
    /** 25 newest SePay events with this processing status, filtered by review state (ALL, OPEN or REVIEWED). */
    @Transactional(readOnly=true)
    public Map<String,Object> recent(String status,int page,String reviewStatus){
        access.requireStaff();
        if(page<0||page>10000||!Set.of("FAILED","IGNORED","PROCESSED").contains(status)||!Set.of("ALL","OPEN","REVIEWED").contains(reviewStatus))throw CommerceException.badRequest("INVALID_FILTER","Bộ lọc sự kiện không hợp lệ.");
        return Map.of("items",sepay.findRecentEvents(status,reviewStatus,(long)page*25),"page",page,"size",25);
    }
}
