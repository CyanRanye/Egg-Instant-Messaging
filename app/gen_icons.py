# -*- coding: utf-8 -*-
"""
生成 Android APP 图标资源（v2）

源图说明：im/uploads/..._头像.png 实际是 JPEG（640x640，白底），
扩展名有误但内容可用。

v2 相比 v1 的改进：
  - 原图是白底方图，之前直接叠加会导致「白方块压黄底」的突兀感
  - 改为：把白底直接作为图标底色，不再用独立背景色，视觉更统一
  - 图案按长边缩放，避免因原图偏扁而显得过小

Android 自适应图标规范：
  - 总尺寸 108dp，安全区为中间约 72dp（66%），超出会被系统裁掉
  - 前景层图案控制在安全区内

各密度位图尺寸：
  mdpi 48/108, hdpi 72/162, xhdpi 96/216, xxhdpi 144/324, xxxhdpi 192/432
"""
import os
from PIL import Image

SRC = r"C:\Users\R9000P\Documents\EggEcology\EIM\im\uploads\1462bd72-2e42-4f35-b7bb-39d47630f39e_头像.png"
RES = r"C:\Users\R9000P\Documents\EggEcology\EIM\app\app\src\main\res"

DENSITIES = {
    "mipmap-mdpi":    (48, 108),
    "mipmap-hdpi":    (72, 162),
    "mipmap-xhdpi":   (96, 216),
    "mipmap-xxhdpi":  (144, 324),
    "mipmap-xxxhdpi": (192, 432),
}

# 图标底色：与原图白底一致，保证无缝融合
BG_COLOR = (255, 255, 255, 255)


def load_and_trim():
    """
    载入源图，裁掉四周多余白边，保留少量留白。
    注意：不裁太紧，否则图案会显得顶边。
    """
    img = Image.open(SRC).convert("RGBA")
    w, h = img.size
    print("源图: {}x{}".format(w, h))

    gray = img.convert("RGB").convert("L")
    mask = gray.point(lambda p: 255 if p < 245 else 0)
    bbox = mask.getbbox()
    if bbox:
        left, top, right, bottom = bbox
        # 向外扩一点，保留呼吸感
        pad_x = int((right - left) * 0.10)
        pad_y = int((bottom - top) * 0.10)
        left = max(0, left - pad_x)
        top = max(0, top - pad_y)
        right = min(w, right + pad_x)
        bottom = min(h, bottom + pad_y)
        img = img.crop((left, top, right, bottom))
        print("  裁边后: {}x{}".format(img.size[0], img.size[1]))
    return img


def fit_into(img, canvas_size, fill_ratio):
    """
    把图案按「长边」缩放到 fill_ratio 比例，居中贴到正方形画布。
    按长边缩放可保证图案充分占满，不会被压小。
    """
    w, h = img.size
    long_side = max(w, h)
    scale = (canvas_size * fill_ratio) / long_side
    new_w = max(1, int(round(w * scale)))
    new_h = max(1, int(round(h * scale)))
    resized = img.resize((new_w, new_h), Image.LANCZOS)

    canvas = Image.new("RGBA", (canvas_size, canvas_size), BG_COLOR)
    offset = ((canvas_size - new_w) // 2, (canvas_size - new_h) // 2)
    canvas.paste(resized, offset, resized)
    return canvas


def make_legacy(img, size):
    """
    传统图标：方形白底 + 图案完整居中。

    关键取舍：原图偏扁（约 1.53:1），必须保证图案**完整不被裁切**，
    否则纸箱两侧的「耳朵」会被切掉。因此按长边适配画布。
    """
    w, h = img.size
    long_side = max(w, h)
    # 长边占画布 94%，保证完整且留少量边距
    scale = (size * 0.94) / long_side
    new_w = max(1, int(round(w * scale)))
    new_h = max(1, int(round(h * scale)))
    resized = img.resize((new_w, new_h), Image.LANCZOS)

    canvas = Image.new("RGBA", (size, size), BG_COLOR)
    offset = ((size - new_w) // 2, (size - new_h) // 2)
    canvas.paste(resized, offset, resized)
    return canvas


def make_foreground(img, size):
    """
    自适应图标前景：透明画布，图案完整且尽量饱满。

    自适应图标安全区为画布直径的 66%（即 108dp 中约 72dp）。
    原图偏扁，且纸箱两侧的「耳朵」不能被裁掉，因此：
      - 横向（长边）允许顶到安全区边缘，取安全区的 100%
      - 纵向自然留白，保证图案完整
    这样在方形 / 圆形裁剪下都不会切到主体。
    """
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    w, h = img.size
    long_side = max(w, h)
    # 长边占满安全区（66%）
    scale = (size * 0.66) / long_side
    new_w = max(1, int(round(w * scale)))
    new_h = max(1, int(round(h * scale)))
    resized = img.resize((new_w, new_h), Image.LANCZOS)

    offset = ((size - new_w) // 2, (size - new_h) // 2)
    canvas.paste(resized, offset, resized)
    return canvas


def make_background(size):
    """自适应图标背景：纯白铺满"""
    return Image.new("RGBA", (size, size), BG_COLOR)


def main():
    src = load_and_trim()

    for folder, (legacy_size, fg_size) in DENSITIES.items():
        out_dir = os.path.join(RES, folder)
        os.makedirs(out_dir, exist_ok=True)

        legacy = make_legacy(src, legacy_size)
        legacy.save(os.path.join(out_dir, "ic_launcher.png"), "PNG", optimize=True)
        legacy.save(os.path.join(out_dir, "ic_launcher_round.png"), "PNG", optimize=True)

        fg = make_foreground(src, fg_size)
        fg.save(os.path.join(out_dir, "ic_launcher_foreground.png"), "PNG", optimize=True)

        bg = make_background(fg_size)
        bg.save(os.path.join(out_dir, "ic_launcher_background.png"), "PNG", optimize=True)

        print("  {}  完成 (legacy {} / fg {})".format(folder, legacy_size, fg_size))

    print("\n图标资源生成完成")


if __name__ == "__main__":
    main()
