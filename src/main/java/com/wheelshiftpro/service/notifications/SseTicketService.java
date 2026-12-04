package com.wheelshiftpro.service.notifications;

import com.wheelshiftpro.dto.response.notifications.SseTicketResponse;

import java.util.Optional;

/**
 * Issues and redeems short-lived, single-use tickets that authenticate the
 * notification SSE stream without an Authorization header.
 */
public interface SseTicketService {

    /** Issues a ticket bound to the given employee. */
    SseTicketResponse issueTicket(Long employeeId);

    /**
     * Redeems a ticket. A ticket can be redeemed once; expired or unknown tickets yield empty.
     *
     * @return the employee id the ticket was issued to
     */
    Optional<Long> redeemTicket(String ticket);
}
