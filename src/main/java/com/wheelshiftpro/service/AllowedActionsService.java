package com.wheelshiftpro.service;

import com.wheelshiftpro.dto.response.CarResponse;
import com.wheelshiftpro.dto.response.ClientResponse;
import com.wheelshiftpro.dto.response.FinancialTransactionResponse;
import com.wheelshiftpro.dto.response.InquiryResponse;
import com.wheelshiftpro.dto.response.MotorcycleResponse;
import com.wheelshiftpro.dto.response.ReservationResponse;
import com.wheelshiftpro.dto.response.SaleResponse;
import com.wheelshiftpro.dto.response.TaskResponse;

import java.util.List;

/**
 * Computes the actions the <b>current employee</b> may perform on a record, given its state and
 * the employee's permissions (role matrix + custom grants — the same checks as the endpoints). A record ACL
 * grant of WRITE adds {@code EDIT}. Returned as {@code allowedActions} on detail responses so the frontend
 * renders exactly the buttons that will succeed.
 *
 * <p>Vocabulary (status changes carry the target: {@code CHANGE_STATUS:MAINTENANCE}):
 * <ul>
 *   <li>Vehicles: {@code EDIT, MOVE, CHANGE_STATUS:<status>, DELETE, CREATE_RESERVATION,
 *       CREATE_INSPECTION, CREATE_INQUIRY}</li>
 *   <li>Inquiries: {@code EDIT, ASSIGN, CHANGE_STATUS:<status>, CONVERT_TO_RESERVATION, SCORE_LEAD, DELETE}</li>
 *   <li>Reservations: {@code EDIT, CANCEL, MARK_DEPOSIT_PAID, MARK_DEPOSIT_UNPAID, CONVERT_TO_SALE}</li>
 *   <li>Tasks: {@code EDIT, CHANGE_STATUS:<status>, ASSIGN, DELETE}</li>
 *   <li>Clients, sales, financial transactions: {@code EDIT} only</li>
 * </ul>
 *
 * <p>The lists are advisory and never more permissive than the server: every write endpoint still
 * enforces its own permission and business-rule checks.
 */
public interface AllowedActionsService {

    String EDIT = "EDIT";
    String MOVE = "MOVE";
    String DELETE = "DELETE";
    String ASSIGN = "ASSIGN";
    String CANCEL = "CANCEL";
    String CHANGE_STATUS = "CHANGE_STATUS";
    String CREATE_RESERVATION = "CREATE_RESERVATION";
    String CREATE_INSPECTION = "CREATE_INSPECTION";
    String CREATE_INQUIRY = "CREATE_INQUIRY";
    String CONVERT_TO_RESERVATION = "CONVERT_TO_RESERVATION";
    String CONVERT_TO_SALE = "CONVERT_TO_SALE";
    String SCORE_LEAD = "SCORE_LEAD";
    String MARK_DEPOSIT_PAID = "MARK_DEPOSIT_PAID";
    String MARK_DEPOSIT_UNPAID = "MARK_DEPOSIT_UNPAID";

    List<String> forCar(CarResponse car);

    List<String> forMotorcycle(MotorcycleResponse motorcycle);

    List<String> forInquiry(InquiryResponse inquiry);

    List<String> forReservation(ReservationResponse reservation);

    List<String> forTask(TaskResponse task);

    List<String> forClient(ClientResponse client);

    List<String> forSale(SaleResponse sale);

    List<String> forTransaction(FinancialTransactionResponse transaction);

    /** @return {@code CHANGE_STATUS:<status>} */
    static String changeStatus(Enum<?> status) {
        return CHANGE_STATUS + ":" + status.name();
    }
}
