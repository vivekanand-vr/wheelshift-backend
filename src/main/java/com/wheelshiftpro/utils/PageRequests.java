package com.wheelshiftpro.utils;

import com.wheelshiftpro.security.PurchasePriceAccess;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Factory for {@link Pageable}s used by paginated service methods.
 *
 * <ul>
 *   <li>Applies the client's {@code sort} request parameters (see {@link SortContextHolder}),
 *       falling back to the service's default sort when none are given.</li>
 *   <li>Caps the page size at {@value #MAX_PAGE_SIZE} and floors page/size at sane minimums.</li>
 * </ul>
 *
 * <p>Sort format: {@code sort=field} or {@code sort=field,asc|desc}; repeat the parameter for
 * multiple orders. A field may reference one nested property ({@code client.name}).
 * Malformed values raise {@link IllegalArgumentException} (400); unknown fields are rejected
 * by Spring Data with {@code PropertyReferenceException} (400 {@code INVALID_SORT_FIELD}).
 */
public final class PageRequests {

    public static final int MAX_PAGE_SIZE = 100;

    private static final Pattern FIELD = Pattern.compile("^[A-Za-z][A-Za-z0-9]*(\\.[A-Za-z][A-Za-z0-9]*)?$");

    private PageRequests() {
    }

    public static Pageable of(int page, int size) {
        return of(page, size, Sort.unsorted());
    }

    public static Pageable of(int page, int size, Sort defaultSort) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Sort requested = parse(SortContextHolder.get());
        Sort sort = requested.isSorted() ? requested : defaultSort;
        PurchasePriceAccess.assertMaySortBy(sort);
        return PageRequest.of(safePage, safeSize, sort);
    }

    static Sort parse(List<String> sortParams) {
        List<Sort.Order> orders = new ArrayList<>();
        for (String raw : sortParams) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String[] parts = raw.split(",");
            String field = parts[0].trim();
            if (!FIELD.matcher(field).matches()) {
                throw new IllegalArgumentException("Invalid sort field: '" + field + "'");
            }
            Sort.Direction direction = Sort.Direction.ASC;
            if (parts.length > 1) {
                String dir = parts[1].trim().toUpperCase(Locale.ROOT);
                if (!dir.equals("ASC") && !dir.equals("DESC")) {
                    throw new IllegalArgumentException(
                            "Invalid sort direction '" + parts[1].trim() + "' for field '" + field + "' (use asc or desc)");
                }
                direction = Sort.Direction.valueOf(dir);
            }
            if (parts.length > 2) {
                throw new IllegalArgumentException("Invalid sort parameter: '" + raw + "' (expected field,asc|desc)");
            }
            orders.add(new Sort.Order(direction, field));
        }
        return orders.isEmpty() ? Sort.unsorted() : Sort.by(orders);
    }
}
