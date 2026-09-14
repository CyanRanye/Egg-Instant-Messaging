"""
Vue SFC 模板绑定静态检查
============================================================
检测「模板里使用了、但 <script setup> 顶层没有定义」的标识符。

为什么需要它
------------------------------------------------------------
Vue 模板编译期不会报未定义变量，只在运行时抛：
    [Vue warn]: Property "xxx" was accessed during render but is
    not defined on instance.
紧接着 **整棵子树的渲染会中断** —— 表现为「页面空白 / 列表不显示」，
而不是一条清晰的报错。加上 APP 端 WebView 里没有 DevTools，
这类 bug 极难定位。

典型触发场景：从 composable 取成员时漏写了名字
    const { a, b } = useXxx()   // 模板里用了 c
    → 渲染失败，但构建完全通过

用法
------------------------------------------------------------
    python scripts/check-vue-bindings.py                # 默认扫 src/views/APP
    python scripts/check-vue-bindings.py src/views      # 指定目录
    python scripts/check-vue-bindings.py src/views/APP/AppMain.vue   # 指定文件

退出码：发现缺失返回 1（可用于 CI / 提交前检查）
"""

import os
import re
import sys

BUILTIN = set("""
true false null undefined new typeof in of if else return
item index key length value
Math Date JSON String Number Object Array Boolean
parseInt parseFloat isNaN console window document localStorage
$event $slots $attrs $refs $props
""".split())


def extract_template(src):
    m = re.search(r"<template>(.*?)</template>", src, re.S)
    return m.group(1) if m else ""


def extract_script(src):
    m = re.search(r"<script setup>(.*?)</script>", src, re.S)
    return m.group(1) if m else ""


def template_identifiers(tpl):
    exprs = []
    exprs += re.findall(r"\{\{(.*?)\}\}", tpl, re.S)
    exprs += re.findall(
        r'(?:v-if|v-else-if|v-show|v-for|:[\w\-]+|@[\w\-]+(?:\.[\w]+)*)="([^"]*)"',
        tpl,
    )
    exprs += re.findall(r"v-model(?:\.[\w]+)*=\"([^\"]*)\"", tpl)

    # v-for 的局部变量
    local = set()
    for v in re.findall(r'v-for="\(?([\w\s,]+)\)?\s+in\s', tpl):
        for name in re.split(r"[,\s]+", v.strip()):
            if name:
                local.add(name)

    ids = set()
    for e in exprs:
        # 内联对象字面量里的键不是变量引用：{ background: item.color }
        # 在处理前先把「键:」形式剥掉（仅限置于 { 或 , 之后的标识符）
        e = re.sub(r"(?<=[{,])\s*([A-Za-z_]\w*)\s*:", r" ", e)
        e = re.sub(r"'[^']*'", "", e)
        e = re.sub(r'"[^"]*"', "", e)
        e = re.sub(r"`[^`]*`", "", e)
        for m in re.findall(r"(?<![\w.$])([A-Za-z_]\w*)", e):
            ids.add(m)
    return ids - BUILTIN - local


def props_defined(script):
    """defineProps 声明的 prop 名（模板里可直接用）"""
    names = set()
    m = re.search(r"defineProps\s*\(\s*\{(.*?)\n\s*\}\s*\)", script, re.S)
    if not m:
        m = re.search(r"defineProps\(\s*\{(.*?)\}\s*\)", script, re.S)
    if m:
        for n in re.findall(r"([A-Za-z_]\w*)\s*:", m.group(1)):
            names.add(n)
    # defineProps(['a', 'b']) 形式
    m2 = re.search(r"defineProps\(\s*\[([^\]]*)\]\s*\)", script)
    if m2:
        for n in m2.group(1).split(","):
            n = n.strip().strip("'\"")
            if n:
                names.add(n)
    return names


def script_defined(script):
    names = set()
    names |= set(re.findall(r"(?:const|let|var|function)\s+([A-Za-z_]\w*)", script))
    # 解构 const { a, b } = x
    for grp in re.findall(r"(?:const|let|var)\s*\{([^}]*)\}\s*=", script, re.S):
        for n in grp.split(","):
            n = n.strip()
            if not n:
                continue
            n = n.split(":")[-1].strip()
            n = n.split("=")[0].strip()
            if re.fullmatch(r"[A-Za-z_]\w*", n):
                names.add(n)
    # import { a, b } from
    for grp in re.findall(r"import\s*\{([^}]*)\}\s*from", script, re.S):
        for n in grp.split(","):
            n = n.strip()
            if not n:
                continue
            n = n.split(" as ")[-1].strip()
            if n:
                names.add(n)
    # import X from
    names |= set(re.findall(r"import\s+([A-Za-z_]\w*)\s+from", script))
    # 解构 const [a, b] = x
    for grp in re.findall(r"(?:const|let|var)\s*\[([^\]]*)\]\s*=", script):
        for n in grp.split(","):
            n = n.strip()
            if re.fullmatch(r"[A-Za-z_]\w*", n):
                names.add(n)
    return names


DEFAULT_TARGET = "src/views/APP"


def collect_files(targets):
    files = []
    for t in targets:
        if os.path.isfile(t):
            files.append(t)
        elif os.path.isdir(t):
            for root, _dirs, names in os.walk(t):
                for n in names:
                    if n.endswith(".vue"):
                        files.append(os.path.join(root, n))
        else:
            print(f"[跳过] 路径不存在: {t}")
    return sorted(files)


def main():
    targets = sys.argv[1:] or [DEFAULT_TARGET]
    files = collect_files(targets)
    if not files:
        print("没有找到 .vue 文件")
        return 0

    bad = 0
    for f in files:
        try:
            src = open(f, encoding="utf-8").read()
        except OSError as e:
            print(f"=== {f} === (读取失败: {e})")
            continue

        tpl = extract_template(src)
        script = extract_script(src)
        if not script:
            continue  # 没有 script setup（如纯模板组件），跳过

        used = template_identifiers(tpl)
        defined = script_defined(script) | props_defined(script)
        missing = sorted(used - defined)

        if missing:
            bad += 1
            print(f"!! {f}")
            for n in missing:
                print(f"     - {n}")

    print()
    if bad:
        print(f"发现 {bad} 个文件存在模板未定义变量（会导致渲染中断）")
        return 1
    print(f"检查通过：{len(files)} 个文件均无模板未定义变量")
    return 0


if __name__ == "__main__":
    sys.exit(main())
