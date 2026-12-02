import 'package:material_ui/material_ui.dart';

import '../../../theme/app_theme.dart';
import '../profile_meta.dart';

/// 等级头衔一览（与 Web 端 showLevelTitlesModal 一致）。
Future<void> showLevelTitlesSheet(BuildContext context, int currentLevel) {
  return showModalBottomSheet<void>(
    context: context,
    backgroundColor: Colors.transparent,
    builder: (_) => _LevelTitlesSheet(currentLevel: currentLevel),
  );
}

class _LevelTitlesSheet extends StatelessWidget {
  const _LevelTitlesSheet({required this.currentLevel});

  final int currentLevel;

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.vertical(top: Radius.circular(18)),
      ),
      clipBehavior: Clip.antiAlias,
      padding: const EdgeInsets.fromLTRB(18, 10, 18, 22),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 36,
            height: 4,
            margin: const EdgeInsets.only(bottom: 14),
            decoration: BoxDecoration(
              color: const Color(0xFFE2E8F0),
              borderRadius: BorderRadius.circular(2),
            ),
          ),
          Row(
            children: [
              const Icon(
                Icons.workspace_premium_outlined,
                size: 17,
                color: AppTheme.primary,
              ),
              const SizedBox(width: 7),
              const Text(
                '等级头衔一览',
                style: TextStyle(
                  fontSize: 15,
                  fontWeight: FontWeight.w600,
                  color: AppTheme.textPrimary,
                ),
              ),
            ],
          ),
          const SizedBox(height: 14),
          GridView.builder(
            shrinkWrap: true,
            physics: const NeverScrollableScrollPhysics(),
            padding: EdgeInsets.zero,
            gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: 2,
              crossAxisSpacing: 10,
              mainAxisSpacing: 10,
              childAspectRatio: 2.6,
            ),
            itemCount: kLevelTitles.length,
            itemBuilder: (context, index) {
              final title = kLevelTitles[index];
              final isCurrent = currentLevel == title.level;
              final locked = currentLevel < title.level;
              return Opacity(
                opacity: locked ? 0.45 : 1,
                child: Container(
                  padding: const EdgeInsets.symmetric(horizontal: 12),
                  decoration: BoxDecoration(
                    color: title.color.withValues(alpha: 0.08),
                    borderRadius: BorderRadius.circular(12),
                    border: Border.all(
                      color: title.color.withValues(
                        alpha: isCurrent ? 0.55 : 0.24,
                      ),
                      width: isCurrent ? 1.5 : 1,
                    ),
                  ),
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Text(
                            'LV${title.level}',
                            style: TextStyle(
                              fontSize: 10.5,
                              fontWeight: FontWeight.w700,
                              color: title.color,
                            ),
                          ),
                          const SizedBox(width: 6),
                          Text(
                            isCurrent
                                ? '当前'
                                : (currentLevel > title.level ? '已解锁' : '未解锁'),
                            style: const TextStyle(
                              fontSize: 9.5,
                              color: Color(0xFFA6B2C6),
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 2),
                      Text(
                        title.name,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 12.5,
                          fontWeight: FontWeight.w600,
                          color: AppTheme.textPrimary,
                        ),
                      ),
                    ],
                  ),
                ),
              );
            },
          ),
        ],
      ),
    );
  }
}
