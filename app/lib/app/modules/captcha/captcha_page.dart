import 'dart:convert';

import 'package:get/get.dart';
import 'package:material_ui/material_ui.dart';

import '../../data/services/captcha_service.dart';
import '../../theme/app_theme.dart';

/// 登录图形验证码页：展示服务端图片，用户输入后把 captchaId + code 带回登录页。
class CaptchaPage extends StatefulWidget {
  const CaptchaPage({super.key});

  @override
  State<CaptchaPage> createState() => _CaptchaPageState();
}

class _CaptchaPageState extends State<CaptchaPage> {
  final TextEditingController _codeCtrl = TextEditingController();
  CaptchaImage? _image;
  bool _loading = false;
  String _message = '';

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _codeCtrl.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _message = '';
    });
    final result = await CaptchaService.instance.image();
    if (!mounted) return;
    setState(() {
      _loading = false;
      if (result.isOk && result.data != null) {
        _image = result.data;
        _codeCtrl.clear();
      } else {
        _image = null;
        _message = result.message.isEmpty ? '验证码加载失败' : result.message;
      }
    });
  }

  void _submit() {
    final image = _image;
    final code = _codeCtrl.text.trim();
    if (image == null || code.isEmpty) {
      setState(() => _message = '请输入验证码');
      return;
    }
    Get.back<CaptchaResult>(result: CaptchaResult(captchaId: image.captchaId, code: code));
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(title: const Text('安全验证')),
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(20),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const Text(
                '请输入下方图片中的字符（不区分大小写）',
                style: TextStyle(fontSize: 14, color: AppTheme.textSecondary),
              ),
              const SizedBox(height: 20),
              Center(
                child: GestureDetector(
                  onTap: _loading ? null : _load,
                  child: Container(
                    width: 180,
                    height: 60,
                    decoration: BoxDecoration(
                      color: AppTheme.surface,
                      borderRadius: BorderRadius.circular(8),
                      border: Border.all(color: AppTheme.divider),
                    ),
                    clipBehavior: Clip.antiAlias,
                    child: _loading || _image == null
                        ? const Center(child: CircularProgressIndicator())
                        : Image.memory(
                            base64Decode(_image!.image),
                            fit: BoxFit.fill,
                            width: 180,
                            height: 60,
                          ),
                  ),
                ),
              ),
              const SizedBox(height: 8),
              const Text(
                '点击图片可换一张',
                textAlign: TextAlign.center,
                style: TextStyle(fontSize: 11, color: AppTheme.textSecondary),
              ),
              const SizedBox(height: 20),
              TextField(
                controller: _codeCtrl,
                maxLength: 8,
                textCapitalization: TextCapitalization.characters,
                decoration: const InputDecoration(
                  labelText: '验证码',
                  border: OutlineInputBorder(),
                  counterText: '',
                ),
                onSubmitted: (_) => _submit(),
              ),
              if (_message.isNotEmpty) ...[
                const SizedBox(height: 10),
                Text(
                  _message,
                  style: const TextStyle(fontSize: 12, color: Color(0xFFB0454A)),
                ),
              ],
              const SizedBox(height: 20),
              ElevatedButton(
                onPressed: _loading ? null : _submit,
                child: const Text('确认'),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
