package com.im.pivot.repository;

import com.im.pivot.entity.ClientPackage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ClientPackageRepository extends JpaRepository<ClientPackage, Long> {

    List<ClientPackage> findByChannelOrderByCreatedAtDescIdDesc(String channel);

    List<ClientPackage> findAllByOrderByChannelAscCreatedAtDescIdDesc();

    Optional<ClientPackage> findByChannelAndVersion(String channel, String version);

    Optional<ClientPackage> findByObjectKey(String objectKey);

    List<ClientPackage> findByObjectKeyStartingWith(String prefix);
}
