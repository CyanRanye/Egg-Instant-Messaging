package com.im.pivot.service;

import com.im.pivot.dto.ClientPackageView;
import com.im.pivot.dto.UpdateCheckResult;
import com.im.pivot.entity.ClientPackage;
import com.im.pivot.storage.StoredObject;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 客户端安装包管理与更新检查。
 */
public interface ClientPackageService {

    List<ClientPackageView> list(String channel);

    ClientPackageView upload(String channel, String version, String notes, MultipartFile file);

    void delete(Long id);

    ClientPackageView latest(String channel);

    UpdateCheckResult checkUpdate(String channel, String currentVersion);

    ClientPackage findForDownload(Long id, String channel);

    StoredObject open(ClientPackage item);
}
