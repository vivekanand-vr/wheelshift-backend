package com.wheelshiftpro.enums;

/**
 * The capacity threshold a storage location was last alerted for (BL 6.4). Ordered from lowest to highest:
 * crossing into a higher level triggers a new alert.
 */
public enum CapacityAlertLevel {
    /** At or above 80 % of the total capacity. */
    NEAR_CAPACITY,
    /** At 100 % of the total capacity. */
    FULL
}
