package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.client.AIServiceClient;
import com.wheelshiftpro.dto.ai.LeadScoreBatchResponseDto;
import com.wheelshiftpro.dto.ai.LeadScoreDto;
import com.wheelshiftpro.dto.response.LeadScoreBatchResponse;
import com.wheelshiftpro.dto.response.LeadScoreResponse;
import com.wheelshiftpro.entity.Inquiry;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.InquiryRepository;
import com.wheelshiftpro.service.LeadScoringService;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class LeadScoringServiceImpl implements LeadScoringService {

    private final InquiryRepository inquiryRepository;
    private final AIServiceClient aiServiceClient;
    private final DataScopeFilter dataScopeFilter;

    /** 403 {@code DATA_SCOPE_DENIED} when the inquiry is outside the caller's data scope. */
    @Override
    @Transactional(readOnly = true)
    public LeadScoreResponse scoreInquiry(Long inquiryId) {
        Inquiry inquiry = inquiryRepository.findById(inquiryId)
                .orElseThrow(() -> new ResourceNotFoundException("Inquiry", "id", inquiryId));
        assertInScope(inquiry);

        Optional<LeadScoreDto> aiResult = aiServiceClient.scoreInquiry(inquiryId);

        if (aiResult.isEmpty()) {
            log.debug("AI lead score unavailable for inquiry {} — returning enriched result with aiAvailable=false", inquiryId);
            return buildUnavailableResponse(inquiry);
        }

        return buildEnrichedResponse(inquiry, aiResult.get());
    }

    /**
     * Scores the requested inquiries that exist and are within the caller's data scope. The others are not
     * sent to the AI service; they are reported in {@code failedIds} (no 403, so a batch reveals nothing about
     * inquiries the caller cannot see).
     */
    @Override
    @Transactional(readOnly = true)
    public LeadScoreBatchResponse scoreInquiriesBatch(List<Long> inquiryIds) {
        Map<Long, Inquiry> inquiryMap = inquiryRepository.findAllById(inquiryIds).stream()
                .filter(this::isInScope)
                .collect(Collectors.toMap(Inquiry::getId, Function.identity()));
        List<Long> rejectedIds = inquiryIds.stream().filter(id -> !inquiryMap.containsKey(id)).distinct().toList();
        List<Long> scorableIds = inquiryIds.stream().filter(inquiryMap::containsKey).distinct().toList();

        if (scorableIds.isEmpty()) {
            return LeadScoreBatchResponse.builder()
                    .results(Collections.emptyList())
                    .totalScored(0)
                    .failedIds(rejectedIds)
                    .aiAvailable(true)
                    .build();
        }

        Optional<LeadScoreBatchResponseDto> aiResult = aiServiceClient.scoreInquiriesBatch(scorableIds);

        if (aiResult.isEmpty()) {
            log.debug("AI batch lead score unavailable for {} inquiries — returning aiAvailable=false", inquiryIds.size());
            return LeadScoreBatchResponse.builder()
                    .results(Collections.emptyList())
                    .totalScored(0)
                    .failedIds(inquiryIds)
                    .aiAvailable(false)
                    .build();
        }

        LeadScoreBatchResponseDto batchDto = aiResult.get();

        List<LeadScoreResponse> enriched = batchDto.results().stream()
                .filter(dto -> inquiryMap.containsKey(dto.inquiryId()))
                .map(dto -> buildEnrichedResponse(inquiryMap.get(dto.inquiryId()), dto))
                .collect(Collectors.toList());

        // Inquiries the AI could not score, plus those not found or outside the caller's scope
        List<Long> failedIds = new ArrayList<>(batchDto.failedIds() != null ? batchDto.failedIds() : List.of());
        failedIds.addAll(rejectedIds);

        return LeadScoreBatchResponse.builder()
                .results(enriched)
                .totalScored(batchDto.totalScored())
                .failedIds(failedIds)
                .aiAvailable(true)
                .build();
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    /** Same visibility rule as {@code InquiryServiceImpl}: the inquiry's vehicle location and its assignee. */
    private void assertInScope(Inquiry inquiry) {
        dataScopeFilter.check(scope -> scope.allowsVehicle(inquiry.getCar(), inquiry.getMotorcycle())
                && scope.allowsOwner(inquiry.getAssignedEmployee()), ResourceType.INQUIRY, inquiry.getId());
    }

    private boolean isInScope(Inquiry inquiry) {
        try {
            assertInScope(inquiry);
            return true;
        } catch (ForbiddenException e) {
            return false;
        }
    }

    private LeadScoreResponse buildEnrichedResponse(Inquiry inquiry, LeadScoreDto dto) {
        return LeadScoreResponse.builder()
                .inquiryId(inquiry.getId())
                .clientId(inquiry.getClient().getId())
                .clientName(inquiry.getClient().getName())
                .clientEmail(inquiry.getClient().getEmail())
                .inquiryType(inquiry.getInquiryType())
                .inquiryStatus(inquiry.getStatus())
                .assignedEmployeeName(resolveEmployeeName(inquiry))
                .score(dto.score())
                .priority(dto.priority())
                .breakdown(dto.breakdown())
                .cached(dto.cached())
                .scoredAt(dto.scoredAt())
                .aiAvailable(true)
                .build();
    }

    private LeadScoreResponse buildUnavailableResponse(Inquiry inquiry) {
        return LeadScoreResponse.builder()
                .inquiryId(inquiry.getId())
                .clientId(inquiry.getClient().getId())
                .clientName(inquiry.getClient().getName())
                .clientEmail(inquiry.getClient().getEmail())
                .inquiryType(inquiry.getInquiryType())
                .inquiryStatus(inquiry.getStatus())
                .assignedEmployeeName(resolveEmployeeName(inquiry))
                .score(null)
                .priority(null)
                .breakdown(null)
                .cached(false)
                .scoredAt(null)
                .aiAvailable(false)
                .build();
    }

    private String resolveEmployeeName(Inquiry inquiry) {
        if (inquiry.getAssignedEmployee() == null) {
            return null;
        }
        return inquiry.getAssignedEmployee().getName();
    }
}
