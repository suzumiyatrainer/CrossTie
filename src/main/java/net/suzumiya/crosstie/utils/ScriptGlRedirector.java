package net.suzumiya.crosstie.utils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.compat.ScriptUtilFallback;

public final class ScriptGlRedirector {

    private static final int MAX_SCRIPT_CACHE_SIZE = 512;
    private static final String GLSM_IMPORT = "importPackage(Packages.com.gtnewhorizons.angelica.glsm);\n";
    private static final Charset MS932_CHARSET = Charset.forName("MS932");
    private static final Pattern QUALIFIED_GL_METHOD = Pattern
            .compile("\\b(?:Packages\\.)?org\\.lwjgl\\.opengl\\.(GL\\w+)\\.(\\w+)\\b");

    private static final Map<String, String> TRANSFORMED_SCRIPTS = Collections
            .synchronizedMap(new LinkedHashMap<String, String>(64, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > MAX_SCRIPT_CACHE_SIZE;
                }
            });

    private static Method getMethodRedirectPattern;
    private static Method getTargetMethodName;
    private static Method getTargetReference;
    private static Method redirectScriptMethod;
    private static boolean modernMethodsChecked;

    private ScriptGlRedirector() {
    }

    public static String transform(String script) {
        if (script == null) {
            return null;
        }

        String cached = TRANSFORMED_SCRIPTS.get(script);
        if (cached != null) {
            return cached;
        }

        String transformed = transformUncached(script);
        TRANSFORMED_SCRIPTS.put(script, transformed);
        return transformed;
    }

    /**
     * 指定された {@link ResourceLocation} が JavaScript リソース（{@code .js}）かどうかを判定する。
     */
    public static boolean isJavaScriptResource(ResourceLocation resource) {
        if (resource == null) {
            return false;
        }
        String path = resource.getResourcePath();
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".js");
    }

    /**
     * リソース経由で取得されたスクリプト（{@code ModelPackManager.getResource()} 経由の
     * 動的 {@code eval} 等）に対し、lwjgl3ify 互換リダイレクト（Keyboard/Mouse）と
     * Angelica GLSM リダイレクト（GL11 等）の両方を適用する。
     */
    public static String transformResourceScript(String script) {
        if (script == null || script.isEmpty()) {
            return script;
        }
        String redirected = ScriptUtilFallback.redirectLwjgl3ifyKeyboardCalls(script);
        return transform(redirected);
    }

    /**
     * {@code NGTText.readText(ResourceLocation)} 等が返す行リスト形式の JavaScript に対し、
     * リソース経由スクリプト向け変換を適用する。変更が無ければ元のリストをそのまま返す。
     */
    public static List<String> transformResourceScriptLines(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return lines;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            String line = lines.get(i);
            if (line != null) {
                sb.append(line);
            }
        }
        String joined = sb.toString();
        String transformed = transformResourceScript(joined);
        if (transformed == null || transformed.equals(joined)) {
            return lines;
        }
        return new ArrayList<String>(Arrays.asList(transformed.split("\n", -1)));
    }

    /**
     * {@code NGTFileLoader.getInputStream(ResourceLocation)} が返す JavaScript ストリームに対し、
     * 元の文字コード（UTF-8 または MS932）を保持したままリソース経由スクリプト向け変換を適用する。
     * 元のストリームは本メソッド内でクローズされる。
     */
    public static InputStream transformResourceScriptStream(InputStream source) throws IOException {
        if (source == null) {
            return null;
        }
        byte[] bytes;
        try {
            ByteArrayOutputStream bout = new ByteArrayOutputStream(4096);
            byte[] buf = new byte[4096];
            int len;
            while ((len = source.read(buf)) != -1) {
                bout.write(buf, 0, len);
            }
            bytes = bout.toByteArray();
        } finally {
            try {
                source.close();
            } catch (IOException ignored) {
            }
        }

        if (bytes.length == 0) {
            return new ByteArrayInputStream(bytes);
        }

        String utf8 = new String(bytes, StandardCharsets.UTF_8);
        Charset charset = (utf8.indexOf('\ufffd') >= 0) ? MS932_CHARSET : StandardCharsets.UTF_8;
        String content = (charset == StandardCharsets.UTF_8) ? utf8 : new String(bytes, charset);

        String transformed;
        try {
            transformed = transformResourceScript(content);
        } catch (Throwable ignored) {
            return new ByteArrayInputStream(bytes);
        }

        if (transformed == null || transformed.equals(content)) {
            return new ByteArrayInputStream(bytes);
        }
        return new ByteArrayInputStream(transformed.getBytes(charset));
    }

    private static String transformUncached(String script) {
        if (script.indexOf("GL") < 0 && script.indexOf("org.lwjgl.opengl.") < 0) {
            return script;
        }

        ensureMethodsInitialized();
        if (getTargetReference == null && getTargetMethodName == null && redirectScriptMethod == null) {
            return script;
        }

        TransformResult qualifiedNames = redirectQualifiedGlCalls(script);

        if (redirectScriptMethod != null) {
            String delegated = invokeRedirectScript(qualifiedNames.script);
            if (delegated != null) {
                if (!qualifiedNames.changed && delegated.equals(script)) {
                    return script;
                }
                return hasGlsmImport(delegated) ? delegated : GLSM_IMPORT + delegated;
            }
        }

        TransformResult shortNames = redirectShortGlCalls(qualifiedNames.script);
        if (!shortNames.changed && !qualifiedNames.changed) {
            return script;
        }

        return hasGlsmImport(shortNames.script) ? shortNames.script : GLSM_IMPORT + shortNames.script;
    }

    private static TransformResult redirectShortGlCalls(String script) {
        Method patternMethod = getMethodRedirectPattern();
        if (patternMethod == null) {
            return new TransformResult(script, false);
        }

        try {
            Object patternObject = patternMethod.invoke(null);
            if (!(patternObject instanceof Pattern)) {
                return new TransformResult(script, false);
            }

            Matcher matcher = ((Pattern) patternObject).matcher(script);
            StringBuffer result = new StringBuffer();
            boolean changed = false;
            while (matcher.find()) {
                String targetReference = resolveTargetReference(matcher.group());
                if (targetReference == null) {
                    continue;
                }

                matcher.appendReplacement(result, Matcher.quoteReplacement(targetReference));
                changed = true;
            }
            matcher.appendTail(result);
            return new TransformResult(changed ? result.toString() : script, changed);
        } catch (ReflectiveOperationException e) {
            return new TransformResult(script, false);
        }
    }

    private static TransformResult redirectQualifiedGlCalls(String script) {
        if (script.indexOf("org.lwjgl.opengl.") < 0) {
            return new TransformResult(script, false);
        }

        Matcher matcher = QUALIFIED_GL_METHOD.matcher(script);
        StringBuffer result = new StringBuffer();
        boolean changed = false;
        while (matcher.find()) {
            String classAndMethod = matcher.group(1) + "." + matcher.group(2);
            String targetReference = resolveTargetReference(classAndMethod);
            if (targetReference == null) {
                continue;
            }

            matcher.appendReplacement(result, Matcher.quoteReplacement(targetReference));
            changed = true;
        }
        matcher.appendTail(result);
        return new TransformResult(changed ? result.toString() : script, changed);
    }

    private static synchronized void ensureMethodsInitialized() {
        if (modernMethodsChecked) {
            return;
        }
        modernMethodsChecked = true;

        Class<?> redirects = getGlRedirectsClass();
        if (redirects == null) {
            return;
        }

        try {
            getMethodRedirectPattern = redirects.getMethod("getMethodRedirectPattern");
        } catch (ReflectiveOperationException ignored) {
        }

        try {
            getTargetMethodName = redirects.getMethod("getTargetMethodName", String.class);
        } catch (ReflectiveOperationException ignored) {
        }

        try {
            getTargetReference = redirects.getMethod("getTargetReference", String.class);
        } catch (ReflectiveOperationException ignored) {
        }

        try {
            redirectScriptMethod = redirects.getMethod("redirectScript", String.class);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static Method getMethodRedirectPattern() {
        ensureMethodsInitialized();
        return getMethodRedirectPattern;
    }

    private static Class<?> getGlRedirectsClass() {
        try {
            return Class.forName("com.gtnewhorizons.angelica.api.GLRedirects");
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    private static String resolveTargetReference(String classAndMethod) {
        ensureMethodsInitialized();
        if (getTargetReference != null) {
            try {
                Object target = getTargetReference.invoke(null, classAndMethod);
                if (target instanceof String) {
                    return (String) target;
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }

        if (getTargetMethodName != null) {
            try {
                Object target = getTargetMethodName.invoke(null, classAndMethod);
                if (target instanceof String) {
                    return "GLStateManager." + (String) target;
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }

        return null;
    }

    private static String invokeRedirectScript(String script) {
        if (redirectScriptMethod == null) {
            return null;
        }
        try {
            Object transformed = redirectScriptMethod.invoke(null, script);
            return transformed instanceof String ? (String) transformed : null;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static boolean hasGlsmImport(String script) {
        return script.indexOf("Packages.com.gtnewhorizons.angelica.glsm") >= 0;
    }

    private static final class TransformResult {
        private final String script;
        private final boolean changed;

        private TransformResult(String script, boolean changed) {
            this.script = script;
            this.changed = changed;
        }
    }
}
