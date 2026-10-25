package com.im.pivot.service;

import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 好友关系缓存测试：缓存命中不查库、失效后重新查库。
 */
class ContactRelationCacheTest {

    @Test
    void cachesPositiveRelation() {
        UserRepository userRepository = mock(UserRepository.class);
        UserContactRepository contactRepository = mock(UserContactRepository.class);
        when(userRepository.existsByUsername("bob")).thenReturn(true);
        when(contactRepository.existsByUsernameAndContactUsername("alice", "bob")).thenReturn(true);

        ContactRelationCache cache = new ContactRelationCache(userRepository, contactRepository, 1000, 60);

        assertTrue(cache.isContact("alice", "bob"));
        assertTrue(cache.isContact("alice", "bob"));
        assertTrue(cache.isContact("alice", "bob"));

        verify(userRepository, times(1)).existsByUsername("bob");
        verify(contactRepository, times(1)).existsByUsernameAndContactUsername("alice", "bob");
    }

    @Test
    void invalidateForcesReload() {
        UserRepository userRepository = mock(UserRepository.class);
        UserContactRepository contactRepository = mock(UserContactRepository.class);
        when(userRepository.existsByUsername("bob")).thenReturn(true);
        when(contactRepository.existsByUsernameAndContactUsername("alice", "bob"))
                .thenReturn(true)
                .thenReturn(false);

        ContactRelationCache cache = new ContactRelationCache(userRepository, contactRepository, 1000, 60);

        assertTrue(cache.isContact("alice", "bob"));
        cache.invalidate("alice", "bob");
        assertFalse(cache.isContact("alice", "bob"));

        verify(contactRepository, times(2)).existsByUsernameAndContactUsername("alice", "bob");
    }

    @Test
    void rejectsInvalidInputsWithoutDatabaseAccess() {
        UserRepository userRepository = mock(UserRepository.class);
        UserContactRepository contactRepository = mock(UserContactRepository.class);
        ContactRelationCache cache = new ContactRelationCache(userRepository, contactRepository, 1000, 60);

        assertFalse(cache.isContact(null, "bob"));
        assertFalse(cache.isContact("alice", null));
        assertFalse(cache.isContact("alice", "alice"));
        assertFalse(cache.isContact("", "bob"));

        verify(userRepository, times(0)).existsByUsername(org.mockito.ArgumentMatchers.anyString());
        verify(contactRepository, times(0))
                .existsByUsernameAndContactUsername(org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyString());
    }
}
