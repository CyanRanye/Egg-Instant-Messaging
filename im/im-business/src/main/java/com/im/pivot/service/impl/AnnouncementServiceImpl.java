package com.im.pivot.service.impl;

import com.im.common.result.PageResult;
import com.im.pivot.dto.AnnouncementDTO;
import com.im.pivot.entity.Announcement;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.repository.AnnouncementRepository;
import com.im.pivot.service.AnnouncementService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 平台公告服务实现
 */
@Service
@RequiredArgsConstructor
public class AnnouncementServiceImpl implements AnnouncementService {

    private static final int MAX_TAG_LENGTH = 64;
    private static final int MAX_TITLE_LENGTH = 200;
    private static final int MAX_CONTENT_LENGTH = 20000;

    private final AnnouncementRepository repository;

    @Override
    public PageResult<Announcement> page(String tag, String keyword, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Sort sort = Sort.by(Sort.Direction.DESC, "publishTime")
                .and(Sort.by(Sort.Direction.DESC, "id"));
        Page<Announcement> result = repository.search(normalize(tag), normalize(keyword),
                PageRequest.of(safePage, safeSize, sort));
        return new PageResult<>(result.getContent(), result.getTotalElements(),
                result.getNumber(), result.getSize(), result.getTotalPages());
    }

    @Override
    public Announcement get(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new NotFoundException("公告不存在"));
    }

    @Override
    @Transactional
    public Announcement create(String publisher, AnnouncementDTO.Create payload) {
        if (payload == null) {
            throw new BusinessException("请求参数不能为空");
        }
        String tag = requireText(payload.tag(), "公告标签", MAX_TAG_LENGTH);
        String title = requireText(payload.title(), "公告名称", MAX_TITLE_LENGTH);
        String content = requireText(payload.content(), "公告内容", MAX_CONTENT_LENGTH);
        if (publisher == null || publisher.isBlank()) {
            throw new BusinessException("无法获取当前发布人");
        }

        Announcement entity = new Announcement();
        entity.setTag(tag);
        entity.setTitle(title);
        entity.setContent(content);
        entity.setPublisher(publisher);
        entity.setPublishTime(LocalDateTime.now());
        return repository.save(entity);
    }

    @Override
    @Transactional
    public Announcement update(AnnouncementDTO.Update payload) {
        if (payload == null || payload.id() == null) {
            throw new BusinessException("公告 ID 不能为空");
        }
        String tag = requireText(payload.tag(), "公告标签", MAX_TAG_LENGTH);
        String title = requireText(payload.title(), "公告名称", MAX_TITLE_LENGTH);
        String content = requireText(payload.content(), "公告内容", MAX_CONTENT_LENGTH);

        Announcement entity = get(payload.id());
        entity.setTag(tag);
        entity.setTitle(title);
        entity.setContent(content);
        entity.setUpdatedAt(LocalDateTime.now());
        return repository.save(entity);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        if (!repository.existsById(id)) {
            throw new NotFoundException("公告不存在");
        }
        repository.deleteById(id);
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String requireText(String value, String label, int maxLength) {
        String text = normalize(value);
        if (text == null) {
            throw new BusinessException(label + "不能为空");
        }
        if (text.length() > maxLength) {
            throw new BusinessException(label + "长度不能超过 " + maxLength + " 个字符");
        }
        return text;
    }
}
