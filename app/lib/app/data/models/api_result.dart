class ApiResult<T> {
  final int code;
  final String message;
  final T? data;
  final Map<String, String>? headers;

  const ApiResult._({
    required this.code,
    required this.message,
    required this.data,
    this.headers,
  });

  factory ApiResult.success(
    T? data, {
    String message = '操作成功',
    Map<String, String>? headers,
  }) {
    return ApiResult._(
      code: 200,
      message: message,
      data: data,
      headers: headers,
    );
  }

  factory ApiResult.fail(
    String message, {
    int code = -1,
    Map<String, String>? headers,
  }) {
    return ApiResult._(
      code: code,
      message: message,
      data: null,
      headers: headers,
    );
  }

  bool get isOk => code == 200 || code == 201;
}
