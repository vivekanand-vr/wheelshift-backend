package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.dto.response.TaskBoardResponse;
import com.wheelshiftpro.dto.response.TaskResponse;
import com.wheelshiftpro.entity.Task;
import com.wheelshiftpro.mapper.TaskMapper;
import com.wheelshiftpro.repository.TaskRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskBoardTest {

    @Mock TaskRepository taskRepository;
    @Mock TaskMapper taskMapper;

    @Mock
    private DataScopeFilter dataScopeFilter;

    @InjectMocks TaskServiceImpl taskService;

    @Test
    @DisplayName("one column per status in workflow order, with totals beyond the column size")
    @SuppressWarnings("unchecked")
    void boardColumns() {
        when(taskRepository.findAll(any(Specification.class), any(Pageable.class)))
                // Page size 1 so PageImpl keeps the given total (it recomputes it when content fits the page)
                .thenAnswer(inv -> new PageImpl<>(List.of(new Task()), PageRequest.of(0, 1), 7));
        when(taskMapper.toResponseList(anyList())).thenReturn(List.of(TaskResponse.builder().id(1L).build()));

        TaskBoardResponse board = taskService.getTaskBoard(null, null, 50, 10);

        assertThat(board.getColumns()).containsOnlyKeys("TODO", "IN_PROGRESS", "REVIEW", "DONE");
        assertThat(board.getColumns().keySet()).containsExactly("TODO", "IN_PROGRESS", "REVIEW", "DONE");
        assertThat(board.getTotals()).containsEntry("TODO", 7L).containsEntry("DONE", 7L);
        assertThat(board.getColumnLimit()).isEqualTo(50);
        assertThat(board.getDoneLimit()).isEqualTo(10);

        ArgumentCaptor<Pageable> pages = ArgumentCaptor.forClass(Pageable.class);
        verify(taskRepository, times(4)).findAll(any(Specification.class), pages.capture());
        List<Pageable> captured = pages.getAllValues();
        assertThat(captured.get(0).getPageSize()).isEqualTo(50);
        assertThat(captured.get(0).getSort().getOrderFor("dueDate").getDirection()).isEqualTo(Sort.Direction.ASC);
        assertThat(captured.get(3).getPageSize()).isEqualTo(10);
        assertThat(captured.get(3).getSort().getOrderFor("updatedAt").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    @DisplayName("limits are clamped (open 1..200, done 0..100)")
    @SuppressWarnings("unchecked")
    void limitsClamped() {
        when(taskRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenAnswer(inv -> new PageImpl<>(List.<Task>of(), inv.getArgument(1), 0));
        when(taskRepository.count(any(Specification.class))).thenReturn(3L);
        when(taskMapper.toResponseList(anyList())).thenReturn(List.of());

        TaskBoardResponse board = taskService.getTaskBoard(null, null, 10_000, 0);

        assertThat(board.getColumnLimit()).isEqualTo(200);
        assertThat(board.getDoneLimit()).isZero();
        assertThat(board.getColumns().get("DONE")).isEmpty();
        assertThat(board.getTotals()).containsEntry("DONE", 3L);
    }
}
