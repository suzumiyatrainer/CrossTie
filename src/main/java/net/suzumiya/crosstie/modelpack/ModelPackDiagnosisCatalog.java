package net.suzumiya.crosstie.modelpack;

import java.io.FileNotFoundException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * RTM (KaizPatchX) / NGTLib の非 JS モデルパックエラー（JSON 構文エラー・3D モデル欠落/書式異常・
 * ModelSet/TextureSet 構築エラー・zip 破損等）を自動分類し、 日本語 /
 * 英語で分かりやすい原因・該当コード抜粋・確実な修正手順を生成する診断カタログ。
 */
public final class ModelPackDiagnosisCatalog {

    private static final Pattern PAT_LINE_COL = Pattern.compile("at line (\\d+) column (\\d+)");
    private static final Pattern PAT_JSON_PATH = Pattern.compile("path (\\$[^\\s\\)]+)");
    private static final Pattern PAT_MODEL_LINE = Pattern.compile("line (\\d+)");
    private static final Pattern PAT_PAREN_EXTRACT = Pattern.compile("\\(([^()]+)\\)\\s*$");
    private static final Pattern PAT_FAILED_MODEL = Pattern
            .compile("(?:Can't|Failed to) load model\\s*:\\s*([^\\r\\n]+)");
    private static final Pattern PAT_PACK_ARCHIVE = Pattern.compile("([^\\\\/]+\\.(?:zip|jar))(?:[\\\\/]|$)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PAT_TYPE_MISMATCH = Pattern
            .compile("Expected ([A-Z_a-z ]+?) but was ([A-Z_a-z ]+?)(?: at line|$)");

    private ModelPackDiagnosisCatalog() {
    }

    public static final class ReportPayload {
        public String timestamp = "";
        public String stageHint = "";
        public String packName = "";
        public String jsonPath = "";
        public String modelName = "";
        public String assetPath = "";
        public String diagnosisId = "UNKNOWN_MODELPACK_ERROR";
        public String category = "ModelPack";
        public String detailToken = "";
        public int errorLine = -1;
        public int errorColumn = -1;
        public String jsonFieldPath = "";
        public String codeSnippet = "";
        public String exceptionSummary = "";
        public String rootCauseSummary = "";
        public String stackTrace = "";
        public String suggestedFileName = "";
    }

    public static ReportPayload buildPayload(Throwable throwable, ModelPackLoadContext.Entry jsonCtx,
            String stageHint) {
        ReportPayload p = new ReportPayload();
        p.timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date());
        p.stageHint = stageHint != null ? stageHint : "";

        // 1. 例外チェーン全体から 5 要素を抽出
        Throwable root = unwrapRootCause(throwable);
        extractChainMetadata(throwable, p);

        if ((p.jsonPath == null || p.jsonPath.isEmpty()) && jsonCtx != null && !jsonCtx.filePath.isEmpty()) {
            p.jsonPath = jsonCtx.filePath;
        }
        if ((p.packName == null || p.packName.isEmpty()) && p.jsonPath != null && !p.jsonPath.isEmpty()) {
            p.packName = extractPackName(p.jsonPath);
        }

        p.exceptionSummary = formatThrowableHeader(throwable);
        p.rootCauseSummary = formatThrowableHeader(root);
        p.stackTrace = trimStackTrace(throwable, 28);

        // 2. 診断分類 & 行・列・スニペット抽出
        classify(throwable, root, jsonCtx, p);

        // 3. ファイル名決定
        String tsPart = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
        String targetBase = !p.modelName.isEmpty() ? p.modelName
                : (!p.jsonPath.isEmpty() ? baseName(p.jsonPath)
                        : (!p.assetPath.isEmpty() ? baseName(p.assetPath)
                                : (!p.packName.isEmpty() ? p.packName : "ModelPack")));
        p.suggestedFileName = tsPart + "_" + sanitizeFilePart(p.category) + "_" + sanitizeFilePart(targetBase) + ".txt";
        return p;
    }

    private static void extractChainMetadata(Throwable top, ReportPayload p) {
        Throwable cur = top;
        int depth = 0;
        while (cur != null && depth < 16) {
            String cls = cur.getClass().getName();
            String msg = cur.getMessage() != null ? cur.getMessage() : "";

            if (cls.endsWith("ModelPackException")) {
                if (msg.startsWith("Can't load model")) {
                    String inner = extractLastParens(msg);
                    if (!inner.isEmpty() && p.jsonPath.isEmpty()) {
                        p.jsonPath = inner;
                    }
                } else if (msg.startsWith("On construct ModelSet") || msg.startsWith("Can't find model file")) {
                    String inner = extractLastParens(msg);
                    if (!inner.isEmpty() && p.modelName.isEmpty()) {
                        p.modelName = inner;
                    }
                } else if (msg.startsWith("On create renderer") || msg.startsWith("[RTM] Can't load class")) {
                    String inner = extractLastParens(msg);
                    if (!inner.isEmpty() && p.assetPath.isEmpty()) {
                        p.assetPath = inner;
                    }
                }
            } else if (cls.endsWith("NGTFileLoadException")) {
                if (msg.startsWith("[TextureManager] Failed to load :")) {
                    String fn = msg.substring("[TextureManager] Failed to load :".length()).trim();
                    if (!fn.isEmpty() && p.jsonPath.isEmpty()) {
                        p.jsonPath = fn;
                    }
                }
            } else if (cls.endsWith("ModelFormatException")) {
                Matcher m = PAT_FAILED_MODEL.matcher(msg);
                if (m.find() && p.assetPath.isEmpty()) {
                    p.assetPath = m.group(1).trim();
                }
                Matcher ml = PAT_MODEL_LINE.matcher(msg);
                if (ml.find() && p.errorLine < 0) {
                    p.errorLine = parseIntSafe(ml.group(1), -1);
                }
            } else if (cur instanceof FileNotFoundException) {
                if (!msg.isEmpty() && p.assetPath.isEmpty()) {
                    p.assetPath = msg.trim();
                }
            }

            // Gson の line / column / path 抽出
            if (p.errorLine < 0) {
                Matcher mLC = PAT_LINE_COL.matcher(msg);
                if (mLC.find()) {
                    p.errorLine = parseIntSafe(mLC.group(1), -1);
                    p.errorColumn = parseIntSafe(mLC.group(2), -1);
                }
            }
            if (p.jsonFieldPath.isEmpty()) {
                Matcher mPath = PAT_JSON_PATH.matcher(msg);
                if (mPath.find()) {
                    p.jsonFieldPath = mPath.group(1);
                }
            }

            cur = cur.getCause();
            depth++;
        }
    }

    private static void classify(Throwable top, Throwable root, ModelPackLoadContext.Entry jsonCtx, ReportPayload p) {
        String fullText = collectAllMessages(top);
        String rootCls = root.getClass().getName();
        String rootMsg = root.getMessage() != null ? root.getMessage() : "";
        String stackText = p.stackTrace;

        // 1. JSON 構文 / パースエラー系
        boolean isJsonError = hasInChain(top, "JsonSyntaxException") || hasInChain(top, "JsonParseException")
                || hasInChain(top, "MalformedJsonException") || fullText.contains("Can't load json :");
        if (isJsonError) {
            p.category = "JSON";
            String rawJson = (jsonCtx != null) ? jsonCtx.rawJson : "";
            if (!rawJson.isEmpty() && p.errorLine > 0) {
                p.codeSnippet = buildJsonSnippet(rawJson, p.errorLine, p.errorColumn, 5);
            }

            Matcher tm = PAT_TYPE_MISMATCH.matcher(fullText);
            if (tm.find()) {
                p.diagnosisId = "JSON_TYPE_MISMATCH";
                p.detailToken = tm.group(1).trim() + " vs " + tm.group(2).trim();
                return;
            }
            if (rawJson.startsWith("\uFEFF") || containsJsonCommentNear(rawJson, p.errorLine)) {
                p.diagnosisId = "JSON_BOM_OR_COMMENT";
                p.detailToken = rawJson.startsWith("\uFEFF") ? "UTF-8 BOM" : "// or /* comment";
                return;
            }
            String fullwidth = detectFullwidthCharNear(rawJson, p.errorLine);
            if (fullwidth != null) {
                p.diagnosisId = "JSON_FULLWIDTH_CHAR";
                p.detailToken = fullwidth;
                return;
            }
            if (detectTrailingCommaNear(rawJson, p.errorLine)) {
                p.diagnosisId = "JSON_TRAILING_COMMA";
                p.detailToken = "line " + p.errorLine;
                return;
            }
            if (fullText.contains("Expected ',' or '}'") || fullText.contains("Expected ',' or ']'")
                    || fullText.contains("Expected ':'") || fullText.contains("Unterminated object")
                    || fullText.contains("Unterminated array") || fullText.contains("Expected name")) {
                p.diagnosisId = "JSON_MISSING_COMMA_OR_COLON";
                p.detailToken = extractShortReason(rootMsg);
                return;
            }
            p.diagnosisId = "JSON_SYNTAX_GENERIC";
            p.detailToken = extractShortReason(rootMsg);
            return;
        }

        // 2. JSON ファイル名規約ミス（typeMap.get(type) == null による NPE）
        if (root instanceof NullPointerException && stackText.contains("ModelPackManager.registerModelset")) {
            p.category = "JSON";
            p.diagnosisId = "JSON_UNKNOWN_MODEL_TYPE";
            p.detailToken = baseName(p.jsonPath);
            return;
        }

        // 3. TextureSet の .png 拡張子漏れ（StringIndexOutOfBoundsException）
        if (root instanceof StringIndexOutOfBoundsException && stackText.contains("TextureSet.<init>")) {
            p.category = "Texture";
            p.diagnosisId = "TEXTURE_LIGHT_EXT_MISSING";
            p.detailToken = p.modelName;
            return;
        }

        // 4. ModelObject の textures 配列不一致
        if ((root instanceof ArrayIndexOutOfBoundsException || root instanceof NullPointerException)
                && stackText.contains("ModelObject.<init>")) {
            p.category = "Texture";
            p.diagnosisId = "TEXTURE_ARRAY_MISMATCH";
            p.detailToken = rootCls.substring(rootCls.lastIndexOf('.') + 1);
            return;
        }

        // 5. 3D モデル欠落
        if (fullText.contains("Can't find model file")
                || (hasInChain(top, "ModelFormatException") && root instanceof FileNotFoundException)
                || (root instanceof FileNotFoundException && (p.assetPath.contains("models/")
                        || p.assetPath.endsWith(".mqo") || p.assetPath.endsWith(".obj") || p.assetPath.endsWith(".mqoz")
                        || p.assetPath.endsWith(".ngto") || p.assetPath.endsWith(".ngtz")))) {
            p.category = "Model";
            p.diagnosisId = "MODEL_FILE_NOT_FOUND";
            p.detailToken = !p.assetPath.isEmpty() ? p.assetPath : p.modelName;
            return;
        }

        // 6. 3D モデル構文・フォーマットエラー
        if (hasInChain(top, "ModelFormatException")) {
            p.category = "ModelFormat";
            p.diagnosisId = "MODEL_FORMAT_ERROR";
            p.detailToken = extractShortReason(rootMsg);
            return;
        }

        // 7. zip / パックアーカイブ読込エラー
        if ("FIXFileLoader".equals(p.stageHint) || stackText.contains("FIXFileLoader.loadModelPack")) {
            p.category = "Archive";
            p.diagnosisId = "PACK_ARCHIVE_LOAD_ERROR";
            p.detailToken = extractShortReason(rootMsg);
            return;
        }

        // 8. ModelSet 構築 / クラス読込エラー
        if (fullText.contains("On construct ModelSet") || fullText.contains("Can't load class")) {
            p.category = "ModelSet";
            p.diagnosisId = "MODELSET_CONSTRUCT_ERROR";
            p.detailToken = rootCls.substring(rootCls.lastIndexOf('.') + 1);
            return;
        }

        p.category = "ModelPack";
        p.diagnosisId = "UNKNOWN_MODELPACK_ERROR";
        p.detailToken = rootCls.substring(rootCls.lastIndexOf('.') + 1);
    }

    public static String formatReportText(ReportPayload p, boolean ja) {
        StringBuilder sb = new StringBuilder(2048);
        if (ja) {
            sb.append("======================================================================\n");
            sb.append("  CrossTie モデルパック診断レポート (JSON / 3Dモデル / テクスチャ)\n");
            sb.append("======================================================================\n");
            sb.append("発生日時        : ").append(p.timestamp).append('\n');
            sb.append("診断カテゴリ    : ").append(p.diagnosisId).append('\n');
            if (!p.packName.isEmpty()) {
                sb.append("対象パック      : ").append(p.packName).append('\n');
            }
            if (!p.jsonPath.isEmpty()) {
                sb.append("JSONファイル    : ").append(p.jsonPath).append('\n');
            }
            if (!p.modelName.isEmpty()) {
                sb.append("モデル名        : ").append(p.modelName).append('\n');
            }
            if (!p.assetPath.isEmpty()) {
                sb.append("対象アセット    : ").append(p.assetPath).append('\n');
            }
            if (p.errorLine > 0) {
                sb.append("エラー位置      : ").append(p.errorLine).append(" 行目");
                if (p.errorColumn > 0) {
                    sb.append(" ").append(p.errorColumn).append(" 列目付近");
                }
                if (!p.jsonFieldPath.isEmpty()) {
                    sb.append(" (JSONパス: ").append(p.jsonFieldPath).append(')');
                }
                sb.append('\n');
            }
            sb.append('\n');
            sb.append("----------------------------------------------------------------------\n");
            sb.append("[1] わかりやすいクラッシュ要因\n");
            sb.append("----------------------------------------------------------------------\n");
            sb.append(getCauseDescriptionJa(p)).append("\n\n");

            sb.append("----------------------------------------------------------------------\n");
            sb.append("[2] 確実な修正方法\n");
            sb.append("----------------------------------------------------------------------\n");
            sb.append(getFixGuideJa(p)).append("\n\n");
            if ("MODEL_FILE_NOT_FOUND".equals(p.diagnosisId)
                    || (p.rootCauseSummary != null && p.rootCauseSummary.contains("FileNotFoundException"))) {
                String depHint = net.suzumiya.crosstie.packmanager.PackUpdateService.INSTANCE
                        .buildMissingDependencyHintForCrash(true);
                if (depHint != null && !depHint.isEmpty()) {
                    sb.append(depHint).append('\n');
                }
            }

            if (!p.codeSnippet.isEmpty()) {
                sb.append("----------------------------------------------------------------------\n");
                sb.append("[3] 問題箇所の抜粋 (前後5行)\n");
                sb.append("----------------------------------------------------------------------\n");
                sb.append(p.codeSnippet).append("\n\n");
            }

            sb.append("----------------------------------------------------------------------\n");
            sb.append("[4] 技術詳細 (原文例外・スタックトレース)\n");
            sb.append("----------------------------------------------------------------------\n");
            sb.append("捕捉例外 : ").append(p.exceptionSummary).append('\n');
            sb.append("根本原因 : ").append(p.rootCauseSummary).append("\n\n");
            sb.append(p.stackTrace).append('\n');
        } else {
            sb.append("======================================================================\n");
            sb.append("  CrossTie ModelPack Diagnostic Report (JSON / 3D Model / Texture)\n");
            sb.append("======================================================================\n");
            sb.append("Timestamp       : ").append(p.timestamp).append('\n');
            sb.append("Diagnosis ID    : ").append(p.diagnosisId).append('\n');
            if (!p.packName.isEmpty()) {
                sb.append("Model Pack      : ").append(p.packName).append('\n');
            }
            if (!p.jsonPath.isEmpty()) {
                sb.append("JSON File       : ").append(p.jsonPath).append('\n');
            }
            if (!p.modelName.isEmpty()) {
                sb.append("Model Name      : ").append(p.modelName).append('\n');
            }
            if (!p.assetPath.isEmpty()) {
                sb.append("Target Asset    : ").append(p.assetPath).append('\n');
            }
            if (p.errorLine > 0) {
                sb.append("Error Location  : line ").append(p.errorLine);
                if (p.errorColumn > 0) {
                    sb.append(", column ").append(p.errorColumn);
                }
                if (!p.jsonFieldPath.isEmpty()) {
                    sb.append(" (JSON path: ").append(p.jsonFieldPath).append(')');
                }
                sb.append('\n');
            }
            sb.append('\n');
            sb.append("----------------------------------------------------------------------\n");
            sb.append("[1] Plain-Language Cause\n");
            sb.append("----------------------------------------------------------------------\n");
            sb.append(getCauseDescriptionEn(p)).append("\n\n");

            sb.append("----------------------------------------------------------------------\n");
            sb.append("[2] Reliable Fix Steps\n");
            sb.append("----------------------------------------------------------------------\n");
            sb.append(getFixGuideEn(p)).append("\n\n");
            if ("MODEL_FILE_NOT_FOUND".equals(p.diagnosisId)
                    || (p.rootCauseSummary != null && p.rootCauseSummary.contains("FileNotFoundException"))) {
                String depHint = net.suzumiya.crosstie.packmanager.PackUpdateService.INSTANCE
                        .buildMissingDependencyHintForCrash(false);
                if (depHint != null && !depHint.isEmpty()) {
                    sb.append(depHint).append('\n');
                }
            }

            if (!p.codeSnippet.isEmpty()) {
                sb.append("----------------------------------------------------------------------\n");
                sb.append("[3] Source Snippet (±5 lines)\n");
                sb.append("----------------------------------------------------------------------\n");
                sb.append(p.codeSnippet).append("\n\n");
            }

            sb.append("----------------------------------------------------------------------\n");
            sb.append("[4] Technical Details (Raw Exception & Stack Trace)\n");
            sb.append("----------------------------------------------------------------------\n");
            sb.append("Caught     : ").append(p.exceptionSummary).append('\n');
            sb.append("Root Cause : ").append(p.rootCauseSummary).append("\n\n");
            sb.append(p.stackTrace).append('\n');
        }
        return sb.toString();
    }

    private static String getCauseDescriptionJa(ReportPayload p) {
        switch (p.diagnosisId) {
        case "JSON_TRAILING_COMMA":
            return "JSON ファイル内で、配列やオブジェクトの最後の要素の後ろに余分なカンマ（,）が残っています。\n"
                    + "JavaScript と異なり、標準 JSON では「, }」や「, ]」のような末尾カンマが構文エラーになります。";
        case "JSON_MISSING_COMMA_OR_COLON":
            return "JSON ファイル内で、項目間のカンマ（,）・キーと値の間のコロン（:）・または括弧（{ } / [ ]）の閉じ忘れが発生しています。";
        case "JSON_FULLWIDTH_CHAR":
            return "JSON ファイル内に全角文字（" + p.detailToken + "）が混入しています。\n" + "JSON の区切り記号・空白・引用符はすべて半角文字である必要があります。";
        case "JSON_BOM_OR_COMMENT":
            return "JSON ファイルに " + p.detailToken + " が含まれています。\n"
                    + "RTM の JSON パーサ（Gson）は UTF-8 BOM や //・/* */ コメントを許容しないため読み込みに失敗しました。";
        case "JSON_TYPE_MISMATCH":
            return "JSON のフィールド型が RTM の仕様と一致していません（" + p.detailToken + "）。\n"
                    + "配列（[...]）を書くべき箇所に文字列だけ書いていたり、数値の箇所に文字列を書いている可能性があります。";
        case "JSON_SYNTAX_GENERIC":
            return "JSON ファイルの書式（構文）に誤りがあり、RTM が読み込めませんでした。";
        case "JSON_UNKNOWN_MODEL_TYPE":
            return "JSON ファイル名の接頭辞（最初の「_」より前）が、RTM の規定モデル種別と一致していません。\n"
                    + "例: 「Model_Train_xxx.json」のように余分な「_」が入っていると種別が「Model」と誤認されます。";
        case "MODEL_FILE_NOT_FOUND":
            return "JSON で指定された 3D モデルファイル（" + p.detailToken + "）が見つかりませんでした（FileNotFoundException）。\n"
                    + "依存関係が不正（前提・依存モデルパックの未導入またはバージョン不足）、あるいはファイルパス・ファイル名のスペルミス、大文字・小文字の違い、zip 内の配置フォルダ違いが原因です。";
        case "MODEL_FORMAT_ERROR":
            return "3D モデルファイル（.mqo / .obj / .mqoz / .ngtz）の内部書式にエラーがあり、読み込みに失敗しました。\n"
                    + "数値フォーマット異常・未対応の面定義・マテリアル行の書式崩れなどが考えられます。";
        case "TEXTURE_LIGHT_EXT_MISSING":
            return "JSON の textures 配列で \"Light\" オプションを使用していますが、テクスチャパス末尾に \".png\" 拡張子が抜けています。\n"
                    + "RTM の TextureSet が \".png\" の位置を探して自動ライト名を生成する際、拡張子抜けでクラッシュします。";
        case "TEXTURE_ARRAY_MISMATCH":
            return "JSON の textures 配列の定義数・要素数が、3D モデル側のマテリアル定義と一致していません。";
        case "MODELSET_CONSTRUCT_ERROR":
            return "ModelSet の構築処理中にエラー（" + p.detailToken + "）が発生しました。\n"
                    + "JSON の必須フィールド欠落、参照リソース不足、または Java モデルクラスの読み込み失敗が考えられます。";
        case "PACK_ARCHIVE_LOAD_ERROR":
            return "モデルパックの zip / jar またはフォルダの展開・読み込みに失敗しました。\n" + "アーカイブ破損、非対応圧縮方式、またはファイル名の文字コード異常が原因です。";
        default:
            return "RTM モデルパックの読み込み処理中にエラー（" + p.detailToken + "）が発生しました。";
        }
    }

    private static String getFixGuideJa(ReportPayload p) {
        switch (p.diagnosisId) {
        case "JSON_TRAILING_COMMA":
            return "1. 下の抜粋箇所（特にエラー行とその直前の行）を確認し、「}」や「]」の直前にある余分な「,」を削除してください。\n"
                    + "2. VSCode で JSON ファイルを開くと、赤い波線で余分なカンマ位置が即座に表示されます。";
        case "JSON_MISSING_COMMA_OR_COLON":
            return "1. エラー行の「直前の行末」にカンマ（,）が抜けていないか確認してください。\n"
                    + "2. キーと値の間の「:」や、文字列を囲む半角「\"」、括弧「{ }」「[ ]」の対応を確認してください。";
        case "JSON_FULLWIDTH_CHAR":
            return "1. 該当行の全角文字（" + p.detailToken + "）をすべて半角へ書き換えてください。\n"
                    + "2. エディタの検索機能で全角スペース「　」や全角引用符「”」を検索すると見落としを防げます。";
        case "JSON_BOM_OR_COMMENT":
            return "1. エディタで文字コードを「UTF-8（BOM なし）」として保存し直してください。\n"
                    + "2. JSON 内に「//」や「/* ... */」コメントを書いている場合はすべて削除してください。";
        case "JSON_TYPE_MISMATCH":
            return "1. エラー箇所" + (!p.jsonFieldPath.isEmpty() ? "（" + p.jsonFieldPath + "）" : "") + "の値の型を確認してください。\n"
                    + "2. 例: 配列が必要なら [\"a\", \"b\"]、2次元配列なら [[\"mat\", \"textures/...\"]]、数値なら引用符を外して 1.0 のように記述します。";
        case "JSON_SYNTAX_GENERIC":
            return "1. 該当 JSON ファイルを VSCode または JSON バリデータで開き、エラー行付近の構文ミスを修正してください。\n"
                    + "2. 括弧の対応・カンマの有無・文字列の引用符（\"）を重点的に確認してください。";
        case "JSON_UNKNOWN_MODEL_TYPE":
            return "1. JSON ファイル名を RTM 規定の接頭辞へリネームしてください。\n"
                    + "   例: ModelTrain_xxx.json / ModelRail_xxx.json / ModelSignal_xxx.json / ModelMachine_xxx.json /\n"
                    + "       ModelVehicle_xxx.json / ModelConnector_xxx.json / ModelContainer_xxx.json / ModelWire_xxx.json\n"
                    + "2. 「Model_Train_xxx.json」のように Model と種別の間に「_」を入れないでください。";
        case "MODEL_FILE_NOT_FOUND":
            return "1. 対象モデルファイルがパック内の正しい場所（通常は assets/minecraft/models/ 配下）にあるか確認してください。\n"
                    + "2. JSON 側のモデル名指定と実ファイル名で、大文字・小文字や拡張子（.mqo / .obj / .mqoz）が完全一致しているか確認してください。\n"
                    + "3. zip を圧縮する際、余計な親フォルダが 1 段挟まっていないか（zip 直下に assets/ があるか）確認してください。";
        case "MODEL_FORMAT_ERROR":
            return "1. エラー行付近の 3D モデルデータを確認し、Metasequoia / Blender から再エクスポートしてください。\n"
                    + "2. OBJ の場合は「三角形化」「UV 出力」「法線出力」を有効にし、マテリアル名に日本語や空白を含めないでください。\n"
                    + "3. MQO の場合は互換性の高い Ver 4.x 形式（非圧縮テキスト）で保存し直してください。";
        case "TEXTURE_LIGHT_EXT_MISSING":
            return "1. JSON の textures 配列を確認し、\"Light\" を指定しているエントリのテクスチャパス末尾に \".png\" を付けてください。\n"
                    + "   NG: [\"mat1\", \"textures/train/body\", \"Light\"]\n"
                    + "   OK: [\"mat1\", \"textures/train/body.png\", \"Light\"]";
        case "TEXTURE_ARRAY_MISMATCH":
            return "1. JSON の textures 配列内の各要素が [\"マテリアル名\", \"テクスチャパス\"] の 2 要素以上になっているか確認してください。\n"
                    + "2. 3D モデルのマテリアル名と JSON のマテリアル名が一致しているか確認してください。";
        case "MODELSET_CONSTRUCT_ERROR":
            return "1. 下の [4] 技術詳細にある「根本原因」を確認し、欠落している必須項目や参照ファイル（モデル・テクスチャ・音声等）を補完してください。\n"
                    + "2. 別のモデルパックを前提としている場合は、前提パックが mods フォルダに入っているか確認してください。";
        case "PACK_ARCHIVE_LOAD_ERROR":
            return "1. 対象 zip を一度展開し、エラーなく解凍できるか確認してください（壊れていれば再ダウンロード/再圧縮）。\n"
                    + "2. 圧縮形式は標準の ZIP (Deflate) を使用し、内部ファイル名に環境依存文字を使わないでください。";
        default:
            return "1. 下の [4] 技術詳細の「根本原因」と対象 JSON / パック名を確認してください。\n" + "2. 直前に追加・編集したモデルパックを一時的に外して起動するか切り分けてください。";
        }
    }

    private static String getCauseDescriptionEn(ReportPayload p) {
        switch (p.diagnosisId) {
        case "JSON_TRAILING_COMMA":
            return "A trailing comma (,) was found before '}' or ']' in the JSON file.\n"
                    + "Standard JSON does not allow trailing commas.";
        case "JSON_MISSING_COMMA_OR_COLON":
            return "A missing comma (,), colon (:), quote (\"), or unclosed bracket ({} / []) was detected in the JSON file.";
        case "JSON_FULLWIDTH_CHAR":
            return "Full-width character(s) (" + p.detailToken + ") were found in the JSON file.\n"
                    + "All JSON delimiters, spaces, and quotes must be half-width ASCII characters.";
        case "JSON_BOM_OR_COMMENT":
            return "Unsupported " + p.detailToken + " was found in the JSON file.\n"
                    + "RTM's JSON parser (Gson) rejects UTF-8 BOM headers and // or /* */ comments.";
        case "JSON_TYPE_MISMATCH":
            return "A JSON field has the wrong value type (" + p.detailToken + ").";
        case "JSON_SYNTAX_GENERIC":
            return "The JSON file has a syntax error and could not be parsed by RTM.";
        case "JSON_UNKNOWN_MODEL_TYPE":
            return "The JSON filename prefix (before the first '_') does not match any registered RTM model type.";
        case "MODEL_FILE_NOT_FOUND":
            return "The 3D model file referenced by the JSON (" + p.detailToken + ") could not be found (FileNotFoundException).\n"
                    + "This is typically caused by missing/outdated dependency packs, an incorrect file path or spelling/case mismatch, or an extra wrapper folder inside the ZIP archive.";
        case "MODEL_FORMAT_ERROR":
            return "Failed to parse the 3D model file (.mqo / .obj / .mqoz / .ngtz) due to invalid format or malformed data.";
        case "TEXTURE_LIGHT_EXT_MISSING":
            return "A textures entry uses \"Light\" without a \".png\" extension at the end of the texture path.\n"
                    + "RTM's TextureSet crashes when looking up \".png\" to build light texture names.";
        case "TEXTURE_ARRAY_MISMATCH":
            return "The JSON textures array does not match the 3D model's material definitions or is missing elements.";
        case "MODELSET_CONSTRUCT_ERROR":
            return "Failed to construct the ModelSet (" + p.detailToken
                    + "). Required JSON fields or referenced assets may be missing.";
        case "PACK_ARCHIVE_LOAD_ERROR":
            return "Failed to open or construct the model pack archive/folder (corrupt zip, unsupported compression, or encoding issue).";
        default:
            return "An error occurred while loading an RTM model pack (" + p.detailToken + ").";
        }
    }

    private static String getFixGuideEn(ReportPayload p) {
        switch (p.diagnosisId) {
        case "JSON_TRAILING_COMMA":
            return "1. Remove the trailing comma right before '}' or ']' near the error line shown below.\n"
                    + "2. Open the JSON in VSCode to highlight all syntax issues immediately.";
        case "JSON_MISSING_COMMA_OR_COLON":
            return "1. Check the end of the line immediately before the reported line for a missing comma (,).\n"
                    + "2. Verify matching quotes (\"), colons (:), braces ({}), and brackets ([]).";
        case "JSON_FULLWIDTH_CHAR":
            return "1. Replace full-width characters (" + p.detailToken + ") with standard ASCII equivalents.";
        case "JSON_BOM_OR_COMMENT":
            return "1. Re-save the file as UTF-8 without BOM.\n"
                    + "2. Remove any // or /* */ comments from the JSON file.";
        case "JSON_TYPE_MISMATCH":
            return "1. Check the field" + (!p.jsonFieldPath.isEmpty() ? " (" + p.jsonFieldPath + ")" : "")
                    + " and adjust its JSON type (array [...], number, boolean, or string).";
        case "JSON_SYNTAX_GENERIC":
            return "1. Open the JSON file in VSCode or a JSON validator and fix the syntax error near the reported line.";
        case "JSON_UNKNOWN_MODEL_TYPE":
            return "1. Rename the JSON file with a valid RTM prefix: ModelTrain_*, ModelRail_*, ModelSignal_*, ModelMachine_*, ModelVehicle_*, ModelConnector_*, ModelContainer_*, ModelWire_*, etc.\n"
                    + "2. Do not place an extra underscore between 'Model' and the type name (e.g., avoid Model_Train_xxx.json).";
        case "MODEL_FILE_NOT_FOUND":
            return "1. Verify the model file exists under assets/minecraft/models/ inside your model pack.\n"
                    + "2. Check exact spelling, case sensitivity, and file extension (.mqo / .obj / .mqoz).\n"
                    + "3. Ensure the zip archive has assets/ directly at its root without an extra wrapper folder.";
        case "MODEL_FORMAT_ERROR":
            return "1. Re-export the 3D model from Metasequoia or Blender.\n"
                    + "2. For OBJ: enable triangulation, UVs, and normals, and avoid spaces/non-ASCII material names.\n"
                    + "3. For MQO: save in standard uncompressed text format.";
        case "TEXTURE_LIGHT_EXT_MISSING":
            return "1. Add \".png\" to the texture path in the JSON textures entry that uses \"Light\".\n"
                    + "   Example: [\"mat1\", \"textures/train/body.png\", \"Light\"]";
        case "TEXTURE_ARRAY_MISMATCH":
            return "1. Verify each entry in JSON textures has at least [\"materialName\", \"texturePath\"].\n"
                    + "2. Match material names between the 3D model and JSON.";
        case "MODELSET_CONSTRUCT_ERROR":
            return "1. Check the Root Cause in section [4] and verify all required JSON fields and referenced assets.\n"
                    + "2. If this pack depends on another pack, make sure the dependency pack is installed.";
        case "PACK_ARCHIVE_LOAD_ERROR":
            return "1. Test extracting the zip archive manually; re-download or re-pack using standard ZIP (Deflate).";
        default:
            return "1. Check the Root Cause and file path in section [4].\n"
                    + "2. Temporarily remove recently added/edited packs to isolate the issue.";
        }
    }

    // ---- 補助解析メソッド ---- //

    private static Throwable unwrapRootCause(Throwable t) {
        Throwable cur = t;
        int depth = 0;
        while (cur != null && cur.getCause() != null && cur.getCause() != cur && depth < 16) {
            cur = cur.getCause();
            depth++;
        }
        return cur != null ? cur : t;
    }

    private static boolean hasInChain(Throwable top, String simpleNameSuffix) {
        Throwable cur = top;
        int depth = 0;
        while (cur != null && depth < 16) {
            if (cur.getClass().getName().endsWith(simpleNameSuffix)) {
                return true;
            }
            cur = cur.getCause();
            depth++;
        }
        return false;
    }

    private static String collectAllMessages(Throwable top) {
        StringBuilder sb = new StringBuilder();
        Throwable cur = top;
        int depth = 0;
        while (cur != null && depth < 16) {
            if (cur.getMessage() != null) {
                sb.append(cur.getMessage()).append('\n');
            }
            cur = cur.getCause();
            depth++;
        }
        return sb.toString();
    }

    private static String formatThrowableHeader(Throwable t) {
        if (t == null) {
            return "<null>";
        }
        String msg = t.getMessage();
        if (msg == null) {
            return t.getClass().getName();
        }
        // NGTJson が JSON 全文を 1 行でダンプするため長すぎるメッセージは短縮
        if (msg.length() > 260) {
            msg = msg.substring(0, 260) + "... (truncated)";
        }
        return t.getClass().getName() + ": " + msg;
    }

    private static String trimStackTrace(Throwable t, int maxLines) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        String[] lines = sw.toString().split("\\r?\\n");
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(lines.length, maxLines);
        for (int i = 0; i < limit; i++) {
            String line = lines[i];
            if (line.length() > 300) {
                line = line.substring(0, 300) + "...";
            }
            sb.append(line).append('\n');
        }
        if (lines.length > limit) {
            sb.append("... (").append(lines.length - limit).append(" more lines)");
        }
        return sb.toString();
    }

    private static String buildJsonSnippet(String rawJson, int errorLine, int errorColumn, int radius) {
        String[] lines = rawJson.split("\\r?\\n", -1);
        if (lines.length == 0 || errorLine <= 0) {
            return "";
        }
        int start = Math.max(1, errorLine - radius);
        int end = Math.min(lines.length, errorLine + radius);
        StringBuilder sb = new StringBuilder();
        for (int ln = start; ln <= end; ln++) {
            String marker = (ln == errorLine) ? ">>> " : "    ";
            sb.append(String.format(Locale.ROOT, "%s%5d | %s%n", marker, ln, lines[ln - 1]));
            if (ln == errorLine && errorColumn > 0) {
                sb.append("          | ");
                int col = Math.min(errorColumn - 1, Math.max(0, lines[ln - 1].length()));
                for (int c = 0; c < col; c++) {
                    sb.append(lines[ln - 1].charAt(c) == '\t' ? '\t' : ' ');
                }
                sb.append("^\n");
            }
        }
        return sb.toString();
    }

    private static boolean detectTrailingCommaNear(String rawJson, int errorLine) {
        if (rawJson == null || rawJson.isEmpty() || errorLine <= 0) {
            return false;
        }
        String[] lines = rawJson.split("\\r?\\n", -1);
        int idx = Math.min(lines.length - 1, Math.max(0, errorLine - 1));
        String cur = lines[idx].trim();
        if (cur.startsWith("}") || cur.startsWith("]")) {
            for (int i = idx - 1; i >= Math.max(0, idx - 3); i--) {
                String prev = lines[i].trim();
                if (!prev.isEmpty()) {
                    return prev.endsWith(",");
                }
            }
        }
        return cur.contains(",}") || cur.contains(",]") || cur.contains(", }") || cur.contains(", ]");
    }

    private static String detectFullwidthCharNear(String rawJson, int errorLine) {
        if (rawJson == null || rawJson.isEmpty() || errorLine <= 0) {
            return null;
        }
        String[] lines = rawJson.split("\\r?\\n", -1);
        int start = Math.max(0, errorLine - 2);
        int end = Math.min(lines.length - 1, errorLine);
        for (int i = start; i <= end; i++) {
            String line = lines[i];
            if (line.indexOf('\u3000') >= 0)
                return "全角スペース (U+3000)";
            if (line.indexOf('”') >= 0 || line.indexOf('“') >= 0)
                return "全角引用符 (“/”)";
            if (line.indexOf('、') >= 0 || line.indexOf('，') >= 0)
                return "全角カンマ (、/，)";
            if (line.indexOf('：') >= 0)
                return "全角コロン (：)";
        }
        return null;
    }

    private static boolean containsJsonCommentNear(String rawJson, int errorLine) {
        if (rawJson == null || rawJson.isEmpty() || errorLine <= 0) {
            return false;
        }
        String[] lines = rawJson.split("\\r?\\n", -1);
        int start = Math.max(0, errorLine - 2);
        int end = Math.min(lines.length - 1, errorLine);
        for (int i = start; i <= end; i++) {
            String t = lines[i].trim();
            if (t.startsWith("//") || t.startsWith("/*") || t.contains("/*")) {
                return true;
            }
        }
        return false;
    }

    private static String extractLastParens(String text) {
        Matcher m = PAT_PAREN_EXTRACT.matcher(text);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String extractPackName(String path) {
        Matcher m = PAT_PACK_ARCHIVE.matcher(path);
        if (m.find()) {
            return m.group(1);
        }
        return "";
    }

    private static String baseName(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private static String extractShortReason(String msg) {
        if (msg == null || msg.isEmpty()) {
            return "";
        }
        String trimmed = msg.replace('\r', ' ').replace('\n', ' ').trim();
        return trimmed.length() > 100 ? trimmed.substring(0, 100) + "..." : trimmed;
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static String sanitizeFilePart(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "Unknown";
        }
        String s = raw.replaceAll("[^A-Za-z0-9._-]", "_");
        if (s.length() > 40) {
            s = s.substring(0, 40);
        }
        return s;
    }
}
