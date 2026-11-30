/**
 * 输入模拟器模块
 * 持久化 PowerShell 进程，消除每次调用启动进程的开销
 * 使用 SendInput API 替代已弃用的 mouse_event/keybd_event
 * 鼠标移动智能去重 + 合并发送（最多保留一个待发位置），避免队列无界增长
 * 进程崩溃自动恢复，命令超时只重建“自己那一代”进程
 * 支持 release_all：断开/失焦/退出时释放所有按下的按键与鼠标按钮
 * 协议：stdin 发送 JSON 命令，stdout 返回 JSON 响应，以换行符分隔
 * 无 id 的命令（鼠标移动/滚轮）不回帧，减少一半序列化开销
 */
'use strict';

const { spawn } = require('child_process');
const path = require('path');
const os = require('os');
const fs = require('fs');
const rcMetrics = require('./lib/rc-metrics'); // RC-METRICS

const CMD_TIMEOUT = 3000;          // 单条命令超时
const RELEASE_TIMEOUT = 1500;      // release_all 超时
const MOVE_FLUSH_INTERVAL = 8;     // 鼠标移动合并窗口（约 125Hz）
const MAX_SCROLL_STEPS = 20;       // 单次滚轮最多补发的格数，防止大 delta 造成跳跃

/** 扩展键：这些小键盘/方向/编辑键必须带 KEYEVENTF_EXTENDEDKEY，否则部分应用会识别成小键盘数字 */
const EXTENDED_VKS = new Set([
    0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, // PgUp PgDn Home End ← ↑ → ↓
    0x2C, 0x2D, 0x2E,                               // PrintScreen Insert Delete
    0x5B, 0x5C, 0x5D,                               // LWin RWin Apps
    0x6F, 0x90, 0xA3, 0xA5                          // 小键盘 /、NumLock、右 Ctrl、右 Alt
]);

const VK_MAP = {
    'backspace': 0x08, 'tab': 0x09, 'enter': 0x0D,
    'shift': 0x10, 'control': 0x11, 'alt': 0x12, 'menu': 0x12,
    'pause': 0x13, 'capslock': 0x14,
    'escape': 0x1B, 'space': 0x20, 'pageup': 0x21,
    'pagedown': 0x22, 'end': 0x23, 'home': 0x24,
    'left': 0x25, 'up': 0x26, 'right': 0x27, 'down': 0x28,
    'printscreen': 0x2C, 'insert': 0x2D, 'delete': 0x2E,
    'meta': 0x5B, 'win': 0x5B, 'command': 0x5B, 'os': 0x5B,
    '0': 0x30, '1': 0x31, '2': 0x32, '3': 0x33, '4': 0x34,
    '5': 0x35, '6': 0x36, '7': 0x37, '8': 0x38, '9': 0x39,
    'a': 0x41, 'b': 0x42, 'c': 0x43, 'd': 0x44, 'e': 0x45,
    'f': 0x46, 'g': 0x47, 'h': 0x48, 'i': 0x49, 'j': 0x4A,
    'k': 0x4B, 'l': 0x4C, 'm': 0x4D, 'n': 0x4E, 'o': 0x4F,
    'p': 0x50, 'q': 0x51, 'r': 0x52, 's': 0x53, 't': 0x54,
    'u': 0x55, 'v': 0x56, 'w': 0x57, 'x': 0x58, 'y': 0x59,
    'z': 0x5A, 'numlock': 0x90, 'scrolllock': 0x91,
    'f1': 0x70, 'f2': 0x71, 'f3': 0x72, 'f4': 0x73,
    'f5': 0x74, 'f6': 0x75, 'f7': 0x76, 'f8': 0x77,
    'f9': 0x78, 'f10': 0x79, 'f11': 0x7A, 'f12': 0x7B,
    ';': 0xBA, '=': 0xBB, ',': 0xBC, '-': 0xBD, '.': 0xBE,
    '/': 0xBF, '`': 0xC0, '[': 0xDB, '\\': 0xDC, ']': 0xDD, "'": 0xDE,
    // 需要 Shift 的符号：直接映射到对应 OEM 键，由调用方同时按住 Shift
    '!': 0x31, '"': 0xDE, '#': 0x33, '$': 0x34, '%': 0x35, '&': 0x36,
    '(': 0x39, ')': 0x30, '*': 0x38, '+': 0xBB, ':': 0xBA, '<': 0xBC,
    '>': 0xBE, '?': 0xBF, '@': 0x32, '^': 0x36, '_': 0xBD, '{': 0xDB,
    '|': 0xDC, '}': 0xDD, '~': 0xC0
};

/** 需要 Shift 才能产生的符号 */
const SHIFT_SYMBOLS = new Set([
    '!', '"', '#', '$', '%', '&', '(', ')', '*', '+', ':', '<', '>', '?',
    '@', '^', '_', '{', '|', '}', '~'
]);

class InputSimulator {
    constructor() {
        this._ps = null;
        this._gen = 0;                 // 进程代次，旧代次的回调/定时器一律失效
        this._pending = new Map();
        this._seq = 0;
        this._buffer = '';
        this._ready = false;
        this._tempScript = null;
        this._initialized = false;
        this._disposed = false;

        this._lastMoveX = -1;
        this._lastMoveY = -1;
        // 传导像素，当控制移动多少传递输入
        this._moveThreshold = 2;

        // RC-METRICS: 鼠标移动序号与进程启动时间
        this._moveSeq = 0;
        this._spawnAt = 0;

        // 鼠标移动合并
        this._pendingMove = null;
        this._moveTimer = null;
        this._backpressured = false;

        // 滚轮累加（Windows 一格 = 120）
        this._scrollAccumY = 0;
        this._scrollAccumX = 0;

        // 释放兜底用的状态（PowerShell 侧也有一份）
        this._pressedButtons = new Set();
        this._pressedKeys = new Set();
    }

    /**
     * 只写脚本，不启动进程。
     * 首次真正需要输入时才 spawn，避免 App 一启动就常驻一个 powershell.exe。
     */
    _initPowerShell() {
        if (this._initialized) return;
        this._initialized = true;

        const scriptPath = path.join(os.tmpdir(), 'eim_input_sim.ps1');

        const script = `
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;

[StructLayout(LayoutKind.Sequential)]
public struct MOUSEINPUT {
    public int dx;
    public int dy;
    public uint mouseData;
    public uint dwFlags;
    public uint time;
    public IntPtr dwExtraInfo;
}

[StructLayout(LayoutKind.Sequential)]
public struct KEYBDINPUT {
    public ushort wVk;
    public ushort wScan;
    public uint dwFlags;
    public uint time;
    public IntPtr dwExtraInfo;
}

[StructLayout(LayoutKind.Explicit)]
public struct INPUTUNION {
    [FieldOffset(0)] public MOUSEINPUT mi;
    [FieldOffset(0)] public KEYBDINPUT ki;
}

public struct INPUT {
    public uint type;
    public INPUTUNION u;
}

public class WinInput {
    public const uint INPUT_MOUSE = 0;
    public const uint INPUT_KEYBOARD = 1;

    public const uint MOUSEEVENTF_MOVE = 0x0001;
    public const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
    public const uint MOUSEEVENTF_LEFTUP = 0x0004;
    public const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
    public const uint MOUSEEVENTF_RIGHTUP = 0x0010;
    public const uint MOUSEEVENTF_MIDDLEDOWN = 0x0020;
    public const uint MOUSEEVENTF_MIDDLEUP = 0x0040;
    public const uint MOUSEEVENTF_WHEEL = 0x0800;
    public const uint MOUSEEVENTF_HWHEEL = 0x1000;
    public const uint MOUSEEVENTF_ABSOLUTE = 0x8000;
    public const uint MOUSEEVENTF_VIRTUALDESK = 0x4000;

    public const uint KEYEVENTF_EXTENDEDKEY = 0x0001;
    public const uint KEYEVENTF_KEYUP = 0x0002;
    public const uint KEYEVENTF_UNICODE = 0x0004;

    // GetSystemMetrics 索引
    public const int SM_CXSCREEN = 0;
    public const int SM_CYSCREEN = 1;
    public const int SM_XVIRTUALSCREEN = 76;
    public const int SM_YVIRTUALSCREEN = 77;
    public const int SM_CXVIRTUALSCREEN = 78;
    public const int SM_CYVIRTUALSCREEN = 79;

    [DllImport("user32.dll", SetLastError = true)]
    public static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

    [DllImport("user32.dll", SetLastError = true)]
    public static extern bool GetCursorPos(out POINT lpPoint);

    [DllImport("user32.dll", SetLastError = true)]
    public static extern int GetSystemMetrics(int nIndex);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool SetProcessDpiAwarenessContext(IntPtr value);

    [DllImport("shcore.dll", SetLastError = true)]
    private static extern int SetProcessDpiAwareness(int value);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool SetProcessDPIAware();

    [DllImport("user32.dll")]
    private static extern IntPtr GetThreadDpiAwarenessContext();

    [DllImport("user32.dll")]
    private static extern int GetAwarenessFromDpiAwarenessContext(IntPtr ctx);

    /** 0=unaware 1=system aware 2=per-monitor aware；-1 表示查询失败 */
    public static int GetDpiAwareness() {
        try { return GetAwarenessFromDpiAwarenessContext(GetThreadDpiAwarenessContext()); } catch { return -1; }
    }

    /**
     * 必须让辅助进程按物理像素工作，否则 GetSystemMetrics 返回的是被 DPI 虚拟化的逻辑值，
     * 归一化到虚拟桌面时会出现“越往右下偏得越多”的系统性偏移。
     * -4 = DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2
     */
    public static void SetDpiAwareness() {
        try { if (SetProcessDpiAwarenessContext(new IntPtr(-4))) return; } catch { }
        try { if (SetProcessDpiAwareness(2) == 0) return; } catch { }
        try { SetProcessDPIAware(); } catch { }
    }

    /**
     * 把“主屏物理坐标”(0,0)-(primaryW,primaryH) 换算成虚拟桌面归一化坐标并发送绝对移动。
     * 主屏在 Windows 虚拟桌面里的原点固定为 (0,0)，所以这里只需要虚拟桌面的 origin/尺寸。
     */
    public static void MoveCursor(int x, int y) {
        int vx = GetSystemMetrics(SM_XVIRTUALSCREEN);
        int vy = GetSystemMetrics(SM_YVIRTUALSCREEN);
        int vw = GetSystemMetrics(SM_CXVIRTUALSCREEN);
        int vh = GetSystemMetrics(SM_CYVIRTUALSCREEN);
        if (vw <= 1) vw = GetSystemMetrics(SM_CXSCREEN) + 1;
        if (vh <= 1) vh = GetSystemMetrics(SM_CYSCREEN) + 1;

        double fx = (double)(x - vx) * 65535.0 / (vw - 1);
        double fy = (double)(y - vy) * 65535.0 / (vh - 1);
        if (fx < 0) fx = 0; if (fx > 65535) fx = 65535;
        if (fy < 0) fy = 0; if (fy > 65535) fy = 65535;

        INPUT[] inputs = new INPUT[1];
        inputs[0].type = INPUT_MOUSE;
        inputs[0].u.mi.dx = (int)Math.Round(fx);
        inputs[0].u.mi.dy = (int)Math.Round(fy);
        inputs[0].u.mi.dwFlags = MOUSEEVENTF_MOVE | MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK;
        SendInput(1, inputs, Marshal.SizeOf(typeof(INPUT)));
    }

    public static void SendMouseButton(uint flags, bool horizontal, int data) {
        INPUT[] inputs = new INPUT[1];
        inputs[0].type = INPUT_MOUSE;
        inputs[0].u.mi.dwFlags = flags;
        if (horizontal || data != 0) {
            inputs[0].u.mi.mouseData = (uint)data;
        }
        SendInput(1, inputs, Marshal.SizeOf(typeof(INPUT)));
    }

    public static void MouseDown(string button) {
        uint flag = button == "right" ? MOUSEEVENTF_RIGHTDOWN :
                     button == "middle" ? MOUSEEVENTF_MIDDLEDOWN : MOUSEEVENTF_LEFTDOWN;
        SendMouseButton(flag, false, 0);
    }

    public static void MouseUp(string button) {
        uint flag = button == "right" ? MOUSEEVENTF_RIGHTUP :
                     button == "middle" ? MOUSEEVENTF_MIDDLEUP : MOUSEEVENTF_LEFTUP;
        SendMouseButton(flag, false, 0);
    }

    public static void MouseClick(string button, bool doubleClick) {
        MouseDown(button);
        MouseUp(button);
        if (doubleClick) {
            System.Threading.Thread.Sleep(120);
            MouseDown(button);
            MouseUp(button);
        }
    }

    public static void MouseScroll(int delta) {
        SendMouseButton(MOUSEEVENTF_WHEEL, false, delta);
    }

    public static void MouseHScroll(int delta) {
        SendMouseButton(MOUSEEVENTF_HWHEEL, true, delta);
    }

    public static void SendKey(byte vk, uint flags, bool extended) {
        INPUT[] inputs = new INPUT[1];
        inputs[0].type = INPUT_KEYBOARD;
        inputs[0].u.ki.wVk = vk;
        inputs[0].u.ki.dwFlags = flags | (extended ? KEYEVENTF_EXTENDEDKEY : 0);
        SendInput(1, inputs, Marshal.SizeOf(typeof(INPUT)));
    }

    public static void KeyDown(byte vk, bool extended) { SendKey(vk, 0, extended); }
    public static void KeyUp(byte vk, bool extended) { SendKey(vk, KEYEVENTF_KEYUP, extended); }
    public static void KeyTap(byte vk, bool extended) {
        SendKey(vk, 0, extended);
        SendKey(vk, KEYEVENTF_KEYUP, extended);
    }

    public static void SendUnicode(ushort unit, bool keyUp) {
        INPUT[] inputs = new INPUT[1];
        inputs[0].type = INPUT_KEYBOARD;
        inputs[0].u.ki.wVk = 0;
        inputs[0].u.ki.wScan = unit;
        inputs[0].u.ki.dwFlags = KEYEVENTF_UNICODE | (keyUp ? KEYEVENTF_KEYUP : 0);
        SendInput(1, inputs, Marshal.SizeOf(typeof(INPUT)));
    }

    public static void TypeUnicode(ushort unit) {
        SendUnicode(unit, false);
        SendUnicode(unit, true);
    }

    /** 按 UTF-16 码元逐个注入文本，支持中文等非 ASCII 字符（不依赖输入法/键盘布局） */
    public static void TypeText(string text) {
        if (text == null) return;
        foreach (char c in text) {
            TypeUnicode((ushort)c);
        }
    }
}

public struct POINT { public int x; public int y; }
'@

[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
[Console]::InputEncoding = [System.Text.Encoding]::UTF8

# 必须在任何输入之前切到 per-monitor DPI 感知，GetSystemMetrics 才是物理像素
[WinInput]::SetDpiAwareness()

$PressedButtons = @{}
$PressedKeys = @{}

function Release-All {
    foreach ($b in @('left', 'right', 'middle')) {
        if ($PressedButtons.ContainsKey($b)) {
            [WinInput]::MouseUp($b)
            $PressedButtons.Remove($b)
        }
    }
    foreach ($vk in @($PressedKeys.Keys)) {
        try { [WinInput]::KeyUp([byte]$vk, [bool]$PressedKeys[$vk]) } catch {}
        $PressedKeys.Remove($vk)
    }
}

# Ready handshake: lets Node distinguish "spawned" from "Add-Type finished"
[Console]::Out.WriteLine('{"ready":true}')

# RC-METRICS-START (临时测量，测试后删除)
$StatSw = New-Object System.Diagnostics.Stopwatch
$StatCount = 0
$StatTicks = [long]0
$StatMaxTicks = [long]0
$StatMoves = 0
$StatClicks = 0
$StatKeys = 0
$StatScrolls = 0
$StatLastSeq = -1
$StatLastX = -1
$StatLastY = -1

function Write-Stats {
    $proc = [System.Diagnostics.Process]::GetCurrentProcess()
    $avgUs = 0
    if ($StatCount -gt 0) { $avgUs = [math]::Round(($StatTicks / $StatCount) / 10, 1) }
    $payload = @{
        count = $StatCount
        avgUs = $avgUs
        maxUs = [math]::Round($StatMaxTicks / 10, 1)
        moves = $StatMoves
        clicks = $StatClicks
        keys = $StatKeys
        scrolls = $StatScrolls
        lastSeq = $StatLastSeq
        lastX = $StatLastX
        lastY = $StatLastY
        workingSetMB = [math]::Round($proc.WorkingSet64 / 1MB, 1)
        cpuMs = [math]::Round($proc.TotalProcessorTime.TotalMilliseconds, 1)
    }
    [Console]::Out.WriteLine('{"stats":' + ($payload | ConvertTo-Json -Compress) + '}')
}
# RC-METRICS-END

$running = $true
while ($running) {
    $line = [Console]::In.ReadLine()
    if ($null -eq $line) { break }
    if (-not $line) { continue }

    $StatSw.Restart() # RC-METRICS
    $cmd = $null
    try {
        $cmd = $line | ConvertFrom-Json
        $respond = $null -ne $cmd.id
        $result = @{ id = $cmd.id; ok = $true }
        switch ($cmd.type) {
            "mouse_move" {
                [WinInput]::MoveCursor([int]$cmd.x, [int]$cmd.y)
                # RC-METRICS-START
                $StatMoves = $StatMoves + 1
                if ($null -ne $cmd.s) { $StatLastSeq = [int]$cmd.s }
                $StatLastX = [int]$cmd.x
                $StatLastY = [int]$cmd.y
                # RC-METRICS-END
            }
            "mouse_down" {
                $button = if ($cmd.button) { [string]$cmd.button } else { "left" }
                [WinInput]::MouseDown($button)
                $PressedButtons[$button] = $true
                $StatClicks = $StatClicks + 1 # RC-METRICS
            }
            "mouse_up" {
                $button = if ($cmd.button) { [string]$cmd.button } else { "left" }
                [WinInput]::MouseUp($button)
                $PressedButtons.Remove($button)
            }
            "mouse_click" {
                $button = if ($cmd.button) { [string]$cmd.button } else { "left" }
                [WinInput]::MouseClick($button, [bool]$cmd.double)
                $StatClicks = $StatClicks + 1 # RC-METRICS
            }
            "mouse_scroll" {
                [WinInput]::MouseScroll([int]$cmd.delta)
                $StatScrolls = $StatScrolls + 1 # RC-METRICS
            }
            "mouse_hscroll" {
                [WinInput]::MouseHScroll([int]$cmd.delta)
                $StatScrolls = $StatScrolls + 1 # RC-METRICS
            }
            "key_down" {
                [WinInput]::KeyDown([byte]$cmd.vk, [bool]$cmd.extended)
                $PressedKeys[[int]$cmd.vk] = [bool]$cmd.extended
                $StatKeys = $StatKeys + 1 # RC-METRICS
            }
            "key_up" {
                [WinInput]::KeyUp([byte]$cmd.vk, [bool]$cmd.extended)
                $PressedKeys.Remove([int]$cmd.vk)
            }
            "key_tap" {
                [WinInput]::KeyTap([byte]$cmd.vk, [bool]$cmd.extended)
                $StatKeys = $StatKeys + 1 # RC-METRICS
            }
            "type_text" {
                [WinInput]::TypeText([string]$cmd.text)
            }
            "release_all" {
                Release-All
            }
            "stats" {
                Write-Stats # RC-METRICS
            }
            "screen_info" {
                $result.dpiAwareness = [WinInput]::GetDpiAwareness()
                $result.primaryWidth = [WinInput]::GetSystemMetrics(0)
                $result.primaryHeight = [WinInput]::GetSystemMetrics(1)
                $result.virtualX = [WinInput]::GetSystemMetrics(76)
                $result.virtualY = [WinInput]::GetSystemMetrics(77)
                $result.virtualWidth = [WinInput]::GetSystemMetrics(78)
                $result.virtualHeight = [WinInput]::GetSystemMetrics(79)
            }
            "get_pos" {
                $pt = New-Object POINT
                [WinInput]::GetCursorPos([ref]$pt)
                $result.x = $pt.x
                $result.y = $pt.y
            }
            "shutdown" {
                Release-All
                $running = $false
            }
            default {
                $result.ok = $false
                $result.error = "unknown command: $($cmd.type)"
            }
        }
        # RC-METRICS-START
        $StatSw.Stop()
        $StatCount = $StatCount + 1
        $StatTicks = $StatTicks + $StatSw.Elapsed.Ticks
        if ($StatSw.Elapsed.Ticks -gt $StatMaxTicks) { $StatMaxTicks = $StatSw.Elapsed.Ticks }
        # RC-METRICS-END
        # Commands without id (high-frequency mouse move) get no reply frame
        if ($respond) {
            [Console]::Out.WriteLine(($result | ConvertTo-Json -Compress))
        }
    } catch {
        if ($cmd -and $null -ne $cmd.id) {
            $err = @{ id = $cmd.id; ok = $false; error = $_.Exception.Message }
            [Console]::Out.WriteLine(($err | ConvertTo-Json -Compress))
        }
    }
}

# RC-METRICS-START: 进程退出前回传最终统计
Write-Stats
# RC-METRICS-END

# Best-effort release before the process exits (stdin closed or app quit)
Release-All
`;
        try {
            // Windows PowerShell 5.1 默认按 ANSI 解析 .ps1，必须带 UTF-8 BOM，
            // 否则脚本里的非 ASCII 文本会被解析成乱码字节并引发语法错误
            fs.writeFileSync(scriptPath, '\uFEFF' + script, 'utf-8');
            this._tempScript = scriptPath;
        } catch (e) {
            console.error('[InputSim] 写入脚本失败:', e.message);
        }
    }

    /**
     * 启动持久化 PowerShell 进程
     */
    _startProcess() {
        if (this._disposed || !this._tempScript) return;

        const gen = ++this._gen;
        this._ready = false;
        this._spawnAt = Date.now(); // RC-METRICS

        try {
            const ps = spawn('powershell', [
                '-ExecutionPolicy', 'Bypass',
                '-NoProfile',
                '-File', this._tempScript
            ], {
                windowsHide: true,
                stdio: ['pipe', 'pipe', 'pipe']
            });

            this._ps = ps;

            ps.stdout.on('data', (data) => {
                if (gen !== this._gen) return;
                this._buffer += data.toString('utf-8');
                this._processBuffer();
            });

            ps.stderr.on('data', (data) => {
                if (gen !== this._gen) return;
                console.error('[InputSim] PowerShell stderr:', data.toString('utf-8').trim());
            });

            ps.on('error', (err) => {
                if (gen !== this._gen) return;
                console.error('[InputSim] 进程错误:', err.message);
                this._ready = false;
            });

            // 关键：stdin 写失败必须监听，否则会以未处理的 'error' 事件冒泡到主进程
            ps.stdin.on('error', (err) => {
                if (gen !== this._gen) return;
                console.warn('[InputSim] stdin 错误:', err.message);
                this._ready = false;
            });

            ps.on('close', (code) => {
                if (gen !== this._gen) return;
                console.warn('[InputSim] 进程退出, code:', code);
                this._ready = false;
                this._ps = null;
                this._backpressured = false;
                this._rejectAllPending(new Error('PowerShell 进程已退出'));
            });

            // 新进程：旧的位置缓存/滚轮累加已失效
            this.resetMoveCache();
        } catch (e) {
            console.error('[InputSim] 启动进程失败:', e.message);
            this._ready = false;
            this._ps = null;
        }
    }

    /**
     * 处理 stdout 缓冲区，按行解析 JSON 响应
     */
    _processBuffer() {
        let idx;
        while ((idx = this._buffer.indexOf('\n')) !== -1) {
            const line = this._buffer.substring(0, idx).trim();
            this._buffer = this._buffer.substring(idx + 1);
            if (!line) continue;

            try {
                const resp = JSON.parse(line);
                if (resp.ready === true) {
                    this._ready = true;
                    // RC-METRICS: 进程启动 + Add-Type 编译耗时
                    if (this._spawnAt) rcMetrics.noteReady(Date.now() - this._spawnAt);
                    continue;
                }
                if (resp.stats) {
                    // RC-METRICS: PowerShell 侧统计
                    rcMetrics.onPsStats(resp.stats);
                    continue;
                }
                const { id, ok, error } = resp;
                const entry = this._pending.get(id);
                if (entry) {
                    this._pending.delete(id);
                    clearTimeout(entry.timer);
                    if (ok) {
                        // 返回完整响应，get_pos / screen_info 等都能拿到各自的字段
                        entry.resolve(resp);
                    } else {
                        entry.reject(new Error(error || '未知错误'));
                    }
                }
            } catch (e) {
                // 非 JSON 输出（如启动日志），忽略
            }
        }
    }

    /**
     * 拒绝所有待处理的 Promise（进程崩溃时调用）
     */
    _rejectAllPending(err) {
        for (const [, entry] of this._pending) {
            clearTimeout(entry.timer);
            entry.reject(err);
        }
        this._pending.clear();
    }

    /**
     * 确保进程存活，必要时重启
     */
    _ensureProcess() {
        if (this._disposed) return false;
        const ps = this._ps;
        if (ps && ps.exitCode === null && !ps.killed) return true;

        this._initPowerShell();
        if (!this._tempScript) return false;

        if (ps) {
            try { ps.kill(); } catch (e) { /* ignore */ }
            this._ps = null;
        }
        this._rejectAllPending(new Error('进程重启中'));
        this._backpressured = false;
        this._startProcess();
        return !!this._ps;
    }

    /**
     * 只重建“自己那一代”进程，避免旧超时定时器杀掉新进程
     */
    _restartProcess(reason) {
        const ps = this._ps;
        this._ps = null;
        this._ready = false;
        this._backpressured = false;
        this._gen++;
        if (ps) {
            try { ps.kill(); } catch (e) { /* ignore */ }
        }
        this._rejectAllPending(new Error(reason || '进程已重启'));
    }

    _writeRaw(payload, cb) {
        const ps = this._ps;
        if (!ps || !ps.stdin || ps.stdin.destroyed) return false;
        try {
            return ps.stdin.write(payload, 'utf-8', cb);
        } catch (e) {
            return false;
        }
    }

    /**
     * 发送命令到 PowerShell 进程，返回 Promise
     * 成功/失败都会清理定时器；超时只重建本代进程
     */
    _send(cmd, timeout = CMD_TIMEOUT) {
        return new Promise((resolve, reject) => {
            if (!this._ensureProcess()) {
                reject(new Error('输入服务不可用'));
                return;
            }

            const gen = this._gen;
            const id = ++this._seq;
            cmd.id = id;

            const timer = setTimeout(() => {
                const entry = this._pending.get(id);
                if (!entry) return;           // 已完成，绝不能在这里杀进程
                this._pending.delete(id);
                console.warn('[InputSim] 命令超时, 重启进程:', cmd.type);
                if (gen === this._gen) {
                    this._restartProcess('命令超时');
                } else {
                    reject(new Error('命令超时'));
                }
            }, timeout);

            this._pending.set(id, { resolve, reject, timer, gen });

            const json = JSON.stringify(cmd) + '\n';
            const ok = this._writeRaw(json, (err) => {
                if (!err) return;
                const entry = this._pending.get(id);
                if (!entry) return;
                this._pending.delete(id);
                clearTimeout(timer);
                reject(err);
            });
            if (!ok) {
                // 背压：写入返回 false 不代表失败，只是缓冲区满，等待 drain 即可
                const stdin = this._ps && this._ps.stdin;
                if (stdin) stdin.once('drain', () => {});
            }
        });
    }

    /**
     * 发送无需等待响应的命令（无 id，PowerShell 不回帧）
     */
    _sendFireAndForget(cmd) {
        if (!this._ensureProcess()) return;
        if (this._backpressured) {
            if (cmd.type === 'mouse_move') rcMetrics.noteDrop(); // RC-METRICS
            return;
        }
        const json = JSON.stringify(cmd) + '\n';
        const ok = this._writeRaw(json);
        rcMetrics.noteWritten(); // RC-METRICS
        if (cmd.type === 'mouse_move') rcMetrics.noteMoveSent(cmd.s, cmd.x, cmd.y); // RC-METRICS
        if (!ok && this._ps && this._ps.stdin) {
            this._backpressured = true;
            this._ps.stdin.once('drain', () => {
                this._backpressured = false;
                this._scheduleMoveFlush();
            });
        }
    }

    _scheduleMoveFlush() {
        if (this._moveTimer || this._disposed) return;
        this._moveTimer = setTimeout(() => {
            this._moveTimer = null;
            const move = this._pendingMove;
            this._pendingMove = null;
            if (move) {
                this._sendFireAndForget({ type: 'mouse_move', x: move.x, y: move.y, s: move.s });
                rcMetrics.noteFlush(); // RC-METRICS
            }
        }, MOVE_FLUSH_INTERVAL);
    }

    /**
     * 立即把待发送的鼠标位置写出去。
     * 按键/点击/滚轮必须调用它，否则“合并成 8ms 后再发”会让 down 先于 move 到达，
     * 点击就落在上一个位置上。
     */
    _flushPendingMoveSync() {
        if (this._moveTimer) {
            clearTimeout(this._moveTimer);
            this._moveTimer = null;
        }
        const move = this._pendingMove;
        this._pendingMove = null;
        if (move) {
            // 这里必须无视背压标志直接写：保证 move 与随后的 down/up 在同一管道里保序
            const json = JSON.stringify({ type: 'mouse_move', x: move.x, y: move.y, s: move.s }) + '\n';
            this._writeRaw(json);
            rcMetrics.noteWritten(); // RC-METRICS
            rcMetrics.noteMoveSent(move.s, move.x, move.y); // RC-METRICS
        }
    }

    /**
     * 鼠标移动：只保留最新位置，8ms 合并发送一次
     */
    mouseMove(x, y) {
        x = Math.round(x);
        y = Math.round(y);
        const dx = x - this._lastMoveX;
        const dy = y - this._lastMoveY;
        if (Math.abs(dx) < this._moveThreshold &&
            Math.abs(dy) < this._moveThreshold) {
            if (this._lastMoveX >= 0) rcMetrics.noteDedupe(dx, dy); // RC-METRICS
            return;
        }
        this._lastMoveX = x;
        this._lastMoveY = y;
        this._pendingMove = { x, y, s: this._moveSeq++ }; // RC-METRICS: s 仅用于测量
        this._scheduleMoveFlush();
    }

    mouseDown(button = 'left') {
        this._flushPendingMoveSync();
        this._pressedButtons.add(button);
        this._send({ type: 'mouse_down', button }).catch(() => {});
    }

    mouseUp(button = 'left') {
        this._flushPendingMoveSync();
        this._pressedButtons.delete(button);
        this._send({ type: 'mouse_up', button }).catch(() => {});
    }

    mouseClick(button = 'left', doubleClick = false) {
        this._flushPendingMoveSync();
        this._send({ type: 'mouse_click', button, double: !!doubleClick }).catch(() => {});
    }

    /**
     * 滚轮：入参是浏览器原生 deltaY/deltaX/deltaMode
     * 统一换算成“格”（120/格），不足一格先累加，避免高精度触控板滚动失效
     * Windows 正方向 = 向上，浏览器 deltaY 正方向 = 向下，故取反
     */
    mouseScroll(deltaY = 0, deltaX = 0, deltaMode = 0) {
        this._flushPendingMoveSync();
        const perNotch = deltaMode === 1 ? 3 : deltaMode === 2 ? 1 : 100;
        if (Number.isFinite(deltaY)) this._scrollAccumY += deltaY / perNotch;
        if (Number.isFinite(deltaX)) this._scrollAccumX += deltaX / perNotch;

        const stepsY = Math.trunc(this._scrollAccumY);
        const stepsX = Math.trunc(this._scrollAccumX);
        this._scrollAccumY -= stepsY;
        this._scrollAccumX -= stepsX;

        if (stepsY !== 0) {
            if (Math.abs(stepsY) > MAX_SCROLL_STEPS) this._scrollAccumY = 0;
            const capped = Math.max(-MAX_SCROLL_STEPS, Math.min(MAX_SCROLL_STEPS, stepsY));
            this._sendFireAndForget({ type: 'mouse_scroll', delta: -capped * 120 });
        }
        if (stepsX !== 0) {
            if (Math.abs(stepsX) > MAX_SCROLL_STEPS) this._scrollAccumX = 0;
            const capped = Math.max(-MAX_SCROLL_STEPS, Math.min(MAX_SCROLL_STEPS, stepsX));
            this._sendFireAndForget({ type: 'mouse_hscroll', delta: capped * 120 });
        }
    }

    keyDown(key) {
        const vk = this._toVk(key);
        if (vk == null) return;
        this._flushPendingMoveSync();
        this._pressedKeys.add(vk);
        this._send({ type: 'key_down', vk, extended: this._isExtended(vk) }).catch(() => {});
    }

    keyUp(key) {
        const vk = this._toVk(key);
        if (vk == null) return;
        this._pressedKeys.delete(vk);
        this._send({ type: 'key_up', vk, extended: this._isExtended(vk) }).catch(() => {});
    }

    keyTap(key) {
        const vk = this._toVk(key);
        if (vk == null) return;
        this._flushPendingMoveSync();
        this._send({ type: 'key_tap', vk, extended: this._isExtended(vk) }).catch(() => {});
    }

    /**
     * 注入文本：走 KEYEVENTF_UNICODE，支持中文等非 ASCII，且不受被控端键盘布局/输入法影响
     */
    typeString(text) {
        if (!text) return;
        this._flushPendingMoveSync();
        this._send({ type: 'type_text', text: String(text) }).catch(() => {});
    }

    /**
     * 读取辅助进程眼中的物理像素信息（主屏尺寸 + 虚拟桌面原点/尺寸）。
     * 正常情况下前端不需要它，仅用于排查 DPI/多屏偏移。
     */
    async getScreenInfo() {
        try {
            const info = await this._send({ type: 'screen_info' });
            return info || null;
        } catch (e) {
            return null;
        }
    }

    async getMousePos() {
        try {
            const result = await this._send({ type: 'get_pos' });
            if (result && result.x !== undefined) {
                return { x: result.x, y: result.y };
            }
        } catch (e) {
            console.error('[InputSim] getMousePos 失败:', e.message);
        }
        return { x: 0, y: 0 };
    }

    /**
     * 释放所有按下的按键与鼠标按钮。
     * 优先交给 PowerShell 侧的 release_all（它能覆盖“Node 侧没记录到”的残留状态），
     * 失败时用本地记录逐个补发 key_up/mouse_up。
     */
    async releaseAll() {
        this._pendingMove = null;
        clearTimeout(this._moveTimer);
        this._moveTimer = null;
        this._scrollAccumY = 0;
        this._scrollAccumX = 0;
        this._backpressured = false;

        // 从未注入过输入时不值得为此拉一个 PowerShell 进程（约 0.7s CPU）
        if (!this._ps && this._pressedButtons.size === 0 && this._pressedKeys.size === 0) return;

        try {
            await this._send({ type: 'release_all' }, RELEASE_TIMEOUT);
            this._pressedButtons.clear();
            this._pressedKeys.clear();
            return;
        } catch (e) { /* 走本地兜底 */ }

        const buttons = Array.from(this._pressedButtons);
        const keys = Array.from(this._pressedKeys);
        this._pressedButtons.clear();
        this._pressedKeys.clear();
        buttons.forEach(button => this._send({ type: 'mouse_up', button }).catch(() => {}));
        keys.forEach(vk => this._send({ type: 'key_up', vk, extended: this._isExtended(vk) }).catch(() => {}));
    }

    /**
     * 设置鼠标移动去重阈值（像素），默认 2
     */
    /**
     * 设置鼠标移动去重阈值（像素），默认 1：仅丢弃完全相同的坐标
     */
    setMoveThreshold(threshold) {
        this._moveThreshold = Math.max(0, threshold);
    }

    /**
     * 重置鼠标位置缓存（切换控制目标/进程重启时调用）
     */
    resetMoveCache() {
        this._lastMoveX = -1;
        this._lastMoveY = -1;
        this._pendingMove = null;
    }

    _isExtended(vk) {
        return EXTENDED_VKS.has(vk);
    }

    _toVk(key) {
        // 前端优先按 e.code 映射后直接传数字 VK（物理键），回退才用 e.key 名称
        if (typeof key === 'number' && Number.isInteger(key) && key > 0 && key <= 0xFF) return key;
        if (typeof key !== 'string') return null;
        return VK_MAP[key.toLowerCase()] ?? null;
    }

    /**
     * 清理：先让 PowerShell 执行 release_all 再关闭 stdin，
     * 进程读到 EOF 后还会再执行一次兜底释放，确保不留下按住的键
     */
    cleanup() {
        this._disposed = true;
        this._pendingMove = null;
        clearTimeout(this._moveTimer);
        this._moveTimer = null;
        this._scrollAccumY = 0;
        this._scrollAccumX = 0;
        this._rejectAllPending(new Error('模块已清理'));

        const ps = this._ps;
        this._ps = null;
        this._ready = false;
        this._gen++;

        if (ps) {
            try {
                ps.stdin.write(JSON.stringify({ type: 'release_all' }) + '\n', () => {
                    try { ps.stdin.end(); } catch (e) { /* ignore */ }
                });
            } catch (e) {
                try { ps.stdin.end(); } catch (e2) { /* ignore */ }
            }
            // 兜底：进程没有在 1s 内自行退出则强杀
            const killer = setTimeout(() => {
                try { ps.kill(); } catch (e) { /* ignore */ }
            }, 1000);
            if (killer.unref) killer.unref();
        }

        if (this._tempScript) {
            try { fs.unlinkSync(this._tempScript); } catch (e) { /* ignore */ }
            this._tempScript = null;
        }
    }
}

module.exports = InputSimulator;
