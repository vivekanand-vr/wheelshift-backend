package com.wheelshiftpro.service;

import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.exception.BusinessException;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Manual vehicle status changes ({@code PUT /cars/{id}/status}, {@code PUT /motorcycles/{id}/status}, and the
 * {@code status} field of create/update). {@code RESERVED} and {@code SOLD} belong to the reservation and sale
 * workflows: a vehicle never enters or leaves them by hand, otherwise a vehicle could be "reserved" with no
 * reservation, or freed while its reservation stays active. {@code AllowedActionsServiceImpl} advertises the
 * same sets, so the UI and the API agree.
 */
public final class VehicleStatusRules {

    /** Statuses a car may be set to by hand (and only from one of these). */
    public static final Set<CarStatus> MANUAL_CAR_STATUSES =
            Collections.unmodifiableSet(EnumSet.of(CarStatus.AVAILABLE, CarStatus.MAINTENANCE));

    /** Statuses a motorcycle may be set to by hand (and only from one of these). */
    public static final Set<MotorcycleStatus> MANUAL_MOTORCYCLE_STATUSES = Collections.unmodifiableSet(
            EnumSet.complementOf(EnumSet.of(MotorcycleStatus.RESERVED, MotorcycleStatus.SOLD)));

    private static final String CODE = "INVALID_STATUS_TRANSITION";

    private VehicleStatusRules() {
    }

    /** 409 {@code INVALID_STATUS_TRANSITION} unless a car may be moved by hand from {@code current} to {@code target}. */
    public static void validateManualCarChange(CarStatus current, CarStatus target) {
        if (current == target) {
            return;
        }
        validate(current == CarStatus.SOLD, current == CarStatus.RESERVED,
                target == CarStatus.SOLD, target == CarStatus.RESERVED, "car");
    }

    /** 409 {@code INVALID_STATUS_TRANSITION} unless a motorcycle may be moved by hand from {@code current} to {@code target}. */
    public static void validateManualMotorcycleChange(MotorcycleStatus current, MotorcycleStatus target) {
        if (current == target) {
            return;
        }
        validate(current == MotorcycleStatus.SOLD, current == MotorcycleStatus.RESERVED,
                target == MotorcycleStatus.SOLD, target == MotorcycleStatus.RESERVED, "motorcycle");
    }

    /** 409 unless a new car may start in {@code status} (null = the default, AVAILABLE). */
    public static void validateInitialCarStatus(CarStatus status) {
        if (status != null && !MANUAL_CAR_STATUSES.contains(status)) {
            throw new BusinessException("A new car can only be " + MANUAL_CAR_STATUSES
                    + "; RESERVED and SOLD are set by reservations and sales", CODE);
        }
    }

    /** 409 unless a new motorcycle may start in {@code status} (null = the default, AVAILABLE). */
    public static void validateInitialMotorcycleStatus(MotorcycleStatus status) {
        if (status != null && !MANUAL_MOTORCYCLE_STATUSES.contains(status)) {
            throw new BusinessException("A new motorcycle cannot start as " + status
                    + "; RESERVED and SOLD are set by reservations and sales", CODE);
        }
    }

    private static void validate(boolean fromSold, boolean fromReserved, boolean toSold, boolean toReserved,
                                 String vehicle) {
        if (fromSold) {
            throw new BusinessException("Cannot change the status of a sold " + vehicle, CODE);
        }
        if (fromReserved) {
            throw new BusinessException("The " + vehicle + " is reserved; cancel the reservation "
                    + "(POST /reservations/{id}/cancel) or convert it to a sale instead", CODE);
        }
        if (toSold) {
            throw new BusinessException("Status cannot be set to SOLD directly; create a sale instead", CODE);
        }
        if (toReserved) {
            throw new BusinessException("Status cannot be set to RESERVED directly; create a reservation "
                    + "(POST /reservations) instead", CODE);
        }
    }
}
