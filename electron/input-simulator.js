/**
 * 输入模拟器模块
 * 持久化 PowerShell 进程，消除每次调用启动进程的开销
 * 使用 SendInput API 替代已弃用的 mouse_event/keybd_event
 * 鼠标移动智能去重，跳过无效/重复的位置更新
 * 进程崩溃自动恢复
 * 协议：stdin 发送 JSON 命令，stdout 返回 JSON 响应，以换行符分隔
 */
'use strict';

const { spawn } = require('child_process');
const path = require('path');
const os = require('os');
const fs = require('fs');

class InputSimulator {
    constructor() {
        this._ps = null;
        this._pending = new Map();
        this._seq = 0;
        this._buffer = '';
        this._ready = false;
        this._initPromise = null;
        this._lastMoveX = -1;
        this._lastMoveY = -1;
        this._moveThreshold = 2;

        this._initPowerShell();
    }

    /**
     * 启动持久化 PowerShell 进程，通过 stdin/stdout 通信
     * Add-Type 只编译一次，后续所有命令复用已编译的程序集
     */
    _initPowerShell() {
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
    public const uint MOUSEEVENTF_ABSOLUTE = 0x8000;

    public const uint KEYEVENTF_KEYDOWN = 0x0000;
    public const uint KEYEVENTF_KEYUP = 0x0002;

    [DllImport("user32.dll", SetLastError = true)]
    public static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

    [DllImport("user32.dll", SetLastError = true)]
    public static extern bool SetCursorPos(int x, int y);

    [DllImport("user32.dll", SetLastError = true)]
    public static extern bool GetCursorPos(out POINT lpPoint);

    public static void MoveCursor(int x, int y) {
        SetCursorPos(x, y);
    }

    public static void SendMouseButton(uint flags) {
        INPUT[] inputs = new INPUT[1];
        inputs[0].type = INPUT_MOUSE;
        inputs[0].u.mi.dwFlags = flags;
        SendInput(1, inputs, Marshal.SizeOf(typeof(INPUT)));
    }

    public static void MouseDown(string button) {
        uint flag = button == "right" ? MOUSEEVENTF_RIGHTDOWN :
                     button == "middle" ? MOUSEEVENTF_MIDDLEDOWN : MOUSEEVENTF_LEFTDOWN;
        SendMouseButton(flag);
    }

    public static void MouseUp(string button) {
        uint flag = button == "right" ? MOUSEEVENTF_RIGHTUP :
                     button == "middle" ? MOUSEEVENTF_MIDDLEUP : MOUSEEVENTF_LEFTUP;
        SendMouseButton(flag);
    }

    public static void MouseScroll(int delta) {
        INPUT[] inputs = new INPUT[1];
        inputs[0].type = INPUT_MOUSE;
        inputs[0].u.mi.dwFlags = MOUSEEVENTF_WHEEL;
        inputs[0].u.mi.mouseData = (uint)delta;
        SendInput(1, inputs, Marshal.SizeOf(typeof(INPUT)));
    }

    public static void SendKey(byte vk, uint flags) {
        INPUT[] inputs = new INPUT[1];
        inputs[0].type = INPUT_KEYBOARD;
        inputs[0].u.ki.wVk = vk;
        inputs[0].u.ki.dwFlags = flags;
        SendInput(1, inputs, Marshal.SizeOf(typeof(INPUT)));
    }

    public static void KeyDown(byte vk) { SendKey(vk, KEYEVENTF_KEYDOWN); }
    public static void KeyUp(byte vk) { SendKey(vk, KEYEVENTF_KEYUP); }
    public static void KeyTap(byte vk) {
        SendKey(vk, KEYEVENTF_KEYDOWN);
        System.Threading.Thread.Sleep(30);
        SendKey(vk, KEYEVENTF_KEYUP);
    }
}

public struct POINT { public int x; public int y; }
'@

[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
[Console]::InputEncoding = [System.Text.Encoding]::UTF8

while ($line = [Console]::In.ReadLine()) {
    if (-not $line) { continue }
    try {
        $cmd = $line | ConvertFrom-Json
        $result = @{ id = $cmd.id; ok = $true }
        switch ($cmd.type) {
            "mouse_move" {
                [WinInput]::MoveCursor($cmd.x, $cmd.y)
            }
            "mouse_down" {
                [WinInput]::MouseDown($cmd.button)
            }
            "mouse_up" {
                [WinInput]::MouseUp($cmd.button)
            }
            "mouse_scroll" {
                [WinInput]::MouseScroll($cmd.delta)
            }
            "key_down" {
                [WinInput]::KeyDown($cmd.vk)
            }
            "key_up" {
                [WinInput]::KeyUp($cmd.vk)
            }
            "key_tap" {
                [WinInput]::KeyTap($cmd.vk)
            }
            "get_pos" {
                $pt = New-Object POINT
                [WinInput]::GetCursorPos([ref]$pt)
                $result.x = $pt.x
                $result.y = $pt.y
            }
            default {
                $result.ok = $false
                $result.error = "unknown command: $($cmd.type)"
            }
        }
        $json = $result | ConvertTo-Json -Compress
        [Console]::Out.WriteLine($json)
    } catch {
        $err = @{ id = 0; ok = $false; error = $_.Exception.Message }
        try {
            $err.id = ($line | ConvertFrom-Json).id
        } catch {}
        $json = $err | ConvertTo-Json -Compress
        [Console]::Out.WriteLine($json)
    }
}
`;
        try {
            fs.writeFileSync(scriptPath, script, 'utf-8');
            this._tempScript = scriptPath;
        } catch (e) {
            console.error('[InputSim] 写入脚本失败:', e.message);
            return;
        }

        this._startProcess();
    }

    /**
     * 启动持久化 PowerShell 进程
     */
    _startProcess() {
        if (!this._tempScript) return;

        try {
            this._ps = spawn('powershell', [
                '-ExecutionPolicy', 'Bypass',
                '-NoProfile',
                '-File', this._tempScript
            ], {
                windowsHide: true,
                stdio: ['pipe', 'pipe', 'pipe']
            });

            this._ready = true;

            this._ps.stdout.on('data', (data) => {
                this._buffer += data.toString('utf-8');
                this._processBuffer();
            });

            this._ps.stderr.on('data', (data) => {
                console.error('[InputSim] PowerShell stderr:', data.toString('utf-8').trim());
            });

            this._ps.on('error', (err) => {
                console.error('[InputSim] 进程错误:', err.message);
                this._ready = false;
            });

            this._ps.on('close', (code) => {
                console.warn('[InputSim] 进程退出, code:', code);
                this._ready = false;
                this._ps = null;
                this._rejectAllPending(new Error('PowerShell 进程已退出'));
            });

            this._ps.on('exit', (code) => {
                if (this._ps) {
                    this._ready = false;
                    this._ps = null;
                    this._rejectAllPending(new Error('PowerShell 进程已退出'));
                }
            });
        } catch (e) {
            console.error('[InputSim] 启动进程失败:', e.message);
            this._ready = false;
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
                const { id, ok, error, x, y } = resp;
                const entry = this._pending.get(id);
                if (entry) {
                    this._pending.delete(id);
                    if (ok) {
                        entry.resolve({ x, y });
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
        for (const [id, entry] of this._pending) {
            entry.reject(err);
        }
        this._pending.clear();
    }

    /**
     * 确保进程存活，必要时重启
     */
    _ensureProcess() {
        if (this._ready && this._ps) return;
        if (this._ps) {
            try { this._ps.kill(); } catch (e) { /* ignore */ }
            this._ps = null;
        }
        this._rejectAllPending(new Error('进程重启中'));
        this._startProcess();
    }

    /**
     * 发送命令到 PowerShell 进程，返回 Promise
     * 超时时间 3 秒，超时后自动重启进程
     */
    _send(cmd) {
        return new Promise((resolve, reject) => {
            this._ensureProcess();

            const id = ++this._seq;
            cmd.id = id;

            const timer = setTimeout(() => {
                this._pending.delete(id);
                console.warn('[InputSim] 命令超时, 重启进程:', cmd.type);
                this._ready = false;
                if (this._ps) {
                    try { this._ps.kill(); } catch (e) { /* ignore */ }
                    this._ps = null;
                }
                this._rejectAllPending(new Error('命令超时'));
                reject(new Error('命令超时'));
            }, 3000);

            this._pending.set(id, { resolve, reject, timer });

            try {
                const json = JSON.stringify(cmd) + '\n';
                this._ps.stdin.write(json, 'utf-8', (err) => {
                    if (err) {
                        clearTimeout(timer);
                        this._pending.delete(id);
                        reject(err);
                    }
                });
            } catch (e) {
                clearTimeout(timer);
                this._pending.delete(id);
                reject(e);
            }
        });
    }

    /**
     * 发送无需等待响应的命令（fire-and-forget）
     */
    _sendFireAndForget(cmd) {
        this._ensureProcess();

        try {
            const json = JSON.stringify(cmd) + '\n';
            this._ps.stdin.write(json, 'utf-8');
        } catch (e) {
            console.error('[InputSim] 写入失败:', e.message);
        }
    }

    /**
     * 鼠标移动（智能去重：位置变化小于阈值则跳过）
     */
    mouseMove(x, y) {
        x = Math.round(x);
        y = Math.round(y);
        if (Math.abs(x - this._lastMoveX) < this._moveThreshold &&
            Math.abs(y - this._lastMoveY) < this._moveThreshold) {
            return;
        }
        this._lastMoveX = x;
        this._lastMoveY = y;
        this._sendFireAndForget({ type: 'mouse_move', x, y });
    }

    mouseDown(button = 'left') {
        this._send({ type: 'mouse_down', button }).catch(() => {});
    }

    mouseUp(button = 'left') {
        this._send({ type: 'mouse_up', button }).catch(() => {});
    }

    mouseClick(button = 'left', doubleClick = false) {
        this._send({ type: 'mouse_down', button }).catch(() => {});
        setTimeout(() => {
            this._send({ type: 'mouse_up', button }).catch(() => {});
        }, doubleClick ? 30 : 50);
        if (doubleClick) {
            setTimeout(() => {
                this._send({ type: 'mouse_down', button }).catch(() => {});
                setTimeout(() => {
                    this._send({ type: 'mouse_up', button }).catch(() => {});
                }, 30);
            }, 80);
        }
    }

    mouseScroll(delta) {
        this._sendFireAndForget({ type: 'mouse_scroll', delta: Math.round(delta) });
    }

    keyDown(key) {
        const vk = this._toVk(key);
        if (vk != null) this._send({ type: 'key_down', vk }).catch(() => {});
    }

    keyUp(key) {
        const vk = this._toVk(key);
        if (vk != null) this._send({ type: 'key_up', vk }).catch(() => {});
    }

    keyTap(key) {
        const vk = this._toVk(key);
        if (vk != null) this._send({ type: 'key_tap', vk }).catch(() => {});
    }

    typeString(text) {
        if (!text) return;
        for (const ch of text) {
            const upper = ch.toUpperCase();
            const vk = this._toVk(upper);
            if (vk != null) {
                const isUpper = ch !== ch.toLowerCase();
                if (isUpper) this.keyDown('shift');
                this.keyTap(upper);
                if (isUpper) this.keyUp('shift');
            }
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
     * 设置鼠标移动去重阈值（像素），默认 2
     */
    setMoveThreshold(threshold) {
        this._moveThreshold = Math.max(0, threshold);
    }

    /**
     * 重置鼠标位置缓存（切换控制目标时调用）
     */
    resetMoveCache() {
        this._lastMoveX = -1;
        this._lastMoveY = -1;
    }

    cleanup() {
        this._ready = false;
        this._rejectAllPending(new Error('模块已清理'));
        if (this._ps) {
            try { this._ps.kill(); } catch (e) { /* ignore */ }
            this._ps = null;
        }
        if (this._tempScript) {
            try { fs.unlinkSync(this._tempScript); } catch (e) { /* ignore */ }
            this._tempScript = null;
        }
    }

    _vkMap() {
        return {
            'backspace': 0x08, 'tab': 0x09, 'enter': 0x0D,
            'shift': 0x10, 'control': 0x11, 'alt': 0x12,
            'pause': 0x13, 'capslock': 0x14,
            'escape': 0x1B, 'space': 0x20, 'pageup': 0x21,
            'pagedown': 0x22, 'end': 0x23, 'home': 0x24,
            'left': 0x25, 'up': 0x26, 'right': 0x27, 'down': 0x28,
            'printscreen': 0x2C, 'insert': 0x2D, 'delete': 0x2E,
            '0': 0x30, '1': 0x31, '2': 0x32, '3': 0x33, '4': 0x34,
            '5': 0x35, '6': 0x36, '7': 0x37, '8': 0x38, '9': 0x39,
            'a': 0x41, 'b': 0x42, 'c': 0x43, 'd': 0x44, 'e': 0x45,
            'f': 0x46, 'g': 0x47, 'h': 0x48, 'i': 0x49, 'j': 0x4A,
            'k': 0x4B, 'l': 0x4C, 'm': 0x4D, 'n': 0x4E, 'o': 0x4F,
            'p': 0x50, 'q': 0x51, 'r': 0x52, 's': 0x53, 't': 0x54,
            'u': 0x55, 'v': 0x56, 'w': 0x57, 'x': 0x58, 'y': 0x59,
            'z': 0x5A,
            'f1': 0x70, 'f2': 0x71, 'f3': 0x72, 'f4': 0x73,
            'f5': 0x74, 'f6': 0x75, 'f7': 0x76, 'f8': 0x77,
            'f9': 0x78, 'f10': 0x79, 'f11': 0x7A, 'f12': 0x7B,
            'numlock': 0x90, 'scrolllock': 0x91,
            ';': 0xBA, '=': 0xBB, ',': 0xBC, '-': 0xBD, '.': 0xBE,
            '/': 0xBF, '`': 0xC0,
            '[': 0xDB, '\\': 0xDC, ']': 0xDD, "'": 0xDE
        };
    }

    _toVk(key) {
        const map = this._vkMap();
        return map[key.toLowerCase()] ?? null;
    }
}

module.exports = InputSimulator;