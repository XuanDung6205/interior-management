package org.example.eshop.commerce.aftercare;

import org.example.eshop.commerce.aftercare.AftercareController.*;
import org.example.eshop.commerce.aftercare.AftercareWorkflowService.TicketAction;
import org.example.eshop.commerce.aftercare.AftercareWorkflowService.WarrantyAction;
import org.example.eshop.commerce.common.CommerceException;
import org.example.eshop.commerce.order.*;
import org.example.eshop.commerce.port.OrderAuditPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Aftercare rules with the database replaced by mocked repositories. */
class AftercareServicesUnitTest {
    private static final long STAFF = 7L, CUSTOMER = 42L, ORDER = 100L, RETURN = 9L, CASE = 3L;
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);
    private ReturnRepository returns;
    private ServiceCaseRepository cases;
    private OrderAdminAccess access;
    private CheckoutQuoteService actors;

    @BeforeEach void setUp() {
        returns = mock(ReturnRepository.class);
        cases = mock(ServiceCaseRepository.class);
        access = mock(OrderAdminAccess.class);
        actors = mock(CheckoutQuoteService.class);
        when(access.requireStaff()).thenReturn(STAFF);
        when(actors.actorId()).thenReturn(CUSTOMER);
        when(actors.hash(any())).thenReturn("0123456789abcdef0123456789abcdef0123456789abcdef");
    }

    private static Map<String,Object> row(Object... pairs) {
        var map = new HashMap<String,Object>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    private AftercareService service() {
        return new AftercareService(returns, access, actors, mock(OrderAuditPort.class), clock,
                mock(OrderCompletionPolicy.class), mock(OrderLifecycleService.class), mock(AftercareWorkflowService.class));
    }

    private AftercareWorkflowService workflow() {
        return new AftercareWorkflowService(cases, access, actors, mock(OrderAuditPort.class), clock);
    }

    @Test void goodsThatWereNotDeliveredYetCannotBeReturned() {
        when(access.lock(ORDER, CUSTOMER)).thenReturn(row("id", ORDER, "status", "CONFIRMED"));
        when(returns.findReturnByNumber(any())).thenReturn(List.of());
        var body = new ReturnRequest("Lỗi", List.of(new RequestedItem(1L, 1)), "REFUND");

        var error = assertThrows(CommerceException.class, () -> service().request(ORDER, body, "key-12345"));
        assertEquals("RETURN_NOT_READY", error.getCode());
        verify(returns, never()).insertReturn(any(), anyLong(), anyLong(), any(), any(), any());
    }

    @Test void itemsSentForRepairAreNeverPutBackIntoSellableStock() {
        when(returns.findOrderIdOfReturn(RETURN)).thenReturn(Optional.of(ORDER));
        when(access.lock(ORDER, STAFF)).thenReturn(row("id", ORDER, "status", "COMPLETED"));
        when(returns.lockReturn(RETURN, ORDER)).thenReturn(Optional.of(row("id", RETURN, "status", "APPROVED", "approvedBy", STAFF, "returnNumber", "RT-1")));
        when(returns.lockReturnLines(RETURN)).thenReturn(List.of(row("id", 20L, "orderItemId", 1L, "quantity", 1, "variantId", 11L)));
        when(returns.findResolution(RETURN)).thenReturn("REPAIR");
        var body = new Receipt(1L, List.of(new ReceivedItem(20L, 1, 1, "Trầy")), true);

        assertThrows(CommerceException.class, () -> service().receive(RETURN, body));
        verify(returns, never()).addReturnedStock(anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test void warrantyWorkCannotStartBeforeSomeoneIsAssigned() {
        when(cases.findOrderIdOfWarranty(CASE)).thenReturn(Optional.of(ORDER));
        when(cases.lockWarranty(CASE, ORDER)).thenReturn(row("status", "APPROVED", "assigneeId", null));
        var error = assertThrows(CommerceException.class, () -> workflow().updateWarranty(CASE, new WarrantyAction("START", null, null, "Bắt đầu")));
        assertEquals("WARRANTY_UNASSIGNED", error.getCode());
        verify(cases, never()).updateWarranty(anyLong(), any(), any(), any(), any(), any(), any());
    }

    @Test void replacementIsNotShippedWithoutEnoughUnreservedStock() {
        when(cases.findOrderIdOfTicket(CASE)).thenReturn(Optional.of(ORDER));
        when(cases.lockTicket(CASE)).thenReturn(row("id", CASE, "resolution", "EXCHANGE", "status", "PENDING", "quantity", 2, "variantId", 11L));
        when(cases.isActiveWarehouse(1L)).thenReturn(true);
        when(cases.lockBalance(1L, 11L)).thenReturn(List.of(row("onHand", 5, "reserved", 4, "version", 1L)));
        var action = new TicketAction("DISPATCH", null, 1L, "GHN", "GHN-9", "Gửi hàng thay thế", true);

        var error = assertThrows(CommerceException.class, () -> workflow().updateTicket(CASE, action));
        assertEquals("REPLACEMENT_STOCK_UNAVAILABLE", error.getCode());
        verify(cases, never()).insertReplacementMovement(anyLong(), anyLong(), anyLong(), anyLong(), any(), anyLong(), any());
    }
}
