package net.suzumiya.crosstie.script;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 呼び出し元（ATSAssistMod IFTTT / RailMapCustom 等）から {@code ScriptUtil} へ
 * スレッドローカルで発生元メタ情報を安全に引き渡すコンテキストスタック。
 */
public final class ScriptOriginContext {

    private static final ThreadLocal<Deque<ScriptOriginMeta>> STACK = new ThreadLocal<Deque<ScriptOriginMeta>>() {
        @Override
        protected Deque<ScriptOriginMeta> initialValue() {
            return new ArrayDeque<ScriptOriginMeta>(4);
        }
    };

    private ScriptOriginContext() {
    }

    public static void push(ScriptOriginMeta meta) {
        if (meta != null) {
            STACK.get().push(meta);
        }
    }

    public static ScriptOriginMeta peek() {
        Deque<ScriptOriginMeta> deque = STACK.get();
        return deque.isEmpty() ? null : deque.peek();
    }

    public static void pop() {
        Deque<ScriptOriginMeta> deque = STACK.get();
        if (!deque.isEmpty()) {
            deque.pop();
        }
    }
}
