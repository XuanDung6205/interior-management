package org.example.eshop.commerce.aftercare;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
public class AftercareController {
    private final AftercareService service;
    private final AftercareWorkflowService workflows;
    public AftercareController(AftercareService service,AftercareWorkflowService workflows){this.service=service;this.workflows=workflows;}

    public record RequestedItem(Long orderItemId,Integer quantity){}
    public record ReturnRequest(String reason,List<RequestedItem> items,String resolution){}
    public record Decision(String decision,String reason){}
    public record ReceivedItem(Long returnItemId,Integer receivedQuantity,Integer restockQuantity,String conditionNote){}
    public record Receipt(Long warehouseId,List<ReceivedItem> items,Boolean acknowledged){}
    public record Installation(String reference,String note,Boolean acknowledged){}

    @GetMapping("/api/orders/{id}/returns")
    public Map<String,Object> customer(@PathVariable long id){return service.customer(id);}

    @PostMapping("/api/orders/{id}/returns") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> request(@PathVariable long id,@RequestBody ReturnRequest body,
            @RequestHeader(value="Idempotency-Key",required=false) String key){return service.request(id,body,key);}

    @GetMapping("/api/admin/aftercare/orders/{id}")
    public Map<String,Object> staff(@PathVariable long id){return service.staff(id);}

    @PostMapping("/api/admin/aftercare/returns/{id}/decision")
    public Map<String,Object> decide(@PathVariable long id,@RequestBody Decision body){return service.decide(id,body);}

    @PostMapping("/api/admin/aftercare/returns/{id}/receive")
    public Map<String,Object> receive(@PathVariable long id,@RequestBody Receipt body){return service.receive(id,body);}

    @PostMapping("/api/admin/aftercare/shipments/{id}/installation")
    public Map<String,Object> install(@PathVariable long id,@RequestBody Installation body){return service.install(id,body);}

    @PostMapping("/api/orders/{id}/warranties") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> warranty(@PathVariable long id,@RequestBody AftercareWorkflowService.WarrantyRequest body,
            @RequestHeader(value="Idempotency-Key",required=false) String key){
        workflows.requestWarranty(id,body,key);return service.customer(id);
    }

    @PostMapping("/api/admin/aftercare/warranties/{id}/action")
    public Map<String,Object> warrantyAction(@PathVariable long id,@RequestBody AftercareWorkflowService.WarrantyAction body){
        return service.staff(workflows.updateWarranty(id,body));
    }

    @PostMapping("/api/admin/aftercare/service-tickets/{id}/action")
    public Map<String,Object> ticketAction(@PathVariable long id,@RequestBody AftercareWorkflowService.TicketAction body){
        return service.staff(workflows.updateTicket(id,body));
    }
}
