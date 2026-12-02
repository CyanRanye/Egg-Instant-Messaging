import 'package:image_picker/image_picker.dart';

import '../data/models/api_result.dart';
import '../data/services/avatar_store.dart';
import '../data/services/profile_service.dart';

/// 从相册选一张图并上传为当前用户头像。
///
/// - 返回 `null`：用户取消选择，无需提示。
/// - 返回失败结果：选图或上传失败，调用方负责提示。
/// - 返回成功结果：`data` 为新的头像文件名，[AvatarStore] 已同步更新。
Future<ApiResult<String>?> pickAndUploadAvatar() async {
  XFile? picked;
  try {
    picked = await ImagePicker().pickImage(
      source: ImageSource.gallery,
      maxWidth: 640,
      maxHeight: 640,
      imageQuality: 90,
    );
  } catch (e) {
    return ApiResult.fail('无法打开相册：$e');
  }
  if (picked == null) return null;

  final result = await ProfileService().uploadAvatar(picked.path);
  if (result.isOk && result.data != null && result.data!.isNotEmpty) {
    await AvatarStore.instance.applyAvatar(result.data!);
  }
  return result;
}
