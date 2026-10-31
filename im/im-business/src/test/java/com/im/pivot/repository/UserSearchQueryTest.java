package com.im.pivot.repository;

import com.im.pivot.entity.User;
import com.im.pivot.entity.UserContact;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link UserRepository#searchUsersByKeyword} 的查询行为验证。
 *
 * <p>重点验证两件事：
 * <ol>
 *   <li>昵称可以模糊匹配（含中文），不再只认账户号；</li>
 *   <li>昵称被写成空串时能回退匹配账户号（COALESCE(NULLIF(...)) 的兜底）。</li>
 * </ol>
 *
 * <p>整个用例跑在事务里并回滚，不会污染开发库。</p>
 */
// WebSocketConfig 需要一个真实的 Servlet 容器来注册 ServerContainer，用 MOCK 环境会启动失败
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class UserSearchQueryTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserContactRepository userContactRepository;

    @Test
    void 昵称可模糊匹配且已是好友的用户仍在结果里() {
        String tag = "s" + System.nanoTime();

        User target = newUser("q_t_" + tag, "橙子" + tag);
        User me = newUser("q_me_" + tag, "柚子" + tag);
        userRepository.save(me);
        userRepository.save(target);

        // 把 target 加成 me 的好友：旧实现会在 SQL 层把他排除掉，现在应该照常返回
        UserContact contact = new UserContact();
        contact.setUsername(me.getUsername());
        contact.setContactUsername(target.getUsername());
        userContactRepository.save(contact);

        Page<User> page = userRepository.searchUsersByKeyword("橙子" + tag, PageRequest.of(0, 20));
        List<String> usernames = page.getContent().stream().map(User::getUsername).collect(Collectors.toList());

        assertEquals(List.of(target.getUsername()), usernames,
                "按昵称应能搜到，并且不能因为已是好友被排除");
    }

    @Test
    void 昵称为空串时回退按账户号匹配() {
        String tag = "s" + System.nanoTime();
        String account = "q_blank_" + tag;

        User user = newUser(account, "");
        userRepository.save(user);

        Page<User> page = userRepository.searchUsersByKeyword(account, PageRequest.of(0, 20));
        List<String> usernames = page.getContent().stream().map(User::getUsername).collect(Collectors.toList());

        assertTrue(usernames.contains(account), "昵称为空串时应回退匹配账户号");
    }

    private User newUser(String username, String nickname) {
        User user = new User();
        user.setUsername(username);
        user.setPassword("not-a-real-hash");
        user.setNickname(nickname);
        return user;
    }
}
