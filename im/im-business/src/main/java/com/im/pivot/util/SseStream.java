package com.im.pivot.util;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 一次 SSE 响应的写入门面。
 *
 * <p>把「设置响应头 / 写一块 / 判断客户端是否还在」收在一个对象里，
 * 让各个流式接口只关心业务逻辑。核心是 {@link #clientGone()}：
 * 浏览器或弹窗断开后 {@link PrintWriter#checkError()} 会返回 true，
 * 业务层据此立刻停止生成并释放上游模型连接。</p>
 */
public final class SseStream implements AutoCloseable {

    private final PrintWriter writer;
    /** 一旦发现写失败就置位，后续不再尝试写，避免反复 flush 空连接 */
    private final AtomicBoolean broken = new AtomicBoolean(false);

    private SseStream(PrintWriter writer) {
        this.writer = writer;
    }

    /** 设置 SSE 响应头并取得 writer；调用方仍需先完成鉴权 */
    public static SseStream open(HttpServletResponse response) throws IOException {
        response.setContentType("text/event-stream");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("Connection", "keep-alive");
        // 关掉 Nginx 缓冲，否则建议会攒成一坨一次性吐出来，失去「逐字」体感
        response.setHeader("X-Accel-Buffering", "no");
        return new SseStream(response.getWriter());
    }

    /** 写一块 SSE 数据并立即 flush */
    public void write(String chunk) {
        if (broken.get()) {
            return;
        }
        writer.write(chunk);
        writer.flush();
        if (writer.checkError()) {
            broken.set(true);
        }
    }

    /** 客户端是否已经断开（含写入失败与底层连接错误） */
    public boolean clientGone() {
        return broken.get() || writer.checkError();
    }

    @Override
    public void close() {
        if (!broken.get()) {
            writer.flush();
        }
    }
}
