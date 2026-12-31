/* すずみや式CrossTie併用TASCシステム Ver 1.0 */
/* こちらのファイルは既存サーバースクリプトに挿入する関数です。別途ATSAssistModのIFTTTで地上子制御する必要があります！ */

/* 適度置換必須！jsの基本がちょっとでもいいからわかる人向け */

/* 【以下利用規約】明らかな違反が確認できた場合には法的措置を講じる場合があります。 */
/* 許可事項：このファイルの編集、使用・原本ファイルを他人へ紹介(githubのファイルURLに限る) */
/* それ以外の行為(原本以外の二次配布や自作発言など)は全て禁止とします。 */

/* 制作者：すずみや・Gemini(コード作成サポート) */

/* 使い方： */
/* 1: CrossTieVersionChecker.jsのコードを対象ファイルの一番上(L1)に挿入。 */
/* 2: このifブロックを「if (entity != null)」内や「if (!entity) return;」かそれ相当の直後、任意の箇所に挿入してください。 */
/* 例：function onUpdate(entity, scriptExecuter)内 */

//CrossTieTASC
if (suzu_isCrossTieAvailable()) {
    try {
        CrossTieBridge.processTasc(entity, getSuzuDataMap(entity));
    } catch (e) {
        java.lang.System.out.println("[Server-TASC-CrossTie-Error] " + e);
    }
}