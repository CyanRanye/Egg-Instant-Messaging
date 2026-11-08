package com.im.pivot.service;

import com.im.pivot.dto.PlazaDTO;
import com.im.pivot.entity.PlazaPost;
import com.im.pivot.repository.PlazaCommentRepository;
import com.im.pivot.repository.PlazaPostRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.impl.PlazaServiceImpl;
import com.im.pivot.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 广场列表查询路由：无关键字时不得再走带 LIKE 的查询，有关键字时才走关键字版本。
 */
class PlazaPostQueryTest {

    private static final String VIEWER = "alice";

    private final UserRepository userRepository = mock(UserRepository.class);
    private final UserContactRepository userContactRepository = mock(UserContactRepository.class);
    private final PlazaPostRepository plazaPostRepository = mock(PlazaPostRepository.class);
    private final PlazaCommentRepository plazaCommentRepository = mock(PlazaCommentRepository.class);
    private final SensitiveWordService sensitiveWordService = mock(SensitiveWordService.class);
    private final IpRegionService ipRegionService = mock(IpRegionService.class);
    private final ObjectStorageService storage = mock(ObjectStorageService.class);

    private PlazaServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new PlazaServiceImpl(
                userRepository,
                userContactRepository,
                plazaPostRepository,
                plazaCommentRepository,
                sensitiveWordService,
                ipRegionService,
                storage);
        when(userRepository.existsByUsername(VIEWER)).thenReturn(true);
        when(userRepository.findByUsernameIn(anyList())).thenReturn(List.of());
    }

    @Test
    void 广场无关键字走无LIKE查询() {
        when(plazaPostRepository.findPublicPostsWithoutKeyword(any(Pageable.class)))
                .thenReturn(page());

        service.listPosts(VIEWER, new PlazaDTO.PostsQuery("square", null, null, 1, 10));

        verify(plazaPostRepository, times(1)).findPublicPostsWithoutKeyword(any(Pageable.class));
        verify(plazaPostRepository, never()).searchPublicPosts(any(), any(Pageable.class));
    }

    @Test
    void 广场有关键字走LIKE查询() {
        when(plazaPostRepository.searchPublicPosts(eq("%cat%"), any(Pageable.class)))
                .thenReturn(page());

        service.listPosts(VIEWER, new PlazaDTO.PostsQuery("square", null, "Cat", 1, 10));

        verify(plazaPostRepository, times(1)).searchPublicPosts(eq("%cat%"), any(Pageable.class));
        verify(plazaPostRepository, never()).findPublicPostsWithoutKeyword(any(Pageable.class));
    }

    @Test
    void 我的帖子无关键字走无LIKE查询() {
        when(plazaPostRepository.findPostsByAuthorWithoutKeyword(eq(VIEWER), any(), any(Pageable.class)))
                .thenReturn(page());

        service.listPosts(VIEWER, new PlazaDTO.PostsQuery("mine", null, "   ", 1, 10));

        // 空白关键字等价于无关键字
        verify(plazaPostRepository, times(1))
                .findPostsByAuthorWithoutKeyword(eq(VIEWER), any(), any(Pageable.class));
        verify(plazaPostRepository, never()).searchPostsByAuthor(any(), any(), any(), any(Pageable.class));
    }

    @Test
    void 好友聚合无关键字走无LIKE查询() {
        when(plazaPostRepository.findFriendFeedWithoutKeyword(eq(VIEWER), any(), any(Pageable.class)))
                .thenReturn(page());

        service.listPosts(VIEWER, new PlazaDTO.PostsQuery("friends", null, null, 1, 10));

        verify(plazaPostRepository, times(1))
                .findFriendFeedWithoutKeyword(eq(VIEWER), any(), any(Pageable.class));
        verify(plazaPostRepository, never()).searchFriendFeed(any(), any(), any(), any(Pageable.class));
    }

    @Test
    void 指定好友无关键字走无LIKE查询() {
        when(userContactRepository.existsByUsernameAndContactUsername(VIEWER, "bob")).thenReturn(true);
        when(plazaPostRepository.findPostsByAuthorWithoutKeyword(eq("bob"), any(), any(Pageable.class)))
                .thenReturn(page());

        service.listPosts(VIEWER, new PlazaDTO.PostsQuery("friends", "bob", null, 1, 10));

        verify(plazaPostRepository, times(1))
                .findPostsByAuthorWithoutKeyword(eq("bob"), any(), any(Pageable.class));
        verify(plazaPostRepository, never()).searchPostsByAuthor(any(), any(), any(), any(Pageable.class));
    }

    private static Page<PlazaPost> page() {
        PlazaPost post = new PlazaPost();
        post.setId(1L);
        post.setUserId(1L);
        post.setUsername("bob");
        post.setNickname("Bob");
        post.setVisibility(PlazaPost.VISIBILITY_PUBLIC);
        post.setCommentCount(0);
        post.setCreatedAt(LocalDateTime.now());
        return new PageImpl<>(List.of(post), PageRequest.of(0, 10), 1);
    }
}
