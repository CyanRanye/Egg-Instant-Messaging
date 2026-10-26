package com.im.pivot.service;

import com.im.common.result.R;
import com.im.pivot.entity.SensitiveWord;
import com.im.pivot.repository.SensitiveWordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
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
    private SensitiveWordAdminService service;

    @BeforeEach
    void setUp() {
        repository = mock(SensitiveWordRepository.class);
        sensitiveWordService = mock(SensitiveWordService.class);
        publisher = mock(SensitiveWordRefreshPublisher.class);
        service = new SensitiveWordAdminService(repository, sensitiveWordService, publisher);
    }

    @Test
    void addSavesTrimmedWordThenRefreshesAndBroadcasts() {
        when(repository.existsByWord("新敏感词")).thenReturn(false);
        when(repository.save(any(SensitiveWord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        R<SensitiveWord> result = service.add(body(" 新敏感词 ", "测试"));

        assertThat(result.getCode()).isEqualTo(R.CREATED);
        SensitiveWord saved = result.getData();
        assertThat(saved.getWord()).isEqualTo("新敏感词");
        assertThat(saved.getEnabled()).isTrue();
        verify(sensitiveWordService).reload();
        verify(publisher).publish(anyLong());
    }

    @Test
    void addRejectsDuplicateWord() {
        when(repository.existsByWord("已有词")).thenReturn(true);

        R<SensitiveWord> result = service.add(body("已有词", null));

        assertThat(result.getCode()).isEqualTo(R.CONFLICT);
        verify(repository, never()).save(any(SensitiveWord.class));
        verify(sensitiveWordService, never()).reload();
    }

    @Test
    void addRejectsBlankWord() {
        R<SensitiveWord> result = service.add(body("   ", null));

        assertThat(result.getCode()).isEqualTo(R.BAD_REQUEST);
        verify(repository, never()).save(any(SensitiveWord.class));
    }

    @Test
    void addRejectsOverlongWord() {
        R<SensitiveWord> result = service.add(body("敏".repeat(65), null));

        assertThat(result.getCode()).isEqualTo(R.BAD_REQUEST);
        verify(repository, never()).save(any(SensitiveWord.class));
    }

    @Test
    void deleteRemovesRowThenRefreshesAndBroadcasts() {
        when(repository.existsById(1L)).thenReturn(true);

        R<Void> result = service.delete(1L);

        assertThat(result.getCode()).isEqualTo(R.SUCCESS);
        verify(repository).deleteById(1L);
        verify(sensitiveWordService).reload();
        verify(publisher).publish(anyLong());
    }

    @Test
    void deleteReturnsNotFoundWhenRowMissing() {
        when(repository.existsById(1L)).thenReturn(false);

        R<Void> result = service.delete(1L);

        assertThat(result.getCode()).isEqualTo(R.NOT_FOUND);
        verify(repository, never()).deleteById(1L);
        verify(publisher, never()).publish(anyLong());
    }

    @Test
    void setEnabledRejectsDisablingLastActiveWord() {
        when(repository.findById(1L)).thenReturn(Optional.of(entity(1L, true)));
        when(repository.countByEnabledTrue()).thenReturn(1L);

        R<SensitiveWord> result = service.setEnabled(1L, false);

        assertThat(result.getCode()).isEqualTo(R.BAD_REQUEST);
        verify(repository, never()).save(any(SensitiveWord.class));
        verify(publisher, never()).publish(anyLong());
    }

    @Test
    void setEnabledUpdatesRowThenRefreshesAndBroadcasts() {
        SensitiveWord existing = entity(1L, true);
        when(repository.findById(1L)).thenReturn(Optional.of(existing));
        when(repository.countByEnabledTrue()).thenReturn(2L);
        when(repository.save(any(SensitiveWord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        R<SensitiveWord> result = service.setEnabled(1L, false);

        assertThat(result.getCode()).isEqualTo(R.SUCCESS);
        assertThat(result.getData().getEnabled()).isFalse();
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
