package com.wheelshiftpro.config;

import com.wheelshiftpro.utils.SortContextHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;

/**
 * Captures {@code sort} query parameters into {@link SortContextHolder} for the duration
 * of the request so paginated services can honour them via {@code PageRequests}.
 */
@Component
public class SortParameterFilter extends OncePerRequestFilter {

    private static final String SORT_PARAM = "sort";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {
        String[] sortParams = request.getParameterValues(SORT_PARAM);
        if (sortParams != null && sortParams.length > 0) {
            SortContextHolder.set(Arrays.asList(sortParams));
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            SortContextHolder.clear();
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Only paginated reads are sortable; skipping other methods also avoids
        // triggering multipart/form body parsing on uploads.
        return !"GET".equalsIgnoreCase(request.getMethod());
    }
}
