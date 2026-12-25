package net.suzumiya.crosstie.mixins.kaizpatch;

import java.lang.reflect.Method;
import javax.script.Bindings;
import javax.script.Invocable;
import javax.script.ScriptContext;
import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;
import javax.script.ScriptException;
import javax.script.SimpleScriptContext;
import net.suzumiya.crosstie.utils.CrossTieScriptEngineWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Unique;

@Mixin(targets = "jp.ngt.ngtlib.io.ScriptUtil", remap = false)
public abstract class ScriptUtilInvocableCacheMixin {

    @Unique
    private static volatile Object crosstie$engineFactory;

    @Unique
    private static final Object CROSSTIE$NASHORN_INIT_LOCK = new Object();

    @Unique
    private static volatile boolean crosstie$nashornWarmedUp;

    @Unique
    private static Object crosstie$getEngineFactory() {
        Object cached = crosstie$engineFactory;
        if (cached != null) {
            return cached;
        }
        synchronized (CROSSTIE$NASHORN_INIT_LOCK) {
            if (crosstie$engineFactory != null) {
                return crosstie$engineFactory;
            }
            return crosstie$findEngineFactoryLocked();
        }
    }

    @Unique
    private static Object crosstie$findEngineFactoryLocked() {

        ClassLoader[] loaders = { Thread.currentThread().getContextClassLoader(),
                ScriptUtilInvocableCacheMixin.class.getClassLoader(), ClassLoader.getSystemClassLoader() };

        String[] candidates = { "jdk.nashorn.api.scripting.NashornScriptEngineFactory",
                "org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory" };
        for (ClassLoader loader : loaders) {
            if (loader == null) {
                continue;
            }

            try {
                for (javax.script.ScriptEngineFactory factory : java.util.ServiceLoader
                        .load(javax.script.ScriptEngineFactory.class, loader)) {
                    if (factory == null || "DummyNashorn (Blocked by CrossTie)".equals(factory.getEngineName())) {
                        continue;
                    }
                    String factoryClassName = factory.getClass().getName();
                    for (String candidate : candidates) {
                        if (candidate.equals(factoryClassName)) {
                            crosstie$engineFactory = factory;
                            return crosstie$engineFactory;
                        }
                    }
                }
            } catch (Throwable ignored) {
                // service loader may fail on some classloader setups
            }

            for (String candidate : candidates) {
                try {
                    Class<?> factoryClass = Class.forName(candidate, true, loader);
                    javax.script.ScriptEngineFactory factory = (javax.script.ScriptEngineFactory) factoryClass
                            .getDeclaredConstructor().newInstance();
                    if ("DummyNashorn (Blocked by CrossTie)".equals(factory.getEngineName())) {
                        continue;
                    }
                    crosstie$engineFactory = factory;
                    return crosstie$engineFactory;
                } catch (Throwable ignored) {
                    // try next candidate or loader
                }
            }
        }
        return null;
    }

    @Unique
    private static ScriptEngine crosstie$createScriptEngine() {
        Object factory = crosstie$getEngineFactory();
        if (factory != null) {
            try {
                Method getEngineArgs = factory.getClass().getMethod("getScriptEngine", String[].class);
                return (ScriptEngine) getEngineArgs.invoke(factory,
                        new Object[] { new String[] { "-doe", "--language=es6" } });
            } catch (Throwable ignored) {
                try {
                    Method getEngineNoArgs = factory.getClass().getMethod("getScriptEngine");
                    return (ScriptEngine) getEngineNoArgs.invoke(factory);
                } catch (Throwable ignored2) {
                    // fall through to fallback engine manager
                }
            }
        }

        ClassLoader[] loaders = { Thread.currentThread().getContextClassLoader(),
                ScriptUtilInvocableCacheMixin.class.getClassLoader(), ClassLoader.getSystemClassLoader() };

        String[] names = { "nashorn", "JavaScript", "javascript", "js", "ECMAScript", "ecmascript", "rhino" };
        for (ClassLoader classLoader : loaders) {
            if (classLoader == null) {
                continue;
            }
            try {
                ScriptEngineManager manager = new ScriptEngineManager(classLoader);
                for (String name : names) {
                    ScriptEngine engine = manager.getEngineByName(name);
                    if (engine != null) {
                        return engine;
                    }
                }
            } catch (Throwable ignored) {
                // try next classloader
            }
        }

        try {
            ScriptEngineManager manager = new ScriptEngineManager();
            for (String name : names) {
                ScriptEngine engine = manager.getEngineByName(name);
                if (engine != null) {
                    return engine;
                }
            }
        } catch (Throwable ignored) {
            // last attempt failed
        }

        throw new RuntimeException("No JavaScript engine available for script execution.");
    }

    @Unique
    private static final ThreadLocal<ScriptEngine> crosstie$threadLocalEngine = new ThreadLocal<ScriptEngine>() {
        @Override
        protected ScriptEngine initialValue() {
            return crosstie$createScriptEngine();
        }
    };

    /**
     * @author CrossTie
     * @reason Optimized script execution using ThreadLocal and concrete wrapper
     *         (eliminating dynamic Proxy overhead) while preventing concurrent crashes.
     */
    @Overwrite
    public static ScriptEngine doScript(String script) {
        return crosstie$doScriptInternal(script, null);
    }

    /**
     * @author CrossTie
     * @reason KaizPatchX 2-arg overload (used by PartsRenderer etc.) also benefits from concrete wrapper.
     */
    @Overwrite
    public static ScriptEngine doScript(String script, String fileName) {
        return crosstie$doScriptInternal(script, fileName);
    }

    @Unique
    private static boolean crosstie$isNashorn(ScriptEngine engine) {
        if (engine == null || engine.getFactory() == null) {
            return false;
        }
        String name = engine.getFactory().getEngineName();
        return name != null && name.toLowerCase().contains("nashorn");
    }

    /**
     * OpenJDK Nashorn の {@code ScriptObject.PROTO_FILTERS} は非スレッドセーフな
     * {@code static final ArrayList<MethodHandle>} であり、ModelPack の並列ロード中に
     * 複数スレッドが同時に初回プロトタイプ参照（{@code mozilla_compat.js} 等）を行うと
     * {@code ArrayIndexOutOfBoundsException} でクラッシュする。
     * 初回のみ単一スレッドで深度 32 までウォームアップし、以降を読み取り専用化する。
     */
    @Unique
    private static void crosstie$ensureNashornWarmedUp(ScriptEngine realEngine) {
        if (crosstie$nashornWarmedUp || !crosstie$isNashorn(realEngine)) {
            return;
        }
        synchronized (CROSSTIE$NASHORN_INIT_LOCK) {
            if (crosstie$nashornWarmedUp) {
                return;
            }
            try {
                ScriptContext warmupCtx = new SimpleScriptContext();
                warmupCtx.setBindings(realEngine.createBindings(), ScriptContext.ENGINE_SCOPE);
                CrossTieScriptEngineWrapper warmupWrapper = new CrossTieScriptEngineWrapper(realEngine, warmupCtx);
                try {
                    warmupWrapper.eval("load(\"nashorn:mozilla_compat.js\");");
                } catch (Throwable ignored) {
                }
                warmupWrapper.eval(
                        "(function(){var o={__ct_p:1};for(var i=0;i<32;i++){o=Object.create(o);}return o.__ct_p;})();");
            } catch (Throwable ignored) {
                // ウォームアップ失敗でも通常実行へフォールバックする
            } finally {
                crosstie$nashornWarmedUp = true;
            }
        }
    }

    @Unique
    private static ScriptEngine crosstie$evalInFreshContext(ScriptEngine realEngine, String script, String fileName,
            boolean isNashorn) throws ScriptException {
        ScriptContext context = new SimpleScriptContext();
        Bindings bindings;
        synchronized (realEngine) {
            bindings = realEngine.createBindings();
        }
        context.setBindings(bindings, ScriptContext.ENGINE_SCOPE);

        CrossTieScriptEngineWrapper wrapper = new CrossTieScriptEngineWrapper(realEngine, context);
        if (fileName != null && !fileName.isEmpty()) {
            wrapper.put(ScriptEngine.FILENAME, fileName);
        }

        if (isNashorn) {
            try {
                wrapper.eval("load(\"nashorn:mozilla_compat.js\");");
            } catch (ScriptException ignored) {
            }
        }
        wrapper.eval(script);
        return wrapper;
    }

    @Unique
    private static ScriptEngine crosstie$doScriptInternal(String script, String fileName) {
        ScriptEngine realEngine = crosstie$threadLocalEngine.get();
        if (script == null || script.trim().isEmpty()) {
            return realEngine;
        }

        script = net.suzumiya.crosstie.compat.ScriptUtilFallback.redirectLwjgl3ifyKeyboardCalls(script);
        script = net.suzumiya.crosstie.utils.ScriptGlRedirector.transform(script);
        boolean isNashorn = crosstie$isNashorn(realEngine);
        if (isNashorn) {
            crosstie$ensureNashornWarmedUp(realEngine);
        }

        try {
            return crosstie$evalInFreshContext(realEngine, script, fileName, isNashorn);
        } catch (ArrayIndexOutOfBoundsException e) {
            // 万一深度 33 以上等で Nashorn 内部 ArrayList 競合が起きた場合は直列化して 1 回だけリトライ
            synchronized (CROSSTIE$NASHORN_INIT_LOCK) {
                try {
                    return crosstie$evalInFreshContext(realEngine, script, fileName, isNashorn);
                } catch (ScriptException retryEx) {
                    throw new RuntimeException("Script exec error\n" + script, retryEx);
                }
            }
        } catch (ScriptException e) {
            throw new RuntimeException("Script exec error\n" + script, e);
        }
    }

    /**
     * @author CrossTie
     * @reason Monomorphic fast path for CrossTieScriptEngineWrapper + safe Invocable dispatch.
     */
    @Overwrite
    public static Object doScriptFunction(ScriptEngine se, String func, Object... args) {
        try {
            if (se instanceof CrossTieScriptEngineWrapper) {
                return ((CrossTieScriptEngineWrapper) se).invokeFunction(func, args);
            }
            return ((Invocable) se).invokeFunction(func, args);
        } catch (NoSuchMethodException e) {
            return null;
        } catch (ScriptException e) {
            // 描画スクリプト内の null 参照 (例: SuperRailBuilder3 の getAroundRailData で
            // レール未ロード時に TileEntity が null) によるクラッシュを、そのフレームの描画スキップで回避する
            String msg = e.getMessage();
            if ("render".equals(func) && msg != null && msg.contains("TypeError")
                    && (msg.contains("of null") || msg.contains("of undefined")
                            || msg.contains("from null") || msg.contains("from undefined"))) {
                if (!crosstie$renderErrorLogged) {
                    crosstie$renderErrorLogged = true;
                    System.err.println("[CrossTie] Suppressed render script null error (further ones hidden): " + msg);
                }
                return null;
            }
            throw new RuntimeException("Script exec error : " + func, e);
        }
    }

    @Unique
    private static volatile boolean crosstie$renderErrorLogged;

    /**
     * @author CrossTie
     * @reason Fast path for doScriptIgnoreError without creating Exception stack traces for missing functions.
     */
    @Overwrite
    public static Object doScriptIgnoreError(ScriptEngine se, String func, Object... args) {
        try {
            return doScriptFunction(se, func, args);
        } catch (Throwable e) {
            return null;
        }
    }
}
