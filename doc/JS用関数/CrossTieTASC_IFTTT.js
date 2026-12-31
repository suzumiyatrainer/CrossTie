/* すずみや式CrossTie併用TASCシステム Ver 1.0 */
/* こちらのファイルはATSAssistModのIFTTTに投入するJSです。別途サーバースクリプトにも導入する必要があります！ */

/* 適度置換必須！jsの基本がちょっとでもいいからわかる人向け */

/* 【以下利用規約】明らかな違反が確認できた場合には法的措置を講じる場合があります。 */
/* 許可事項：このファイルの編集、使用・原本ファイルを他人へ紹介(githubのファイルURLに限る) */
/* それ以外の行為(原本以外の二次配布や自作発言など)は全て禁止とします。 */

/* 制作者：すずみや・Gemini(コード作成サポート) */

importPackage(Packages.jp.kaiz.atsassistmod.api);
importPackage(Packages.jp.kaiz.atsassistmod.utils);
importPackage(Packages.jp.kaiz.atsassistmod.controller);
importPackage(Packages.jp.ngt.ngtlib.io);

/**
 * @param {TileEntityIFTTT} tile
 * @param {EntityTrainBase} train
 * @param {boolean} first
 */

function doThat(tile, train, first) {
    try {
        if (train == null || !first) return;

        /* ========================================================================= */
        /* 👇 【設定エリア】路線の基本動作や停車する種別はここで一括設定します！ */
        /* ========================================================================= */
        var SUZU_TASC_CONFIG = {
            /* 1. 【両数ごとのTASC目標停止座標設定】 (電車の中心座標基準) */
            /* "(両数)": { x: X座標, y: Y座標, z: Z座標 } で複数指定できます。 */
            /* "*" を指定すると、個別定義がない両数すべてに適用されるデフォルト座標になります。 */
            /* y を省略または null にした場合は、TASC作動時の車両Y座標(水平XZ距離)で制御します。 */
            distance: {
                "4": { x: 44.5, y: null, z: -58.5 },
                "6": { x: 44.5, y: null, z: -58.5 },
                "8": { x: 44.5, y: null, z: -58.5 },
                "*": { x: 44.5, y: null, z: -58.5 }
            },
            lagCompensationTicks: 2.0, /* いじらないほうが安全 */

            /* 2a. 【全停車設定】 */
            /* 通過禁止駅などに使えます */
            allStop: true,

            /* 2b. 【停車駅種別設定】 */
            /* TASCを作動させて駅に停車させたい種別を "true" にしてください。 */
            /* 通過させたい種別は "false" に書き換えるだけでスキップされます。 */
            /* L69付近のstoppingTypesも書き換えれば独自種別の名前とIDを設定できます。*/
            stoppingTypes: {
                LOCAL: true,  /* 各駅停車 */
                NEW: true,  /* 新 快 速 */
                SEMI: true,  /* 区間快速 */
                COM: true, /* 通勤快速 */
                RAPID: true, /* 快  速 */
                SRAPID: true  /* 特別快速 */
            }
        };
        /* ========================================================================= */

        /* 🚂 DataMapオブジェクトを抽出 */
        var dataMap = train.getResourceState().getDataMap();
        if (dataMap == null) return;

        dataMap.setBoolean("suzuTascEnable", false, 2);

        /* 📋 各種データの取得 (int型) */
        var type = dataMap.getInt("SZ_type"); /* ButtonXなど自分の使用しているデータマップに要書き換え */

        /* 🏷️ 車両のモデル名を取得 */
        var modelname = train.getModelName();

        /* 🚦 【メインロジック: 車種ごとのIDマッピングと作動判定】 */
        var shouldActivate = false;

        if (SUZU_TASC_CONFIG.allStop === true) {
            /* 🛑 全停車設定が有効な場合は、個別種別設定を無視して無条件で停車 */
            shouldActivate = true;
        } else if (modelname.indexOf("aaaa") !== -1) {
            if (type == 7 && SUZU_TASC_CONFIG.stoppingTypes.LOCAL) shouldActivate = true;
            if (type == 11 && SUZU_TASC_CONFIG.stoppingTypes.NEW) shouldActivate = true;
            if (type == 8 && SUZU_TASC_CONFIG.stoppingTypes.SEMI) shouldActivate = true;
            if (type == 9 && SUZU_TASC_CONFIG.stoppingTypes.COM) shouldActivate = true;
            if (type == 10 && SUZU_TASC_CONFIG.stoppingTypes.RAPID) shouldActivate = true;
            if (type == 12 && SUZU_TASC_CONFIG.stoppingTypes.SRAPID) shouldActivate = true;
        }
        else if (modelname.indexOf("bbbb") !== -1) {
            if (type == 9 && SUZU_TASC_CONFIG.stoppingTypes.LOCAL) shouldActivate = true;
            if (type == 13 && SUZU_TASC_CONFIG.stoppingTypes.NEW) shouldActivate = true;
            if (type == 10 && SUZU_TASC_CONFIG.stoppingTypes.SEMI) shouldActivate = true;
            if (type == 11 && SUZU_TASC_CONFIG.stoppingTypes.COM) shouldActivate = true;
            if (type == 12 && SUZU_TASC_CONFIG.stoppingTypes.RAPID) shouldActivate = true;
            if (type == 14 && SUZU_TASC_CONFIG.stoppingTypes.SRAPID) shouldActivate = true;
        }

        /* いずれの対象種別・条件にも該当しない場合はここで終了（通過） */
        if (!shouldActivate) return;

        /* 📏 車両が所属するFormation(編成)から正しい両数を確実に取得 */
        var trainSize = 1;
        var formation = train.getFormation();
        if (formation != null && formation.entries != null) {
            trainSize = formation.entries.length;
        }

        /* 両数ごとの目標停止座標の解決 */
        var targetCoord = null;
        var trainSizeKey = String(trainSize);
        if (SUZU_TASC_CONFIG.distance != null) {
            if (SUZU_TASC_CONFIG.distance.hasOwnProperty(trainSizeKey)) {
                targetCoord = SUZU_TASC_CONFIG.distance[trainSizeKey];
            } else if (SUZU_TASC_CONFIG.distance.hasOwnProperty("*")) {
                targetCoord = SUZU_TASC_CONFIG.distance["*"];
            }
        }
        if (targetCoord == null || targetCoord.x == null || targetCoord.z == null) return;

        var fixedTargetX = Number(targetCoord.x);
        var fixedTargetZ = Number(targetCoord.z);
        if (!isFinite(fixedTargetX) || !isFinite(fixedTargetZ)) return;

        var hasTargetY = targetCoord.y != null && isFinite(Number(targetCoord.y));
        var fixedTargetY = hasTargetY ? Number(targetCoord.y) : Number(train.field_70163_u);

        /* 📍 【電車の本当の中心座標基準 (小数点10位以上のdouble精度)】 */
        var originX = Number(train.field_70165_t);
        var originY = Number(train.field_70163_u);
        var originZ = Number(train.field_70161_v);
        var startTick = train.field_70173_aa;

        var targetDX = fixedTargetX - originX;
        var targetDY = hasTargetY ? (fixedTargetY - originY) : 0.0;
        var targetDZ = fixedTargetZ - originZ;
        var finalTargetDist = Math.sqrt(targetDX * targetDX + targetDY * targetDY + targetDZ * targetDZ);

        /* 各種制御データを車両DataMapへ同期書き込み */
        dataMap.setBoolean("suzuTascHasTarget", true, 2);
        dataMap.setBoolean("suzuTascHasTargetY", hasTargetY, 2);
        dataMap.setDouble("suzuTascLagTicks", SUZU_TASC_CONFIG.lagCompensationTicks, 2);
        dataMap.setDouble("suzuTascTargetX", fixedTargetX, 2);
        dataMap.setDouble("suzuTascTargetY", fixedTargetY, 2);
        dataMap.setDouble("suzuTascTargetZ", fixedTargetZ, 2);

        dataMap.setInt("suzuTascStartTick", startTick, 2);
        dataMap.setDouble("suzuTascOriginX", originX, 2);
        dataMap.setDouble("suzuTascOriginY", originY, 2);
        dataMap.setDouble("suzuTascOriginZ", originZ, 2);
        dataMap.setDouble("suzuTascInitialDist", finalTargetDist, 2);
        dataMap.setDouble("suzuTascTargetDist", finalTargetDist, 2);
        dataMap.setDouble("suzuTascLastX", originX, 2);
        dataMap.setDouble("suzuTascLastY", originY, 2);
        dataMap.setDouble("suzuTascLastZ", originZ, 2);

        dataMap.setBoolean("suzuTascEnable", true, 2);

        /* デバッグモード簡易切替関数(基本はfalseで運用) */
        var debugMode = true;

        /* 音だけはデバッグモード問わず鳴らす */
        var isTascEnabled = dataMap.getBoolean("suzuTascEnable");
        var riddenPlayer = train.field_70153_n;
        if (isTascEnabled == true && riddenPlayer != null) {
            playSounds(tile, train, first, "sound_mugenlib:RTMLib.sound.E233-Ding");
            /* ここからが本題のデバッグログ(チャット式) */
            if (debugMode != false) return;
            NGTLog.sendChatMessage(riddenPlayer, "§6[ATC-Sz] §bTASCが作動しました!");
            NGTLog.sendChatMessage(riddenPlayer, "§6[ATC-Sz] §b停止位置までの距離: " + finalTargetDist + "m");
        }

    } catch (e) {
        var date = new java.util.Date();
        var sdf = new java.text.SimpleDateFormat("[yyyy-MM-dd HH:mm:ss]");
        java.lang.System.out.println(sdf.format(date) + " [SZ-TASC-Error] Exception in doThat: " + e);
    }
}

function playSounds(tile, train, first, sounds) {
    if (first && train != null) {
        var sounds_1 = [
            sounds
        ];

        KaizUtils.playSounds(train, sounds_1, 1);
    }
}
