package com.wheelshiftpro.security;

import com.wheelshiftpro.exception.ForbiddenException;
import org.springframework.data.domain.Sort;

import java.util.Locale;

/**
 * A vehicle's purchase price is for administrators only: SUPER_ADMIN and ADMIN, the holders of
 * {@code inventory:value}. Everyone else gets responses without it, and without the figures that would reveal it
 * together with the selling price (a vehicle's profit and margin).
 *
 * <p>The mappers call {@link #redact}, so every endpoint that returns a vehicle is covered. With no authenticated
 * employee (schedulers, consumers) the value is hidden.
 */
public final class PurchasePriceAccess {

    public static final String RESTRICTED = "PURCHASE_PRICE_RESTRICTED";

    private PurchasePriceAccess() {
    }

    public static boolean allowed() {
        return CurrentEmployee.hasAuthority(Perm.INVENTORY_VALUE);
    }

    /** {@code value} for administrators, null (left out of the JSON) for everyone else. */
    public static <T> T redact(T value) {
        return allowed() ? value : null;
    }

    /**
     * Sorting by the purchase price would reveal the order of the hidden values, also through a relation
     * ({@code car.purchasePrice}).
     *
     * @throws ForbiddenException 403 {@code PURCHASE_PRICE_RESTRICTED}
     */
    public static void assertMaySortBy(Sort sort) {
        boolean byPurchasePrice = sort.stream()
                .anyMatch(order -> order.getProperty().toLowerCase(Locale.ROOT).endsWith("purchaseprice"));
        if (byPurchasePrice && !allowed()) {
            throw new ForbiddenException("Only administrators can sort by the purchase price", RESTRICTED);
        }
    }
}
