package net.suzumiya.crosstie.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.suzumiya.crosstie.CrossTie;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * MCTE の設置・置換系操作に対するブロックブラックリスト管理クラス。
 *
 * <p>
 * {@code config/CrossTieMCTEPlaceBlackList.json} を読み込み、
 * RTM のマーカー・鏡（デフォルト有効・ハードコード）およびユーザー指定の
 * {@code modid:block} 形式のブロック設置をサーバーサイドで制限する。
 * {@code CrossTieConfig.reload()}（{@code /crosstie cfgr}）時に即座に再読み込みされる。
 * </p>
 */
public final class MctePlaceBlacklistManager {

    private static final String FILE_NAME = "CrossTieMCTEPlaceBlackList.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final String RTM_MARKER_CLASS = "jp.ngt.rtm.block.BlockMarker";
    private static final String RTM_MIRROR_CLASS = "jp.ngt.rtm.block.BlockMirror";

    private static final Set<String> HARDCODED_MARKER_NAMES = new HashSet<String>();
    private static final Set<String> HARDCODED_MIRROR_NAMES = new HashSet<String>();

    static {
        HARDCODED_MARKER_NAMES.add("rtm:marker");
        HARDCODED_MARKER_NAMES.add("rtm:markerswitch");
        HARDCODED_MARKER_NAMES.add("rtm:markerstraight");
        HARDCODED_MARKER_NAMES.add("rtm:markervoid");

        HARDCODED_MIRROR_NAMES.add("rtm:mirror");
        HARDCODED_MIRROR_NAMES.add("rtm:mirror_cube");
    }

    private static final class BlacklistConfigData {
        boolean blacklistRtmMarker = true;
        boolean blacklistRtmMirror = true;
        List<String> customBlacklist = new ArrayList<String>();
    }

    private static File configFile;
    private static volatile boolean blacklistRtmMarker = true;
    private static volatile boolean blacklistRtmMirror = true;
    private static volatile Set<String> customBlacklist = Collections.emptySet();

    private MctePlaceBlacklistManager() {
    }

    /**
     * 設定ファイルを初期化して読み込む。
     *
     * @param modConfigDir Forge の config ディレクトリ ({@code config/})
     */
    public static void init(File modConfigDir) {
        if (modConfigDir == null) {
            return;
        }
        configFile = new File(modConfigDir, FILE_NAME);
        reload();
    }

    /**
     * {@code config/CrossTieMCTEPlaceBlackList.json} を再読み込みして即座に適用する。
     */
    public static void reload() {
        if (configFile == null) {
            return;
        }
        if (!configFile.exists()) {
            BlacklistConfigData defaults = new BlacklistConfigData();
            writeDefaultFile(configFile, defaults);
            applyConfig(defaults);
            CrossTie.LOGGER.info("Created default MCTE place blacklist config at {}", configFile.getAbsolutePath());
            return;
        }

        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(new FileInputStream(configFile), StandardCharsets.UTF_8));
            BlacklistConfigData parsed = GSON.fromJson(reader, BlacklistConfigData.class);
            if (parsed == null) {
                parsed = new BlacklistConfigData();
            }
            applyConfig(parsed);
            CrossTie.LOGGER.info(
                    "Loaded MCTE place blacklist (rtmMarker={}, rtmMirror={}, customCount={})",
                    blacklistRtmMarker, blacklistRtmMirror, customBlacklist.size());
        } catch (Throwable t) {
            CrossTie.LOGGER.error("Failed to load {}: {}", configFile.getAbsolutePath(), t.getMessage(), t);
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static void applyConfig(BlacklistConfigData data) {
        blacklistRtmMarker = data.blacklistRtmMarker;
        blacklistRtmMirror = data.blacklistRtmMirror;

        Set<String> nextCustom = new HashSet<String>();
        if (data.customBlacklist != null) {
            for (String entry : data.customBlacklist) {
                if (entry != null) {
                    String normalized = entry.trim().toLowerCase(Locale.ROOT);
                    if (!normalized.isEmpty()) {
                        nextCustom.add(normalized);
                    }
                }
            }
        }
        customBlacklist = Collections.unmodifiableSet(nextCustom);
    }

    private static void writeDefaultFile(File file, BlacklistConfigData defaults) {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        BufferedWriter writer = null;
        try {
            writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8));
            GSON.toJson(defaults, writer);
        } catch (Throwable t) {
            CrossTie.LOGGER.error("Failed to write default {}: {}", file.getAbsolutePath(), t.getMessage(), t);
        } finally {
            if (writer != null) {
                try {
                    writer.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * 指定ブロックが MCTE の設置系操作で禁止されているかどうかを判定する。
     *
     * @param block 対象ブロック
     * @return ブラックリストに含まれていれば true
     */
    public static boolean isBlacklisted(Block block) {
        if (block == null || block == Blocks.air) {
            return false;
        }

        String className = block.getClass().getName();
        String regName = getNormalizedRegistryName(block);

        if (blacklistRtmMarker) {
            if (RTM_MARKER_CLASS.equals(className) || (regName != null && HARDCODED_MARKER_NAMES.contains(regName))) {
                return true;
            }
        }

        if (blacklistRtmMirror) {
            if (RTM_MIRROR_CLASS.equals(className) || (regName != null && HARDCODED_MIRROR_NAMES.contains(regName))) {
                return true;
            }
        }

        if (regName != null && !customBlacklist.isEmpty()) {
            return customBlacklist.contains(regName);
        }

        return false;
    }

    /**
     * ブロックの {@code modid:block} 名を取得する（表示用）。
     */
    public static String getDisplayName(Block block) {
        if (block == null) {
            return "null";
        }
        Object nameObj = Block.blockRegistry.getNameForObject(block);
        return (nameObj != null) ? nameObj.toString() : block.getUnlocalizedName();
    }

    private static String getNormalizedRegistryName(Block block) {
        Object nameObj = Block.blockRegistry.getNameForObject(block);
        if (nameObj == null) {
            return null;
        }
        return nameObj.toString().trim().toLowerCase(Locale.ROOT);
    }
}
