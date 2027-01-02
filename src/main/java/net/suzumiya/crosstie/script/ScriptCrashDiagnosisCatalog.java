package net.suzumiya.crosstie.script;

import javax.script.ScriptException;
import java.io.FileNotFoundException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * RTM (KaizPatchX) / ATSAssistMod 起因の JS エラーを自動分類し、
 * 日本語 / 英語ベースで分かりやすい原因と確実な修正方法を生成する診断カタログ。
 */
public final class ScriptCrashDiagnosisCatalog {

    private static final Pattern PAT_PKG_UNDEF = Pattern
            .compile("Cannot (?:read|get) property \"(rtm|ngt|net|jp|org|com|java|javax)\" (?:from|of) undefined");
    private static final Pattern PAT_NULL_PROP = Pattern
            .compile("Cannot (?:read|get|call) (?:property|method) \"([^\"]+)\" (?:from|of) (null|undefined)");
    private static final Pattern PAT_NOT_DEFINED = Pattern.compile("\"([^\"]+)\" is not defined");
    private static final Pattern PAT_NOT_FUNCTION = Pattern
            .compile("([\\w.$]+) is not a function");
    private static final Pattern PAT_GLSM_FUNC = Pattern
            .compile("GLStateManager\\.([\\w$]+) is not a function");
    private static final Pattern PAT_NO_SUCH_FUNC = Pattern
            .compile("No such function\\s+([\\w$]+)");

    private ScriptCrashDiagnosisCatalog() {
    }

    /**
     * サーバー→クライアント共有およびレポート文字列生成に使う構造化ペイロード。
     */
    public static final class ReportPayload {
        public String timestamp = "";
        public String sourceMod = ScriptOriginMeta.MOD_UNKNOWN;
        public String scriptPath = "<unnamed script>";
        public String locationSummary = "";
        public String functionName = "";
        public int evalLine = -1;
        public int originalEstLine = -1;
        public int column = -1;
        public String diagnosisId = "UNKNOWN";
        public String detailToken = "";
        public boolean isAtsAssist = false;
        public String codeSnippet = "";
        public String exceptionSummary = "";
        public String rootCauseSummary = "";
        public String stackTrace = "";
        public String suggestedFileName = "";
    }

    public static ReportPayload buildPayload(ScriptOriginMeta meta, String functionName, Throwable throwable,
            String timestamp) {
        ReportPayload p = new ReportPayload();
        p.timestamp = timestamp != null ? timestamp : "";
        p.sourceMod = meta != null ? meta.sourceMod : ScriptOriginMeta.MOD_UNKNOWN;
        p.scriptPath = meta != null ? meta.scriptPath : "<unnamed script>";
        p.isAtsAssist = meta != null && meta.isAtsAssist();
        p.functionName = (functionName != null && !functionName.isEmpty()) ? functionName : "<eval / top-level>";

        if (meta != null) {
            if (meta.isAtsAssist()) {
                StringBuilder loc = new StringBuilder();
                loc.append("World=\"").append(meta.worldName).append("\" (Dim:").append(meta.dimId)
                        .append(", X:").append(meta.x).append(", Y:").append(meta.y).append(", Z:").append(meta.z)
                        .append(')');
                if (!meta.iftttScriptName.isEmpty()) {
                    loc.append(" / Script=\"").append(meta.iftttScriptName).append('"');
                }
                if (!meta.trainName.isEmpty()) {
                    loc.append(" / Train=\"").append(meta.trainName).append('"');
                }
                p.locationSummary = loc.toString();
            } else if (!meta.modelName.isEmpty()) {
                p.locationSummary = meta.modelName;
            }
        }

        Throwable root = findRootCause(throwable);
        ScriptException scriptEx = findScriptException(throwable);
        if (scriptEx != null) {
            p.evalLine = scriptEx.getLineNumber();
            p.column = scriptEx.getColumnNumber();
            if (p.evalLine > 0 && meta != null) {
                p.originalEstLine = Math.max(1, p.evalLine - meta.prependedLines);
            }
            if ((p.scriptPath == null || "<unnamed script>".equals(p.scriptPath))
                    && scriptEx.getFileName() != null && !scriptEx.getFileName().isEmpty()) {
                p.scriptPath = scriptEx.getFileName();
            }
        }

        p.exceptionSummary = formatThrowableHeader(throwable);
        p.rootCauseSummary = formatThrowableHeader(root);
        p.stackTrace = trimStackTrace(throwable, 24);

        if (meta != null && !meta.evaluatedSource.isEmpty() && p.evalLine > 0) {
            p.codeSnippet = buildSnippet(meta.evaluatedSource, p.evalLine, 5);
        } else if (meta != null && !meta.evaluatedSource.isEmpty()) {
            p.codeSnippet = buildSnippet(meta.evaluatedSource, 1, 8);
        }

        classify(p, throwable, root, scriptEx);
        p.suggestedFileName = buildSuggestedFileName(p, meta);
        return p;
    }

    private static void classify(ReportPayload p, Throwable top, Throwable root, ScriptException scriptEx) {
        String combined = ((top != null && top.getMessage() != null ? top.getMessage() : "")
                + "\n" + (scriptEx != null && scriptEx.getMessage() != null ? scriptEx.getMessage() : "")
                + "\n" + (root != null && root.getMessage() != null ? root.getMessage() : ""));
        String rootClass = root != null ? root.getClass().getName() : "";

        // 1. スクリプトファイル欠落 / .kt (fixRTM) 参照
        if (root instanceof FileNotFoundException || combined.contains("Failed to load script")) {
            p.diagnosisId = "SCRIPT_FILE_MISSING_OR_KT";
            p.detailToken = p.scriptPath;
            return;
        }

        // 2. GLStateManager メソッド名不一致 (Angelica / hi03 実例)
        Matcher mGlsm = PAT_GLSM_FUNC.matcher(combined);
        if (mGlsm.find()) {
            p.diagnosisId = "GLSM_METHOD_MISMATCH";
            p.detailToken = mGlsm.group(1);
            return;
        }

        // 3. Java パッケージ解決失敗 (SAR_Train / KHR5000 実例)
        Matcher mPkg = PAT_PKG_UNDEF.matcher(combined);
        if (mPkg.find()) {
            p.diagnosisId = "TYPE_PACKAGE_UNDEFINED";
            p.detailToken = mPkg.group(1);
            return;
        }

        // 4. SyntaxError
        if (combined.contains("SyntaxError") || combined.contains("Expected ") && combined.contains("but found")) {
            p.diagnosisId = "SYNTAX_ERROR";
            return;
        }

        // 5. ReferenceError
        if (combined.contains("ReferenceError")) {
            p.diagnosisId = "REF_NOT_DEFINED";
            Matcher m = PAT_NOT_DEFINED.matcher(combined);
            if (m.find()) {
                p.detailToken = m.group(1);
            }
            return;
        }

        // 6. TypeError: null / undefined property access
        Matcher mNull = PAT_NULL_PROP.matcher(combined);
        if (mNull.find()) {
            p.diagnosisId = "TYPE_NULL_ACCESS";
            p.detailToken = mNull.group(1);
            return;
        }

        // 7. TypeError: not a function
        Matcher mNotFunc = PAT_NOT_FUNCTION.matcher(combined);
        if (mNotFunc.find()) {
            p.diagnosisId = "TYPE_NOT_FUNCTION";
            p.detailToken = mNotFunc.group(1);
            return;
        }

        // 8. NoSuchMethodException
        if (root instanceof NoSuchMethodException || combined.contains("NoSuchMethodException")) {
            p.diagnosisId = "NO_SUCH_METHOD";
            Matcher m = PAT_NO_SUCH_FUNC.matcher(combined);
            if (m.find()) {
                p.detailToken = m.group(1);
            } else {
                p.detailToken = p.functionName;
            }
            return;
        }

        // 9. ClassNotFoundException / NoClassDefFoundError
        if (root instanceof ClassNotFoundException || root instanceof NoClassDefFoundError
                || rootClass.contains("ClassNotFoundException") || rootClass.contains("NoClassDefFoundError")) {
            p.diagnosisId = "CLASS_NOT_FOUND";
            p.detailToken = root != null && root.getMessage() != null ? root.getMessage() : "";
            return;
        }

        // 10. ClassCastException
        if (root instanceof ClassCastException) {
            p.diagnosisId = "CAST_ERROR";
            p.detailToken = root.getMessage() != null ? root.getMessage() : "";
            return;
        }

        // 11. IndexOutOfBoundsException
        if (root instanceof IndexOutOfBoundsException) {
            p.diagnosisId = "INDEX_OOB";
            p.detailToken = root.getMessage() != null ? root.getMessage() : "";
            return;
        }

        // 12. NullPointerException (Java 側)
        if (root instanceof NullPointerException) {
            p.diagnosisId = "JAVA_NPE";
            p.detailToken = root.getMessage() != null ? root.getMessage() : "";
            return;
        }

        // 13. OpenGL / LWJGL
        if (combined.contains("OpenGL") || combined.contains("GL11") || combined.contains("Stack overflow")
                || combined.contains("Stack underflow")) {
            p.diagnosisId = "GL_OR_LWJGL_ERROR";
            return;
        }

        p.diagnosisId = "UNKNOWN";
    }

    public static String formatReportText(ReportPayload p, boolean ja) {
        StringBuilder sb = new StringBuilder(2048);
        sb.append("================================================================================\n");
        sb.append(" CrossTie Script Crash Report\n");
        sb.append("================================================================================\n");
        if (ja) {
            sb.append("発生日時       : ").append(p.timestamp).append('\n');
            sb.append("対象Mod        : ").append(p.sourceMod).append('\n');
            sb.append("発生スクリプト : ").append(p.scriptPath).append('\n');
            if (!p.locationSummary.isEmpty()) {
                sb.append("モデル / 場所  : ").append(p.locationSummary).append('\n');
            }
            sb.append("実行関数       : ").append(p.functionName);
            if (p.evalLine > 0) {
                sb.append(" (評価行: ").append(p.evalLine);
                if (p.originalEstLine > 0 && p.originalEstLine != p.evalLine) {
                    sb.append(" / 元ファイル推定行: ").append(p.originalEstLine);
                }
                if (p.column >= 0) {
                    sb.append(", 列: ").append(p.column);
                }
                sb.append(')');
            }
            sb.append("\n\n");
            sb.append("--------------------------------------------------------------------------------\n");
            sb.append("■ わかりやすい原因\n");
            sb.append("--------------------------------------------------------------------------------\n");
            sb.append(getCauseJa(p)).append("\n\n");
            sb.append("--------------------------------------------------------------------------------\n");
            sb.append("■ 確実な修正方法\n");
            sb.append("--------------------------------------------------------------------------------\n");
            sb.append(getFixJa(p)).append('\n');
            if ("SCRIPT_FILE_MISSING_OR_KT".equals(p.diagnosisId)) {
                String depHint = net.suzumiya.crosstie.packmanager.PackUpdateService.INSTANCE
                        .buildMissingDependencyHintForCrash(true);
                if (depHint != null && !depHint.isEmpty()) {
                    sb.append('\n').append(depHint);
                }
            }
            if (p.isAtsAssist) {
                sb.append("\n[ATSAssistMod 補足]\n");
                sb.append("ATSAssistMod の IFTTT ブロックは 1 度エラーが発生すると自動的に停止ロック (Script Error!) されます。\n");
                sb.append("スクリプトを修正したあと、対象 IFTTT ブロックの GUI を開いて再保存するとロックが解除されます。\n");
            }
            if (!p.codeSnippet.isEmpty()) {
                sb.append("\n--------------------------------------------------------------------------------\n");
                sb.append("■ 該当コード周辺\n");
                sb.append("--------------------------------------------------------------------------------\n");
                sb.append(p.codeSnippet).append('\n');
            }
            sb.append("\n--------------------------------------------------------------------------------\n");
            sb.append("■ 技術詳細（開発者向け原文）\n");
            sb.append("--------------------------------------------------------------------------------\n");
        } else {
            sb.append("Timestamp     : ").append(p.timestamp).append('\n');
            sb.append("Target Mod    : ").append(p.sourceMod).append('\n');
            sb.append("Script        : ").append(p.scriptPath).append('\n');
            if (!p.locationSummary.isEmpty()) {
                sb.append("Model / Place : ").append(p.locationSummary).append('\n');
            }
            sb.append("Function      : ").append(p.functionName);
            if (p.evalLine > 0) {
                sb.append(" (eval line: ").append(p.evalLine);
                if (p.originalEstLine > 0 && p.originalEstLine != p.evalLine) {
                    sb.append(" / est. original line: ").append(p.originalEstLine);
                }
                if (p.column >= 0) {
                    sb.append(", col: ").append(p.column);
                }
                sb.append(')');
            }
            sb.append("\n\n");
            sb.append("--------------------------------------------------------------------------------\n");
            sb.append("# Root Cause Summary\n");
            sb.append("--------------------------------------------------------------------------------\n");
            sb.append(getCauseEn(p)).append("\n\n");
            sb.append("--------------------------------------------------------------------------------\n");
            sb.append("# Recommended Fix\n");
            sb.append("--------------------------------------------------------------------------------\n");
            sb.append(getFixEn(p)).append('\n');
            if ("SCRIPT_FILE_MISSING_OR_KT".equals(p.diagnosisId)) {
                String depHint = net.suzumiya.crosstie.packmanager.PackUpdateService.INSTANCE
                        .buildMissingDependencyHintForCrash(false);
                if (depHint != null && !depHint.isEmpty()) {
                    sb.append('\n').append(depHint);
                }
            }
            if (p.isAtsAssist) {
                sb.append("\n[ATSAssistMod Note]\n");
                sb.append("ATSAssistMod locks an IFTTT block (\"Script Error!\") after the first exception.\n");
                sb.append("After fixing the script, open the IFTTT block GUI and save it again to clear the error lock.\n");
            }
            if (!p.codeSnippet.isEmpty()) {
                sb.append("\n--------------------------------------------------------------------------------\n");
                sb.append("# Source Code Context\n");
                sb.append("--------------------------------------------------------------------------------\n");
                sb.append(p.codeSnippet).append('\n');
            }
            sb.append("\n--------------------------------------------------------------------------------\n");
            sb.append("# Technical Details (Raw Exception)\n");
            sb.append("--------------------------------------------------------------------------------\n");
        }
        sb.append("Exception : ").append(p.exceptionSummary).append('\n');
        sb.append("RootCause : ").append(p.rootCauseSummary).append('\n');
        sb.append("StackTrace:\n").append(p.stackTrace).append('\n');
        sb.append("================================================================================\n");
        return sb.toString();
    }

    private static String getCauseJa(ReportPayload p) {
        String t = p.detailToken != null ? p.detailToken : "";
        switch (p.diagnosisId) {
            case "SCRIPT_FILE_MISSING_OR_KT":
                return "[スクリプトファイル欠落 (FileNotFoundException) / 非対応拡張子]\n"
                        + "JSON または //include <...> で指定されたスクリプト \"" + t + "\" が見つかりませんでした。\n"
                        + "依存関係が不正（前提・依存モデルパックの未導入またはバージョン不足）、あるいはファイルパス指定の間違い（大文字・小文字不一致やフォルダ階層ミス）、\n"
                        + "または fixRTM 専用 (.kt) スクリプトを参照している可能性があります。";
            case "GLSM_METHOD_MISMATCH":
                return "[GLStateManager メソッド名不一致 (TypeError)]\n"
                        + "Angelica (GLSM) 環境で GLStateManager." + t + " が関数として見つかりませんでした。\n"
                        + "GL11 から GLStateManager への変換時に、メソッド名の差異（例: glPushMatrix と pushMatrix）が起きています。";
            case "TYPE_PACKAGE_UNDEFINED":
                return "[Java パッケージ参照エラー (TypeError)]\n"
                        + "undefined に対して \"" + t + "\" を読み取ろうとしました。\n"
                        + "Nashorn で Java クラスを参照する際に \"Packages.\" 接頭辞や importPackage(...) が不足している、または対象 Mod が未導入です。";
            case "SYNTAX_ERROR":
                return "[JavaScript 文法エラー (SyntaxError)]\n"
                        + "スクリプトの構文に誤りがあります。括弧 ( ) / 波括弧 { } / クォートの閉じ忘れ、全角スペース・記号の混入、\n"
                        + "または Nashorn 非対応のモダン JS 構文（?. や ?? 等）が含まれている可能性があります。";
            case "REF_NOT_DEFINED":
                return "[未定義の変数・関数参照 (ReferenceError)]\n"
                        + "\"" + t + "\" が定義されていない状態で参照されました。\n"
                        + "綴りミス、宣言漏れ、//include <...> の不足、または Java クラスの importPackage 漏れが考えられます。";
            case "TYPE_NULL_ACCESS":
                return "[Null / Undefined 参照エラー (TypeError)]\n"
                        + "値が null（空）または undefined（未定義）のオブジェクトに対して \"" + t + "\" へアクセスしました。\n"
                        + "RTM ではチャンク読み込み直後の TileEntity や、単行編成・同期前の getFormation() 等が一時的に null になることがあります。";
            case "TYPE_NOT_FUNCTION":
                return "[関数呼び出しエラー (TypeError)]\n"
                        + "\"" + t + "\" は関数ではないため呼び出せませんでした。\n"
                        + "メソッド名の綴りミス、Java メソッドの引数型・個数の不一致、または存在しない Java クラスを Packages. 経由で参照している可能性があります。";
            case "NO_SUCH_METHOD":
                return "[必須関数が見つかりません (NoSuchMethodException)]\n"
                        + "Mod が呼び出そうとした関数 \"" + t + "\" がスクリプトのトップレベルに定義されていません。";
            case "CLASS_NOT_FOUND":
                return "[Java クラスが見つかりません (ClassNotFoundException)]\n"
                        + "スクリプトが参照した Java クラス (" + t + ") が現在の環境に存在しません。\n"
                        + "依存 Mod の未導入、パッケージ名タイポ、または 1.12.2 専用クラスを 1.7.10 で呼んでいる可能性があります。";
            case "CAST_ERROR":
                return "[戻り値の型不一致 (ClassCastException)]\n"
                        + "JavaScript から Java 側へ返した値の型が期待と一致しません (" + t + ")。";
            case "INDEX_OOB":
                return "[配列・リストの範囲外アクセス (IndexOutOfBoundsException)]\n"
                        + "配列・リスト・編成 (Formation) の要素数を超えたインデックスにアクセスしました (" + t + ")。";
            case "JAVA_NPE":
                return "[Java 側 NullPointerException]\n"
                        + "スクリプトから呼び出した Java メソッド内部で null 参照が発生しました。\n"
                        + "スクリプト側から null 引数を渡したか、対象のエンティティ/ワールドが未初期化の状態です。";
            case "GL_OR_LWJGL_ERROR":
                return "[OpenGL / 描画ステートエラー]\n"
                        + "OpenGL の行列スタック (glPushMatrix / glPopMatrix) の不均衡、または Angelica / lwjgl3ify 環境との描画ステート競合が発生しました。";
            default:
                return "[スクリプト実行エラー]\n"
                        + "JavaScript の評価または実行中に予期しない例外が発生しました。下記の技術詳細と該当コード周辺を確認してください。";
        }
    }

    private static String getFixJa(ReportPayload p) {
        String t = p.detailToken != null ? p.detailToken : "";
        switch (p.diagnosisId) {
            case "SCRIPT_FILE_MISSING_OR_KT":
                return "1. このモデルパックが必要とする前提・依存パックが mods フォルダに入っているか確認してください。\n"
                        + "2. ZIP 内のパスと JSON の scriptPath（大文字・小文字を含む）が完全一致しているか確認してください。\n"
                        + "3. 拡張子が .kt の場合、fixRTM (1.12.2) 専用スクリプトのため 1.7.10 版パックを使用するか .js 版へ差し替えてください。";
            case "GLSM_METHOD_MISMATCH":
                return "1. 該当行で GL11." + t + " / GLStateManager." + t + " を直接呼んでいる箇所を確認してください。\n"
                        + "2. Angelica 環境の GLStateManager では \"gl\" 接頭辞の有無が異なるメソッドがあります（例: GL11.glPushMatrix() を使う等）。\n"
                        + "3. CrossTie の ScriptGlRedirector の変換漏れが疑われる場合は、このレポートを添えて報告してください。";
            case "TYPE_PACKAGE_UNDEFINED":
                return "1. 該当行の Java パッケージ参照の先頭に \"Packages.\" を付けてください（例: Packages.jp.ngt.rtm... / Packages.net.minecraft...）。\n"
                        + "2. またはファイル先頭に importPackage(Packages.jp.ngt.rtm); などを明記してください。\n"
                        + "3. 別 Mod のパッケージを参照している場合は、その Mod が導入されているか確認してください。";
            case "SYNTAX_ERROR":
                return "1. 該当行とその 1〜2 行前を確認し、括弧 ( ) { } [ ] やクォート \" ' の閉じ忘れ・余分なカンマを修正してください。\n"
                        + "2. 全角スペースや全角記号（；（）など）が混入していないかエディタで確認してください。\n"
                        + "3. オプショナルチェーン (?.) や Null 合体演算子 (??) 等の新しい JS 構文は ES5 構文へ書き換えてください。";
            case "REF_NOT_DEFINED":
                return "1. \"" + t + "\" の綴りミス（大文字・小文字含む）がないか確認してください。\n"
                        + "2. 変数なら var " + t + " = ... で宣言されているか、外部ライブラリなら //include <...> が正しいか確認してください。\n"
                        + "3. Java クラスの場合は importPackage(...) または Packages.フルパス." + t + " で参照してください。";
            case "TYPE_NULL_ACCESS":
                return "1. \"" + t + "\" にアクセスする直前に null / undefined チェックを入れてください。\n"
                        + "   【修正例】\n"
                        + "   if (obj == null) return;\n"
                        + "   obj." + t + "...\n"
                        + "2. 編成 (getFormation()) や TileEntity を取得する場合は、単行時・未ロード時に null が返る前提でガードしてください。";
            case "TYPE_NOT_FUNCTION":
                return "1. \"" + t + "\" のメソッド名タイポと、引数の数・型（int/float/String 等）を確認してください。\n"
                        + "2. Java クラスを Packages.xxx.ClassName で参照している場合、パッケージ名・クラス名が正しいか確認してください。";
            case "NO_SUCH_METHOD":
                return "1. スクリプトのトップレベルに function " + t + "(...) { ... } を定義してください。\n"
                        + "2. ATSAssistMod の場合は function doThat(tile, train, first) { ... } の形式が必要です。";
            case "CLASS_NOT_FOUND":
                return "1. 必要な前提 Mod が導入されているか確認してください。\n"
                        + "2. 1.12.2 向けのクラスパスを 1.7.10 環境でそのまま使っていないか確認してください。";
            case "CAST_ERROR":
                return "1. 関数の return 値が Java 側の期待型（Double / Float / Integer / Boolean / String）と一致しているか確認してください。\n"
                        + "2. 数値は Number(...) や Math 演算で明示的に数値型として返してください。";
            case "INDEX_OOB":
                return "1. 配列・リストへアクセスする前に if (idx >= 0 && idx < list.size()) の境界チェックを追加してください。";
            case "JAVA_NPE":
                return "1. 呼び出している Java メソッドへ渡す引数が null でないか確認してください。\n"
                        + "2. ワールドやエンティティ参照前に if (entity == null || entity.worldObj == null) return; を入れてください。";
            case "GL_OR_LWJGL_ERROR":
                return "1. GL11.glPushMatrix() と GL11.glPopMatrix() の回数が全ての分岐（return 含む）で一致しているか確認してください。";
            default:
                return "1. 「該当コード周辺」の \">\" マークが付いた行を確認してください。\n"
                        + "2. 原因が特定しにくい場合は、このレポートファイルを添えてパック作者または CrossTie へ共有してください。";
        }
    }

    private static String getCauseEn(ReportPayload p) {
        String t = p.detailToken != null ? p.detailToken : "";
        switch (p.diagnosisId) {
            case "SCRIPT_FILE_MISSING_OR_KT":
                return "[Missing Script (FileNotFoundException) / Unsupported Extension]\n"
                        + "The script \"" + t + "\" referenced by JSON or //include <...> could not be found.\n"
                        + "This is commonly caused by missing/outdated dependency packs, an incorrect file path (typo or case mismatch), or referencing a fixRTM-only (.kt) script.";
            case "GLSM_METHOD_MISMATCH":
                return "[GLStateManager Method Mismatch (TypeError)]\n"
                        + "GLStateManager." + t + " is not a function under Angelica (GLSM).\n"
                        + "There is a naming mismatch between raw GL11 calls and Angelica's GLStateManager API.";
            case "TYPE_PACKAGE_UNDEFINED":
                return "[Java Package Reference Error (TypeError)]\n"
                        + "Attempted to read \"" + t + "\" from undefined.\n"
                        + "The script likely omitted the \"Packages.\" prefix or importPackage(...), or the target mod is not installed.";
            case "SYNTAX_ERROR":
                return "[JavaScript Syntax Error]\n"
                        + "Invalid JavaScript syntax (unclosed brackets/quotes, full-width characters, or modern JS syntax unsupported by Nashorn).";
            case "REF_NOT_DEFINED":
                return "[Undefined Identifier (ReferenceError)]\n"
                        + "\"" + t + "\" is not defined (typo, missing declaration, missing //include, or missing importPackage).";
            case "TYPE_NULL_ACCESS":
                return "[Null / Undefined Access (TypeError)]\n"
                        + "Tried to access \"" + t + "\" on a null or undefined value.\n"
                        + "In RTM, unloaded TileEntities or single-car getFormation() calls may temporarily return null.";
            case "TYPE_NOT_FUNCTION":
                return "[Not a Function (TypeError)]\n"
                        + "\"" + t + "\" is not callable (method typo, Java overload mismatch, or unresolved Packages.* class).";
            case "NO_SUCH_METHOD":
                return "[Missing Required Function (NoSuchMethodException)]\n"
                        + "The required top-level function \"" + t + "\" is not defined in this script.";
            case "CLASS_NOT_FOUND":
                return "[Java Class Not Found]\n"
                        + "Referenced Java class (" + t + ") does not exist in this runtime (missing mod, typo, or 1.12.2-only class).";
            case "CAST_ERROR":
                return "[Return Type Mismatch (ClassCastException)]\n"
                        + "The value returned from JavaScript does not match the Java type expected by the caller (" + t + ").";
            case "INDEX_OOB":
                return "[Index Out of Bounds]\n"
                        + "Accessed an array, list, or formation index outside its valid range (" + t + ").";
            case "JAVA_NPE":
                return "[Java NullPointerException]\n"
                        + "A Java method invoked from the script threw NullPointerException (null argument or uninitialized world/entity).";
            case "GL_OR_LWJGL_ERROR":
                return "[OpenGL / Rendering State Error]\n"
                        + "Unbalanced glPushMatrix/glPopMatrix or GL state conflict with Angelica/lwjgl3ify.";
            default:
                return "[Script Execution Error]\n"
                        + "An unexpected exception occurred while evaluating or executing the script. See technical details below.";
        }
    }

    private static String getFixEn(ReportPayload p) {
        String t = p.detailToken != null ? p.detailToken : "";
        switch (p.diagnosisId) {
            case "SCRIPT_FILE_MISSING_OR_KT":
                return "1. Verify that all required dependency model packs are installed in the mods folder.\n"
                        + "2. Check exact path and letter casing inside the ZIP archive.\n"
                        + "3. If the file ends with .kt, it is for fixRTM (1.12.2); use a 1.7.10 pack or JS equivalent.";
            case "GLSM_METHOD_MISMATCH":
                return "1. Inspect the GL11." + t + " / GLStateManager." + t + " call on the highlighted line.\n"
                        + "2. Prefer standard GL11 calls supported by CrossTie's ScriptGlRedirector, or report this file if a redirect is missing.";
            case "TYPE_PACKAGE_UNDEFINED":
                return "1. Prefix Java packages with \"Packages.\" (e.g. Packages.jp.ngt.rtm... / Packages.net.minecraft...).\n"
                        + "2. Or add importPackage(Packages.jp.ngt.rtm); at the top of the script.";
            case "SYNTAX_ERROR":
                return "1. Check matching (), {}, [], quotes, and commas around the highlighted line.\n"
                        + "2. Replace unsupported modern operators (?., ??, etc.) with Nashorn-compatible ES5 syntax.";
            case "REF_NOT_DEFINED":
                return "1. Check spelling and case of \"" + t + "\".\n"
                        + "2. Ensure it is declared, included via //include <...>, or imported via importPackage(...).";
            case "TYPE_NULL_ACCESS":
                return "1. Add a null check before accessing \"" + t + "\":\n"
                        + "   if (obj == null) return;\n"
                        + "   obj." + t + "...";
            case "TYPE_NOT_FUNCTION":
                return "1. Check the method name and argument count/types for \"" + t + "\".\n"
                        + "2. Verify that any Packages.* class path resolves to an actual Java class.";
            case "NO_SUCH_METHOD":
                return "1. Define function " + t + "(...) { ... } at the top level of the script.\n"
                        + "2. For ATSAssistMod IFTTT scripts, define: function doThat(tile, train, first) { ... }";
            case "CLASS_NOT_FOUND":
                return "1. Ensure the required dependency mod is installed and matches Minecraft 1.7.10.";
            case "CAST_ERROR":
                return "1. Ensure the function returns the exact expected primitive/object type.";
            case "INDEX_OOB":
                return "1. Guard index access with: if (idx >= 0 && idx < list.size()) { ... }";
            case "JAVA_NPE":
                return "1. Guard null arguments and entity/world references (if (entity == null || entity.worldObj == null) return;).";
            case "GL_OR_LWJGL_ERROR":
                return "1. Verify every GL11.glPushMatrix() has a matching GL11.glPopMatrix() on all code paths.";
            default:
                return "1. Check the line marked with '>' in Source Code Context.\n"
                        + "2. Share this report file with the pack author or CrossTie developer if needed.";
        }
    }

    private static Throwable findRootCause(Throwable t) {
        if (t == null) {
            return null;
        }
        Throwable cur = t;
        int guard = 0;
        while (cur.getCause() != null && cur.getCause() != cur && guard++ < 16) {
            cur = cur.getCause();
        }
        return cur;
    }

    private static ScriptException findScriptException(Throwable t) {
        Throwable cur = t;
        int guard = 0;
        while (cur != null && guard++ < 16) {
            if (cur instanceof ScriptException) {
                return (ScriptException) cur;
            }
            cur = cur.getCause();
        }
        return null;
    }

    private static String formatThrowableHeader(Throwable t) {
        if (t == null) {
            return "null";
        }
        String msg = t.getMessage();
        if (msg != null) {
            // ScriptUtil がスクリプト全文をメッセージに連結するのを 1 行目だけで打ち切る
            int nl = msg.indexOf('\n');
            if (nl >= 0) {
                msg = msg.substring(0, nl).trim();
            }
            if (msg.length() > 300) {
                msg = msg.substring(0, 300) + "...";
            }
        }
        return t.getClass().getName() + (msg != null && !msg.isEmpty() ? ": " + msg : "");
    }

    private static String trimStackTrace(Throwable t, int maxLines) {
        if (t == null) {
            return "";
        }
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        String[] lines = sw.toString().split("\\r?\\n");
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (int i = 0; i < lines.length && count < maxLines; i++) {
            String line = lines[i];
            // ScriptUtil のスクリプト全文ダンプ行を省く
            if (i > 0 && !line.startsWith("\tat ") && !line.startsWith("Caused by:") && !line.startsWith("\t... ")) {
                continue;
            }
            sb.append("  ").append(line).append('\n');
            count++;
        }
        return sb.toString();
    }

    private static String buildSnippet(String source, int targetLine, int radius) {
        String[] lines = source.split("\\r?\\n", -1);
        if (lines.length == 0) {
            return "";
        }
        int start = Math.max(1, targetLine - radius);
        int end = Math.min(lines.length, targetLine + radius);
        StringBuilder sb = new StringBuilder();
        for (int ln = start; ln <= end; ln++) {
            String content = lines[ln - 1];
            if (content.length() > 240) {
                content = content.substring(0, 240) + "...";
            }
            sb.append(ln == targetLine ? "> " : "  ");
            sb.append(String.format(Locale.ROOT, "%4d | %s\n", ln, content));
        }
        return sb.toString();
    }

    private static String buildSuggestedFileName(ReportPayload p, ScriptOriginMeta meta) {
        String ts = p.timestamp.replace(':', '-').replace(' ', '_');
        if (ts.isEmpty()) {
            ts = "report";
        }
        String prefix = p.isAtsAssist ? "ATSAssist" : (ScriptOriginMeta.MOD_MCTE.equals(p.sourceMod) ? "MCTE" : "RTM");
        String tag;
        if (meta != null && meta.isAtsAssist()) {
            tag = String.format("IFTTT_%d_%d_%d_%s", meta.x, meta.y, meta.z,
                    meta.iftttScriptName.isEmpty() ? "script" : meta.iftttScriptName);
        } else if (meta != null && !meta.modelName.isEmpty()) {
            tag = meta.modelName;
        } else {
            String path = p.scriptPath;
            int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
            tag = slash >= 0 ? path.substring(slash + 1) : path;
        }
        tag = tag.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (tag.length() > 48) {
            tag = tag.substring(0, 48);
        }
        if (tag.isEmpty()) {
            tag = "script";
        }
        return ts + "_" + prefix + "_" + tag + ".txt";
    }
}
