package com.wheelshiftpro.utils;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageRequestsTest {

    private static final Sort DEFAULT = Sort.by("createdAt").descending();

    @AfterEach
    void clear() {
        SortContextHolder.clear();
    }

    @Test
    @DisplayName("no sort param → default sort is used")
    void noSortParam_usesDefault() {
        Pageable pageable = PageRequests.of(2, 20, DEFAULT);

        assertThat(pageable.getPageNumber()).isEqualTo(2);
        assertThat(pageable.getPageSize()).isEqualTo(20);
        assertThat(pageable.getSort()).isEqualTo(DEFAULT);
    }

    @Test
    @DisplayName("sort params from the request override the default, in order")
    void sortParams_overrideDefault() {
        SortContextHolder.set(List.of("year,desc", "sellingPrice"));

        Pageable pageable = PageRequests.of(0, 20, DEFAULT);

        assertThat(pageable.getSort()).isEqualTo(
                Sort.by(Sort.Order.desc("year"), Sort.Order.asc("sellingPrice")));
    }

    @Test
    @DisplayName("direction is case-insensitive and one nested property is allowed")
    void caseInsensitiveDirection_nestedProperty() {
        SortContextHolder.set(List.of("client.name,DESC"));

        assertThat(PageRequests.of(0, 10, DEFAULT).getSort())
                .isEqualTo(Sort.by(Sort.Order.desc("client.name")));
    }

    @Test
    @DisplayName("page size is capped at 100 and negative page/size are floored")
    void sizeCappedAndFloored() {
        assertThat(PageRequests.of(0, 5000, DEFAULT).getPageSize()).isEqualTo(PageRequests.MAX_PAGE_SIZE);
        Pageable floored = PageRequests.of(-3, 0, DEFAULT);
        assertThat(floored.getPageNumber()).isZero();
        assertThat(floored.getPageSize()).isEqualTo(1);
    }

    @Test
    @DisplayName("invalid direction → IllegalArgumentException")
    void invalidDirection_throws() {
        SortContextHolder.set(List.of("year,sideways"));

        assertThatThrownBy(() -> PageRequests.of(0, 20, DEFAULT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sideways");
    }

    @Test
    @DisplayName("field with unsafe characters → IllegalArgumentException")
    void unsafeField_throws() {
        SortContextHolder.set(List.of("name;drop table cars"));

        assertThatThrownBy(() -> PageRequests.of(0, 20, DEFAULT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid sort field");
    }

    @Test
    @DisplayName("too many segments → IllegalArgumentException")
    void tooManySegments_throws() {
        SortContextHolder.set(List.of("year,asc,extra"));

        assertThatThrownBy(() -> PageRequests.of(0, 20, DEFAULT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("blank sort values are ignored")
    void blankValues_ignored() {
        SortContextHolder.set(List.of(" ", ""));

        assertThat(PageRequests.of(0, 20, DEFAULT).getSort()).isEqualTo(DEFAULT);
    }
}
