package net.suzumiya.crosstie.utils.js;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import jp.ngt.rtm.entity.train.EntityTrainBase;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.Vec3;
import org.lwjgl.input.Keyboard;

/**
 * 車掌システムのクライアント側（キー入力・Render）処理。 Minecraft クライアント専用クラス（Minecraft,
 * Keyboard等）への参照を サーバー側クラス（CrossTieArudenUtils）から完全に隔離し、 専用サーバーでの
 * NoClassDefFoundError を防止する。
 */
public final class CrossTieConductorClientUtils {

    private CrossTieConductorClientUtils() {
    }

    // 車両ID + キー名でローカル送信状態を管理（車両間の干渉を完全排除）
    private static final Map<String, Boolean> lastSentKeys = new HashMap<>();

    // isLeftの状態保持用（毎フレームパケット送信防止）
    private static final Map<Integer, Boolean> lastIsLeftMap = new HashMap<>();

    // P1-6: リフレクションキャッシュ・フレーム単位キー状態キャッシュ
    private static volatile Class<?> cachedDataMapClass = null;
    private static volatile Method cachedGetBoolean = null;
    private static volatile Method cachedSetBoolean = null;
    private static volatile Method cachedGetString = null;
    private static volatile Method cachedGetInt = null;
    private static volatile Method cachedSetInt = null;

    private static int cachedKeyScanFrame = -1;
    private static final boolean[] cachedPressedKeys = new boolean[256];
    private static final String[] cachedKeyNames = new String[256];
    private static boolean keyNamesInitialized = false;

    private static final String[] CONDUCTOR_KEY_NAMES = { "BuzzerKey", "BellKey", "DoorControlKey", "NextAnnounceKey",
            "PrevAnnounceKey", "AnnounceKey", "EBKey", "MelodyKey", "TojimeKey", "FDCtrlKey" };

    private static final String[] NAMES_LBRACKET = { "LBRACKET", "[" };
    private static final String[] NAMES_RBRACKET = { "RBRACKET", "]" };
    private static final String[] NAMES_AT = { "AT", "@" };
    private static final String[] NAMES_COLON = { "COLON", ":" };
    private static final String[] NAMES_SEMICOLON = { "SEMICOLON", ";" };
    private static final String[] NAMES_APOSTROPHE = { "APOSTROPHE", "'" };
    private static final String[] NAMES_BACKSLASH = { "BACKSLASH", "\\" };
    private static final String[] NAMES_MINUS = { "MINUS", "-" };
    private static final String[] NAMES_EQUALS = { "EQUALS", "=", "^" };
    private static final String[] NAMES_SLASH = { "SLASH", "/" };
    private static final String[] NAMES_PERIOD = { "PERIOD", "." };
    private static final String[] NAMES_COMMA = { "COMMA", "," };
    private static final String[] NAMES_GRAVE = { "GRAVE", "`" };

    /** ワールドアンロード時にクライアント側静的キャッシュを解放する。 */
    public static void clearSessionCaches() {
        lastSentKeys.clear();
        lastIsLeftMap.clear();
        cachedKeyScanFrame = -1;
    }

    private static void ensureDataMapMethods(Object dataMapObj) throws NoSuchMethodException {
        Class<?> cls = dataMapObj.getClass();
        if (cls == cachedDataMapClass && cachedGetBoolean != null) {
            return;
        }
        cachedGetBoolean = cls.getMethod("getBoolean", String.class);
        cachedSetBoolean = cls.getMethod("setBoolean", String.class, boolean.class, int.class);
        cachedGetString = cls.getMethod("getString", String.class);
        cachedGetInt = cls.getMethod("getInt", String.class);
        cachedSetInt = cls.getMethod("setInt", String.class, int.class, int.class);
        cachedDataMapClass = cls;
    }

    private static boolean containsCsvToken(String csv, String token) {
        if (csv == null || csv.isEmpty() || token == null || token.isEmpty()) {
            return false;
        }
        int len = csv.length();
        int tLen = token.length();
        int start = 0;
        while (start <= len) {
            int comma = csv.indexOf(',', start);
            int end = (comma < 0) ? len : comma;
            if (end - start == tLen && csv.regionMatches(start, token, 0, tLen)) {
                return true;
            }
            if (comma < 0) {
                break;
            }
            start = comma + 1;
        }
        return false;
    }

    /**
     * クライアントサイドのキー入力処理。onRender() から毎フレームで呼ぶ。
     */
    public static void processConductorRender(Object entityObj, Object dataMapObj, int buzzer, int bell, int door,
            int next, int prev, int ann, int eb, int melody, int tojime, int fd) {
        if (!(entityObj instanceof EntityTrainBase))
            return;
        EntityTrainBase train = (EntityTrainBase) entityObj;

        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null)
            return;

        EntityPlayer player = mc.thePlayer;
        if (player == null)
            return;

        try {
            ensureDataMapMethods(dataMapObj);
            Method getBoolean = cachedGetBoolean;
            Method setBoolean = cachedSetBoolean;
            Method getString = cachedGetString;

            String playerID = String.valueOf(player.getEntityId());
            String cabPlayers = (String) getString.invoke(dataMapObj, "suzu_cabPlayers");

            boolean inCab = containsCsvToken(cabPlayers, playerID);

            int trainId = train.getEntityId();

            if (!inCab) {
                // 乗務員室外にいる場合は押下中だったキーを解放して処理を抜ける
                releaseKeysIfHeld(trainId, dataMapObj, getBoolean, setBoolean);
                return;
            }

            double dx = player.posX - train.posX;
            double dy = player.posY - train.posY;
            double dz = player.posZ - train.posZ;
            float yaw = -train.rotationYaw;

            Vec3 targetVec = Vec3.createVectorHelper(dx, dy, dz);
            targetVec.rotateAroundY((float) Math.toRadians(yaw));
            boolean isLeft = targetVec.xCoord > 0;

            Boolean lastIsLeft = lastIsLeftMap.get(trainId);
            if (lastIsLeft == null || lastIsLeft != isLeft) {
                setBoolean.invoke(dataMapObj, "suzu_keyPlayerIsLeft", isLeft, 3);
                lastIsLeftMap.put(trainId, isLeft);
            }

            sendKey(trainId, dataMapObj, getBoolean, setBoolean, "BuzzerKey", buzzer);
            sendKey(trainId, dataMapObj, getBoolean, setBoolean, "BellKey", bell);
            sendKey(trainId, dataMapObj, getBoolean, setBoolean, "DoorControlKey", door);
            sendKey(trainId, dataMapObj, getBoolean, setBoolean, "NextAnnounceKey", next);
            sendKey(trainId, dataMapObj, getBoolean, setBoolean, "PrevAnnounceKey", prev);
            sendKey(trainId, dataMapObj, getBoolean, setBoolean, "AnnounceKey", ann);
            sendKey(trainId, dataMapObj, getBoolean, setBoolean, "EBKey", eb);
            sendKey(trainId, dataMapObj, getBoolean, setBoolean, "MelodyKey", melody);
            sendKey(trainId, dataMapObj, getBoolean, setBoolean, "TojimeKey", tojime);
            sendKey(trainId, dataMapObj, getBoolean, setBoolean, "FDCtrlKey", fd);

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static void sendKey(int trainId, Object dataMap, Method getBoolean, Method setBoolean, String keyName,
            int keyCode) throws Exception {
        String fullKey = "suzu_keys_" + keyName;
        boolean currentInput = isKeyActuallyDown(keyCode);

        String mapKey = trainId + "_" + fullKey;
        Boolean lastSent = lastSentKeys.get(mapKey);

        if (currentInput) {
            if (lastSent == null || !lastSent) {
                // 押しはじめのみサーバーへ送信
                setBoolean.invoke(dataMap, fullKey, true, 3);
                lastSentKeys.put(mapKey, true);
            }
        } else if (lastSent != null && lastSent) {
            // 離したとき一度だけ送信
            setBoolean.invoke(dataMap, fullKey, false, 3);
            lastSentKeys.put(mapKey, false);
        }
    }

    private static void releaseKeysIfHeld(int trainId, Object dataMap, Method getBoolean, Method setBoolean) {
        if (lastSentKeys.isEmpty()) {
            return;
        }
        for (int i = 0; i < CONDUCTOR_KEY_NAMES.length; i++) {
            String keyName = CONDUCTOR_KEY_NAMES[i];
            String fullKey = "suzu_keys_" + keyName;
            String mapKey = trainId + "_" + fullKey;
            Boolean lastSent = lastSentKeys.get(mapKey);
            if (lastSent != null && lastSent) {
                try {
                    setBoolean.invoke(dataMap, fullKey, false, 3);
                } catch (Exception e) {
                }
                lastSentKeys.put(mapKey, false);
            }
        }
    }

    /**
     * JS側から呼び出される、特定キー押下時のDataMap同期処理。
     */
    public static void syncDataOnKeyPress(int entityId, Object dataMap, int keyCode, String[] sourceKeys,
            String[] targetKeys) {
        try {
            boolean currentInput = isKeyActuallyDown(keyCode);

            String mapKey = entityId + "_syncKey_" + keyCode;
            Boolean lastSent = lastSentKeys.get(mapKey);

            if (currentInput) {
                if (lastSent == null || !lastSent) {
                    ensureDataMapMethods(dataMap);
                    Method getInt = cachedGetInt;
                    Method setInt = cachedSetInt;

                    for (int i = 0; i < sourceKeys.length && i < targetKeys.length; i++) {
                        int val = (Integer) getInt.invoke(dataMap, sourceKeys[i]);
                        CrossTieDMUtils.setThrottledInt(dataMap, getInt, setInt, targetKeys[i], val, 3);
                    }

                    lastSentKeys.put(mapKey, true);
                }
            } else if (lastSent != null && lastSent) {
                lastSentKeys.put(mapKey, false);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * 指定されたkeyCodeに対応する物理キーが実際に押されているかを、
     * Vanilla環境とlwjgl3ify(JISキーボード等)環境の両方で正確に判定する。
     */
    private static boolean isKeyActuallyDown(int expectedKeyCode) {
        String[] expectedNames = getExpectedNamesForLwjgl2(expectedKeyCode);
        if (expectedNames == null) {
            return Keyboard.isKeyDown(expectedKeyCode);
        }

        // Vanilla判定: 現在の環境で keyCode そのままのキーが期待通りの名前なら、そのキーを判定する
        String currentName = Keyboard.getKeyName(expectedKeyCode);
        boolean isExpectedName = false;
        if (currentName != null) {
            for (String ex : expectedNames) {
                if (currentName.equalsIgnoreCase(ex)) {
                    isExpectedName = true;
                    break;
                }
            }
        }

        boolean isDown = false;
        if (isExpectedName) {
            isDown = Keyboard.isKeyDown(expectedKeyCode);
        }

        // lwjgl3ify環境用: 1フレームにつき1回だけ255キー押下スナップショットを更新して参照
        if (!isDown) {
            int frame = net.suzumiya.crosstie.client.CrossTieRenderFrameTracker.getRenderFrame();
            if (frame != cachedKeyScanFrame) {
                cachedKeyScanFrame = frame;
                if (!keyNamesInitialized) {
                    for (int i = 1; i < 256; i++) {
                        cachedKeyNames[i] = Keyboard.getKeyName(i);
                    }
                    keyNamesInitialized = true;
                }
                for (int i = 1; i < 256; i++) {
                    cachedPressedKeys[i] = Keyboard.isKeyDown(i);
                }
            }
            for (int i = 1; i < 256; i++) {
                if (cachedPressedKeys[i]) {
                    String name = cachedKeyNames[i];
                    if (name != null) {
                        for (int j = 0; j < expectedNames.length; j++) {
                            if (name.equalsIgnoreCase(expectedNames[j])) {
                                return true;
                            }
                        }
                    }
                }
            }
        }

        return isDown;
    }

    /**
     * JS側で指定されるVanilla(LWJGL2)のキーコードに対応する、本来のキー名を返す。
     * lwjgl3ify環境でのJIS配列ズレを吸収するため、記号キーのみ定義。
     */
    private static String[] getExpectedNamesForLwjgl2(int keyCode) {
        switch (keyCode) {
        case Keyboard.KEY_LBRACKET:
            return NAMES_LBRACKET;
        case Keyboard.KEY_RBRACKET:
            return NAMES_RBRACKET;
        case Keyboard.KEY_AT:
            return NAMES_AT;
        case Keyboard.KEY_COLON:
            return NAMES_COLON;
        case Keyboard.KEY_SEMICOLON:
            return NAMES_SEMICOLON;
        case Keyboard.KEY_APOSTROPHE:
            return NAMES_APOSTROPHE;
        case Keyboard.KEY_BACKSLASH:
            return NAMES_BACKSLASH;
        case Keyboard.KEY_MINUS:
            return NAMES_MINUS;
        case Keyboard.KEY_EQUALS:
            return NAMES_EQUALS;
        case Keyboard.KEY_SLASH:
            return NAMES_SLASH;
        case Keyboard.KEY_PERIOD:
            return NAMES_PERIOD;
        case Keyboard.KEY_COMMA:
            return NAMES_COMMA;
        case Keyboard.KEY_GRAVE:
            return NAMES_GRAVE;
        // その他のキー（アルファベット等）はズレにくいため null を返す
        default:
            return null;
        }
    }
}
