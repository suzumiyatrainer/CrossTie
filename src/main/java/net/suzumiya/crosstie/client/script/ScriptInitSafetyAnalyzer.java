package net.suzumiya.crosstie.client.script;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.render.BasicRailPartsRenderer;
import jp.ngt.rtm.render.BasicSignalPartsRenderer;
import jp.ngt.rtm.render.DynamicRailPartsRenderer;
import jp.ngt.rtm.render.MachinePartsRenderer;
import jp.ngt.rtm.render.NPCPartsRenderer;
import jp.ngt.rtm.render.OrnamentPartsRenderer;
import jp.ngt.rtm.render.PartsRenderer;
import jp.ngt.rtm.render.RailPartsRenderer;
import jp.ngt.rtm.render.SignalPartsRenderer;
import jp.ngt.rtm.render.VehiclePartsRenderer;
import jp.ngt.rtm.render.WirePartsRenderer;

import javax.script.ScriptEngine;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * P2-L4②: RTM 描画スクリプト（{@code //include} 展開済みソース）の手書き 1 パス字句解析器による
 * 厳格ホワイトリスト安全性判定。
 *
 * <p>{@code ActionParts}（{@code setupOutlineModel} で {@code getGroupObjects()} を呼ぶ）や
 * {@code renderer.getAllObjNames()}、モデル構造への直接アクセス、動的評価（{@code eval} / {@code Function} / {@code load}）、
 * ユーザー定義ヘルパ関数呼び出しをすべて {@code UNSAFE} と判定して安全側へ倒す。</p>
 */
@SideOnly(Side.CLIENT)
public final class ScriptInitSafetyAnalyzer {

    public enum SafetyResult {
        SAFE_NO_MODEL_ACCESS,
        UNSAFE
    }

    public static final class AnalysisRecord {
        public final String scriptRef;
        public final SafetyResult safety;
        public final String staticRenderClass;

        AnalysisRecord(String scriptRef, SafetyResult safety, String staticRenderClass) {
            this.scriptRef = scriptRef;
            this.safety = safety;
            this.staticRenderClass = staticRenderClass;
        }
    }

    private static final ConcurrentHashMap<String, AnalysisRecord> CACHE = new ConcurrentHashMap<>();

    private static final Set<Class<?>> SAFE_RENDERER_CLASSES = new HashSet<>(Arrays.asList(
            VehiclePartsRenderer.class,
            MachinePartsRenderer.class,
            OrnamentPartsRenderer.class,
            SignalPartsRenderer.class,
            BasicSignalPartsRenderer.class,
            RailPartsRenderer.class,
            BasicRailPartsRenderer.class,
            DynamicRailPartsRenderer.class,
            WirePartsRenderer.class,
            NPCPartsRenderer.class));

    private static final Set<String> SAFE_RENDERER_CLASS_NAMES = new HashSet<>();
    static {
        for (Class<?> c : SAFE_RENDERER_CLASSES) {
            SAFE_RENDERER_CLASS_NAMES.add(c.getName());
        }
    }

    private static final Set<String> GLOBAL_FORBIDDEN_IDENTS = new HashSet<>(Arrays.asList(
            "eval", "Function", "load", "loadWithNewGlobal", "with"));

    private static final Set<String> BODY_FORBIDDEN_IDENTS = new HashSet<>(Arrays.asList(
            "ActionParts", "ActionType", "modelObj", "getModelObject", "getGroupObjects",
            "getAllObjNames", "getMaterials", "sizeBox", "faces", "vertices", "vertexNormals",
            "faceNormal", "textureCoordinates", "smoothingAngle", "calcVertexNormals",
            "deepCopy", "copyForIsolatedInit", "ModelPackManager", "ModelLoader",
            "CachedPolygonModel", "CachedModelUtil", "PolygonModel", "GroupObject",
            "Face", "Vertex", "TextureCoordinate",
            "this", "global", "globalThis", "eval", "Function", "Java", "load",
            "loadWithNewGlobal", "with", "getClass", "getDeclaredField", "getField",
            "getMethod", "forName", "reflect", "arguments"));

    private static final Set<String> ALLOWED_RENDERER_METHODS = new HashSet<>(Arrays.asList(
            "registerParts", "getModelName", "setData", "getData", "debug",
            "getSystemTime", "getSystemTimeMillis", "getSystemHour",
            "getSystemMinute", "getSystemSecond", "getSystemMillisecond", "validPath"));

    private static final Set<String> ALLOWED_NEW_SIMPLE = new HashSet<>(Arrays.asList(
            "Parts", "PartsWithChildren", "Array", "Object", "Map", "Set", "Date", "RegExp"));

    private static final Set<String> ALLOWED_FREE_FUNCTIONS = new HashSet<>(Arrays.asList(
            "parseInt", "parseFloat", "isNaN", "isFinite", "Number", "String", "Boolean"));

    private static final Set<String> ALLOWED_METHODS = new HashSet<>(Arrays.asList(
            "getConfig", "getName", "getModelType", "addParts",
            "parse", "stringify", "debug",
            "equals", "equalsIgnoreCase", "contains", "indexOf", "lastIndexOf",
            "startsWith", "endsWith", "matches", "substring", "substr", "slice",
            "split", "trim", "replace", "toLowerCase", "toUpperCase", "charAt",
            "concat", "push", "pop", "join", "includes", "toString", "valueOf"));

    private static final Set<String> KEYWORDS_BEFORE_REGEX = new HashSet<>(Arrays.asList(
            "return", "typeof", "in", "instanceof", "void", "delete", "throw", "case", "new", "else", "do"));

    private ScriptInitSafetyAnalyzer() {
    }

    public static void clearCache() {
        CACHE.clear();
    }

    public static boolean isSafeRendererClass(Class<?> cls) {
        return cls != null && SAFE_RENDERER_CLASSES.contains(cls);
    }

    public static boolean isSafeStaticRenderClassName(String renderClassName) {
        return renderClassName != null && SAFE_RENDERER_CLASS_NAMES.contains(renderClassName);
    }

    public static AnalysisRecord analyzeByPath(String rendererPath) {
        if (rendererPath == null || rendererPath.isEmpty()) {
            return null;
        }
        String script = ModelPackManager.INSTANCE.getScript(rendererPath);
        if (script == null) {
            return null;
        }
        AnalysisRecord cached = CACHE.get(rendererPath);
        if (cached != null && cached.scriptRef == script) {
            return cached;
        }
        AnalysisRecord analyzed = analyzeSource(script);
        CACHE.put(rendererPath, analyzed);
        return analyzed;
    }

    public static boolean isSafeForFastInit(PartsRenderer<?, ?> renderer, ScriptEngine se, String rendererPath) {
        if (renderer == null || se == null || !isSafeRendererClass(renderer.getClass())) {
            return false;
        }
        if (rendererPath == null || rendererPath.isEmpty()) {
            return false;
        }
        try {
            AnalysisRecord record = analyzeByPath(rendererPath);
            return record != null && record.safety == SafetyResult.SAFE_NO_MODEL_ACCESS;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private enum TokKind {
        IDENT, NUMBER, STRING, REGEX, PUNCT, EOF
    }

    private static final class Token {
        final TokKind kind;
        final String text;

        Token(TokKind kind, String text) {
            this.kind = kind;
            this.text = text;
        }
    }

    private static AnalysisRecord analyzeSource(String src) {
        List<Token> tokens = tokenize(src);
        if (tokens == null || tokens.isEmpty()) {
            return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
        }

        // 1. ファイル全体の禁止識別子 & 動的定義チェック
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind == TokKind.IDENT) {
                if (GLOBAL_FORBIDDEN_IDENTS.contains(t.text)) {
                    return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
                }
                if ("Object".equals(t.text) && i + 2 < tokens.size()
                        && ".".equals(tokens.get(i + 1).text)
                        && ("defineProperty".equals(tokens.get(i + 2).text)
                                || "assign".equals(tokens.get(i + 2).text))) {
                    return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
                }
            }
        }

        // 2. トップレベル走査: init 定義全件 & renderClass 文字列リテラル抽出
        int braceDepth = 0;
        int initCount = 0;
        String staticRenderClass = null;
        boolean renderClassInvalid = false;

        int i = 0;
        while (i < tokens.size()) {
            Token t = tokens.get(i);
            if (t.kind == TokKind.EOF) {
                break;
            }
            if ("{".equals(t.text)) {
                braceDepth++;
                i++;
                continue;
            }
            if ("}".equals(t.text)) {
                braceDepth--;
                if (braceDepth < 0) {
                    return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
                }
                i++;
                continue;
            }

            // ブロック内でのグローバル init 代入は即 UNSAFE
            if (braceDepth > 0) {
                if (t.kind == TokKind.IDENT && "init".equals(t.text)
                        && i + 1 < tokens.size() && "=".equals(tokens.get(i + 1).text)) {
                    return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
                }
                if (t.kind == TokKind.STRING && "init".equals(t.text)
                        && i > 0 && "[".equals(tokens.get(i - 1).text)) {
                    return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
                }
                i++;
                continue;
            }

            // トップレベル renderClass = "..." 検出
            if (t.kind == TokKind.IDENT && "renderClass".equals(t.text)
                    && i + 2 < tokens.size() && "=".equals(tokens.get(i + 1).text)) {
                Token val = tokens.get(i + 2);
                if (val.kind == TokKind.STRING) {
                    staticRenderClass = val.text;
                } else {
                    renderClassInvalid = true;
                }
                i += 3;
                continue;
            }

            // パターン A: function init(...) { ... }
            if (t.kind == TokKind.IDENT && "function".equals(t.text)
                    && i + 2 < tokens.size()
                    && tokens.get(i + 1).kind == TokKind.IDENT
                    && "init".equals(tokens.get(i + 1).text)
                    && "(".equals(tokens.get(i + 2).text)) {
                int nextIdx = checkInitFunctionAt(tokens, i + 2, false);
                if (nextIdx < 0) {
                    return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
                }
                initCount++;
                i = nextIdx;
                continue;
            }

            // パターン B/C/D: init = ...
            if (t.kind == TokKind.IDENT && "init".equals(t.text)
                    && i + 1 < tokens.size() && "=".equals(tokens.get(i + 1).text)) {
                int rhs = i + 2;
                if (rhs >= tokens.size()) {
                    return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
                }
                Token rt = tokens.get(rhs);
                if (rt.kind == TokKind.IDENT && "function".equals(rt.text)) {
                    int paren = rhs + 1;
                    if (paren < tokens.size() && tokens.get(paren).kind == TokKind.IDENT) {
                        paren++;
                    }
                    int nextIdx = checkInitFunctionAt(tokens, paren, false);
                    if (nextIdx < 0) {
                        return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
                    }
                    initCount++;
                    i = nextIdx;
                    continue;
                } else if ("(".equals(rt.text)) {
                    int nextIdx = checkInitFunctionAt(tokens, rhs, true);
                    if (nextIdx < 0) {
                        return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
                    }
                    initCount++;
                    i = nextIdx;
                    continue;
                } else {
                    return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
                }
            }

            i++;
        }

        if (braceDepth != 0 || initCount == 0) {
            return new AnalysisRecord(src, SafetyResult.UNSAFE, null);
        }
        return new AnalysisRecord(
                src,
                SafetyResult.SAFE_NO_MODEL_ACCESS,
                renderClassInvalid ? null : staticRenderClass);
    }

    /**
     * {@code parenIdx} が {@code (} を指す前提で引数・本体を厳格検証し、終了 {@code }} の次インデックスを返す。
     * 不安全または構文異常なら {@code -1}。
     */
    private static int checkInitFunctionAt(List<Token> tokens, int parenIdx, boolean arrow) {
        if (parenIdx >= tokens.size() || !"(".equals(tokens.get(parenIdx).text)) {
            return -1;
        }
        List<String> params = new ArrayList<>();
        int idx = parenIdx + 1;
        while (idx < tokens.size() && !")".equals(tokens.get(idx).text)) {
            Token pt = tokens.get(idx);
            if (pt.kind == TokKind.IDENT) {
                params.add(pt.text);
                idx++;
                if (idx < tokens.size() && ",".equals(tokens.get(idx).text)) {
                    idx++;
                } else if (idx < tokens.size() && !")".equals(tokens.get(idx).text)) {
                    return -1;
                }
            } else {
                return -1;
            }
        }
        if (idx >= tokens.size() || !")".equals(tokens.get(idx).text)) {
            return -1;
        }
        idx++;
        if (arrow) {
            if (idx >= tokens.size() || !"=>".equals(tokens.get(idx).text)) {
                return -1;
            }
            idx++;
        }
        if (idx >= tokens.size() || !"{".equals(tokens.get(idx).text)) {
            return -1;
        }

        int bodyStart = idx + 1;
        int depth = 1;
        int bodyEnd = bodyStart;
        while (bodyEnd < tokens.size() && depth > 0) {
            String tx = tokens.get(bodyEnd).text;
            if ("{".equals(tx)) {
                depth++;
            } else if ("}".equals(tx)) {
                depth--;
                if (depth == 0) {
                    break;
                }
            }
            bodyEnd++;
        }
        if (depth != 0) {
            return -1;
        }

        String p0 = params.size() >= 1 ? params.get(0) : null;
        String p1 = params.size() >= 2 ? params.get(1) : null;

        if (!validateInitBody(tokens, bodyStart, bodyEnd, p0, p1)) {
            return -1;
        }
        return bodyEnd + 1;
    }

    private static boolean validateInitBody(
            List<Token> tokens, int start, int end, String p0, String p1) {
        int bracketDepth = 0;
        for (int i = start; i < end; i++) {
            Token t = tokens.get(i);
            Token prev = (i > start) ? tokens.get(i - 1) : null;
            Token next = (i + 1 < end) ? tokens.get(i + 1) : null;
            boolean afterDot = prev != null && ".".equals(prev.text);

            if ("[".equals(t.text)) {
                bracketDepth++;
                continue;
            }
            if ("]".equals(t.text)) {
                bracketDepth--;
                if (bracketDepth < 0) {
                    return false;
                }
                continue;
            }
            if (bracketDepth > 0 && t.kind == TokKind.STRING) {
                // 動的プロパティ参照 arr["init"] 等を禁止
                return false;
            }

            if (t.kind != TokKind.IDENT) {
                continue;
            }

            String name = t.text;
            if (BODY_FORBIDDEN_IDENTS.contains(name)) {
                return false;
            }

            // 第2引数 (ModelObject) は 1 回でも非プロパティ位置で出たら即 UNSAFE
            if (p1 != null && !afterDot && p1.equals(name)) {
                return false;
            }

            // 第1引数 (ModelSetBase) は p0.getConfig() のみ許可
            if (p0 != null && !afterDot && p0.equals(name)) {
                if (i + 3 >= end
                        || !".".equals(tokens.get(i + 1).text)
                        || !"getConfig".equals(tokens.get(i + 2).text)
                        || !"(".equals(tokens.get(i + 3).text)) {
                    return false;
                }
                continue;
            }

            // renderer は renderer.<許可メソッド>( のみ許可
            if (!afterDot && "renderer".equals(name)) {
                if (i + 3 >= end
                        || !".".equals(tokens.get(i + 1).text)
                        || tokens.get(i + 2).kind != TokKind.IDENT
                        || !ALLOWED_RENDERER_METHODS.contains(tokens.get(i + 2).text)
                        || !"(".equals(tokens.get(i + 3).text)) {
                    return false;
                }
                continue;
            }

            // new <クラス>(
            if (!afterDot && "new".equals(name)) {
                int j = i + 1;
                String lastIdent = null;
                while (j < end && tokens.get(j).kind == TokKind.IDENT) {
                    lastIdent = tokens.get(j).text;
                    if (j + 1 < end && ".".equals(tokens.get(j + 1).text)) {
                        j += 2;
                    } else {
                        break;
                    }
                }
                if (lastIdent == null || !ALLOWED_NEW_SIMPLE.contains(lastIdent)) {
                    return false;
                }
                i = j;
                continue;
            }

            // 関数/メソッド呼び出し
            if (next != null && "(".equals(next.text)) {
                if (afterDot) {
                    // Math.* はすべて許可
                    if (i - 2 >= start && "Math".equals(tokens.get(i - 2).text)) {
                        continue;
                    }
                    // renderer.* は上で検証済み
                    if (i - 2 >= start && "renderer".equals(tokens.get(i - 2).text)
                            && ALLOWED_RENDERER_METHODS.contains(name)) {
                        continue;
                    }
                    if (!ALLOWED_METHODS.contains(name)) {
                        return false;
                    }
                } else if (!KEYWORDS_BEFORE_REGEX.contains(name)
                        && !"if".equals(name) && !"for".equals(name)
                        && !"while".equals(name) && !"switch".equals(name)
                        && !"catch".equals(name) && !"function".equals(name)) {
                    if (!ALLOWED_FREE_FUNCTIONS.contains(name)) {
                        return false;
                    }
                }
            }
        }
        return bracketDepth == 0;
    }

    private static List<Token> tokenize(String src) {
        List<Token> out = new ArrayList<>(Math.min(4096, Math.max(64, src.length() / 4)));
        int n = src.length();
        int i = 0;
        Token prev = null;

        while (i < n) {
            char c = src.charAt(i);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\f' || c == '\uFEFF') {
                i++;
                continue;
            }
            if (c == '`') {
                // テンプレートリテラルは安全側で即 UNSAFE
                return null;
            }
            if (c == '/' && i + 1 < n) {
                char c2 = src.charAt(i + 1);
                if (c2 == '/') {
                    i += 2;
                    while (i < n && src.charAt(i) != '\n' && src.charAt(i) != '\r') {
                        i++;
                    }
                    continue;
                }
                if (c2 == '*') {
                    int close = src.indexOf("*/", i + 2);
                    if (close < 0) {
                        return null;
                    }
                    i = close + 2;
                    continue;
                }
                // 除算か正規表現リテラルかを直前トークンから厳密判定
                if (!canFollowWithDivision(prev)) {
                    int j = i + 1;
                    boolean inClass = false;
                    boolean closed = false;
                    while (j < n) {
                        char rc = src.charAt(j);
                        if (rc == '\n' || rc == '\r') {
                            return null;
                        }
                        if (rc == '\\') {
                            j += 2;
                            continue;
                        }
                        if (rc == '[') {
                            inClass = true;
                        } else if (rc == ']') {
                            inClass = false;
                        } else if (rc == '/' && !inClass) {
                            closed = true;
                            j++;
                            while (j < n && Character.isLetter(src.charAt(j))) {
                                j++;
                            }
                            break;
                        }
                        j++;
                    }
                    if (!closed) {
                        return null;
                    }
                    prev = new Token(TokKind.REGEX, src.substring(i, j));
                    out.add(prev);
                    i = j;
                    continue;
                }
            }
            if (c == '\'' || c == '"') {
                char quote = c;
                int j = i + 1;
                StringBuilder sb = new StringBuilder();
                boolean closed = false;
                while (j < n) {
                    char sc = src.charAt(j);
                    if (sc == '\\') {
                        if (j + 1 >= n) {
                            return null;
                        }
                        sb.append(src.charAt(j + 1));
                        j += 2;
                        continue;
                    }
                    if (sc == quote) {
                        closed = true;
                        j++;
                        break;
                    }
                    if (sc == '\n' || sc == '\r') {
                        return null;
                    }
                    sb.append(sc);
                    j++;
                }
                if (!closed) {
                    return null;
                }
                prev = new Token(TokKind.STRING, sb.toString());
                out.add(prev);
                i = j;
                continue;
            }
            if (isIdentStart(c)) {
                int j = i + 1;
                while (j < n && isIdentPart(src.charAt(j))) {
                    j++;
                }
                prev = new Token(TokKind.IDENT, src.substring(i, j));
                out.add(prev);
                i = j;
                continue;
            }
            if (c >= '0' && c <= '9') {
                int j = i + 1;
                while (j < n && (isIdentPart(src.charAt(j)) || src.charAt(j) == '.')) {
                    j++;
                }
                prev = new Token(TokKind.NUMBER, src.substring(i, j));
                out.add(prev);
                i = j;
                continue;
            }
            // 2文字演算子
            if (c == '=' && i + 1 < n && src.charAt(i + 1) == '>') {
                prev = new Token(TokKind.PUNCT, "=>");
                out.add(prev);
                i += 2;
                continue;
            }
            if ((c == '+' || c == '-') && i + 1 < n && src.charAt(i + 1) == c) {
                prev = new Token(TokKind.PUNCT, c == '+' ? "++" : "--");
                out.add(prev);
                i += 2;
                continue;
            }
            prev = new Token(TokKind.PUNCT, String.valueOf(c));
            out.add(prev);
            i++;
        }
        out.add(new Token(TokKind.EOF, ""));
        return out;
    }

    private static boolean canFollowWithDivision(Token prev) {
        if (prev == null) {
            return false;
        }
        if (prev.kind == TokKind.NUMBER || prev.kind == TokKind.STRING || prev.kind == TokKind.REGEX) {
            return true;
        }
        if (prev.kind == TokKind.IDENT) {
            return !KEYWORDS_BEFORE_REGEX.contains(prev.text);
        }
        return ")".equals(prev.text) || "]".equals(prev.text)
                || "++".equals(prev.text) || "--".equals(prev.text);
    }

    private static boolean isIdentStart(char c) {
        return Character.isLetter(c) || c == '_' || c == '$';
    }

    private static boolean isIdentPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }
}
