package com.im.pivot.service;

import com.im.pivot.service.impl.SensitiveWordAdminServiceImpl;

import com.im.pivot.entity.SensitiveWord;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ConflictException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.repository.SensitiveWordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 敏感词管理端写库 + 刷新广播逻辑单测
 */
class SensitiveWordAdminServiceTest {

    private SensitiveWordRepository repository;
    private SensitiveWordService sensitiveWordService;
    private SensitiveWordRefreshPublisher publisher;
    private AdminUserService adminUserService;
    private SensitiveWordAdminService service;

    @BeforeEach
    void setUp() {
        repository = mock(SensitiveWordRepository.class);
        sensitiveWordService = mock(SensitiveWordService.class);
        publisher = mock(SensitiveWordRefreshPublisher.class);
        adminUserService = mock(AdminUserService.class);
        service = new SensitiveWordAdminServiceImpl(repository, sensitiveWordService, publisher, adminUserService);
    }

    @Test
    void addSavesTrimmedWordThenRefreshesAndBroadcasts() {
        when(repository.existsByWord("新敏感词")).thenReturn(false);
        when(repository.save(any(SensitiveWord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        SensitiveWord saved = service.add(body(" 新敏感词 ", "测试"));

        assertThat(saved.getWord()).isEqualTo("新敏感词");
        assertThat(saved.getEnabled()).isTrue();
        verify(sensitiveWordService).reload();
        verify(publisher).publish(anyLong());
    }

    @Test
    void addRejectsDuplicateWord() {
        when(repository.existsByWord("已有词")).thenReturn(true);

        assertThatThrownBy(() -> service.add(body("已有词", null)))
                .isInstanceOf(ConflictException.class);
        verify(repository, never()).save(any(SensitiveWord.class));
        verify(sensitiveWordService, never()).reload();
    }

    @Test
    void addRejectsBlankWord() {
        assertThatThrownBy(() -> service.add(body("   ", null)))
                .isInstanceOf(BusinessException.class);
        verify(repository, never()).save(any(SensitiveWord.class));
    }

    @Test
    void addRejectsOverlongWord() {
        assertThatThrownBy(() -> service.add(body("敏".repeat(65), null)))
                .isInstanceOf(BusinessException.class);
        verify(repository, never()).save(any(SensitiveWord.class));
    }

    @Test
    void deleteRemovesRowThenRefreshesAndBroadcasts() {
        when(repository.existsById(1L)).thenReturn(true);

        service.delete(1L);

        verify(repository).deleteById(1L);
        verify(sensitiveWordService).reload();
        verify(publisher).publish(anyLong());
    }

    @Test
    void deleteReturnsNotFoundWhenRowMissing() {
        when(repository.existsById(1L)).thenReturn(false);

        assertThatThrownBy(() -> service.delete(1L))
                .isInstanceOf(NotFoundException.class);
        verify(repository, never()).deleteById(1L);
        verify(publisher, never()).publish(anyLong());
    }

    @Test
    void setEnabledRejectsDisablingLastActiveWord() {
        when(repository.findById(1L)).thenReturn(Optional.of(entity(1L, true)));
        when(repository.countByEnabledTrue()).thenReturn(1L);

        assertThatThrownBy(() -> service.setEnabled(1L, false))
                .isInstanceOf(BusinessException.class);
        verify(repository, never()).save(any(SensitiveWord.class));
        verify(publisher, never()).publish(anyLong());
    }

    @Test
    void setEnabledUpdatesRowThenRefreshesAndBroadcasts() {
        SensitiveWord existing = entity(1L, true);
        when(repository.findById(1L)).thenReturn(Optional.of(existing));
        when(repository.countByEnabledTrue()).thenReturn(2L);
        when(repository.save(any(SensitiveWord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        SensitiveWord saved = service.setEnabled(1L, false);

        assertThat(saved.getEnabled()).isFalse();
        verify(sensitiveWordService).reload();
        verify(publisher).publish(anyLong());
    }

    @Test
    void pageClampsSizeToPreventFullTableScan() {
        when(repository.findAll(any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(org.springframework.data.domain.Page.empty());

        service.page(-1, 10_000);

        org.mockito.ArgumentCaptor<org.springframework.data.domain.Pageable> captor =
                org.mockito.ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
        verify(repository).findAll(captor.capture());
        assertThat(captor.getValue().getPageNumber()).isZero();
        assertThat(captor.getValue().getPageSize()).isEqualTo(100);
    }

    private static SensitiveWord body(String word, String remark) {
        SensitiveWord entity = new SensitiveWord();
        entity.setWord(word);
        entity.setRemark(remark);
        return entity;
    }

    private static SensitiveWord entity(Long id, boolean enabled) {
        SensitiveWord entity = new SensitiveWord();
        entity.setId(id);
        entity.setWord("已有词");
        entity.setEnabled(enabled);
        return entity;
    }
}

