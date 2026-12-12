import 'package:flutter_test/flutter_test.dart';

import 'package:eim_app/app/data/models/api_result.dart';

/// 统一响应体的成功判定。
///
/// `isOk` 只认 200/201：判宽了会把「业务失败」当成功渲染成空白页，
/// 判窄了则新增接口返回 201 时整页报错。
void main() {
  test('200 / 201 视为成功，其余一律失败', () {
    final ApiResult<String> created = ApiResult.success('data');
    expect(created.code, 200);
    expect(created.isOk, isTrue);

    final ApiResult<String> accepted = ApiResult.fail('boom', code: 201);
    expect(accepted.isOk, isTrue, reason: '201 是创建成功');

    for (final code in [400, 401, 500]) {
      expect(ApiResult.fail('boom', code: code).isOk, isFalse, reason: '$code 不是成功码');
    }
  });

  test('失败结果默认 code=-1 且不带数据', () {
    final ApiResult<String> failed = ApiResult.fail('网络异常');
    expect(failed.code, -1);
    expect(failed.message, '网络异常');
    expect(failed.data, isNull);
  });

  test('成功结果的默认文案与数据、响应头透传', () {
    final ApiResult<Map<String, Object?>> ok = ApiResult.success(
      {'id': 1},
      headers: {'set-cookie': 'refreshToken=t'},
    );
    expect(ok.message, '操作成功');
    expect(ok.data, {'id': 1});
    expect(ok.headers, {'set-cookie': 'refreshToken=t'});
  });
}
