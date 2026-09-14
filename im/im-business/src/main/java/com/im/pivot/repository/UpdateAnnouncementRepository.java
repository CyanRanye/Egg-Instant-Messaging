package com.im.pivot.repository;

import com.im.pivot.entity.UpdateAnnouncement;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * EC社区更新公告数据访问
 */
public interface UpdateAnnouncementRepository extends JpaRepository<UpdateAnnouncement, Long> {
}
