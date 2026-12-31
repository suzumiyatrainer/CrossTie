package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.io.ScriptUtil;
import jp.ngt.rtm.RTMConfig;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.util.EnumNotch;
import jp.ngt.rtm.entity.vehicle.EntityVehicleBase;
import jp.ngt.rtm.entity.vehicle.IUpdateVehicle;
import jp.ngt.rtm.modelpack.cfg.TrainConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetVehicleBaseClient;
import jp.ngt.rtm.sound.SoundUpdaterTrain;
import jp.ngt.rtm.sound.SoundUpdaterVehicle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.audio.SoundManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.client.sound.TrainLineSegmentSound;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import paulscode.sound.Channel;
import paulscode.sound.Library;
import paulscode.sound.SoundSystem;
import paulscode.sound.Source;
import paulscode.sound.libraries.ChannelLWJGLOpenAL;

import java.lang.reflect.Field;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 遠景シャドウ車両のサウンド進捗を OpenAL 再生ゼロで無音追跡し、
 * TP や移動で音域内へ進入した瞬間に {@code dataMap}・CP 進捗・再生オフセット
 * ({@code AL_SEC_OFFSET}) を実車両へ引き継ぐマネージャ。
 *
 * <ul>
 * <li>遠景では OpenAL ソース消費・デコード負荷 0。</li>
 * <li>停車中・状態不変車両の {@code soundScript} は 20 tick に 1 回へ間引き、
 * 1 tick 合計 0.5ms 上限で残りを次 tick へラウンドロビン繰り越し（R-08）。</li>
 * <li>Paulscode 非同期コマンドスレッド対応のため、再生開始から最大 10 tick
 * {@code AL_PLAYING} 遷移を待って 1 回だけ {@code AL_SEC_OFFSET} を適用。
 * ストリーミング音（{@code AL_BUFFERS_QUEUED > 1}）や置換 SoundSystem 環境では安全にスキップ（R-04）。</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public final class DhShadowSoundTracker {

    public static final DhShadowSoundTracker INSTANCE = new DhShadowSoundTracker();

    private static final long SCRIPT_TIME_BUDGET_NS = 500_000L; // 0.5ms / tick
    private static final int IDLE_SCRIPT_INTERVAL_TICKS = 20;
    private static final int MAX_SEEK_WAIT_TICKS = 10;

    /** onModelChanged() NPE 封殺用の全シャドウ共有 no-op IUpdateVehicle (R-05) */
    public static final IUpdateVehicle NOOP_SOUND_UPDATER = new IUpdateVehicle() {
        @Override
        public void update() {
        }

        @Override
        public void onModelChanged() {
        }
    };

    public static final class ActiveSoundEntry {
        public final String domain;
        public final String path;
        public final boolean repeat;
        public float volume;
        public float pitch;
        public long startTimeMs;

        ActiveSoundEntry(String domain, String path, float volume, float pitch, boolean repeat, long startTimeMs) {
            this.domain = domain;
            this.path = path;
            this.volume = volume;
            this.pitch = pitch;
            this.repeat = repeat;
            this.startTimeMs = startTimeMs;
        }
    }

    public static final class PendingBroadcast {
        public final int entityId;
        public final float length;
        public final float maxRadius;
        public final String soundName;
        public final byte type;
        public final long startTimeMs;

        PendingBroadcast(int entityId, float length, float maxRadius, String soundName, byte type, long startTimeMs) {
            this.entityId = entityId;
            this.length = length;
            this.maxRadius = maxRadius;
            this.soundName = soundName;
            this.type = type;
            this.startTimeMs = startTimeMs;
        }
    }

    private static final class PendingSeek {
        final ISound sound;
        final float targetOffsetSec;
        final boolean repeat;
        int remainingTicks;

        PendingSeek(ISound sound, float targetOffsetSec, boolean repeat, int maxWaitTicks) {
            this.sound = sound;
            this.targetOffsetSec = targetOffsetSec;
            this.repeat = repeat;
            this.remainingTicks = maxWaitTicks;
        }
    }

    /**
     * {@code soundScriptPath} (Nashorn) から呼ばれる {@code SoundUpdaterTrain} 互換の無音プロキシ。
     * 音声再生は一切行わず、開始時刻と最新パラメータ・{@code dataMap} のみ保持する。
     */
    public static final class SilentSoundProxy extends SoundUpdaterTrain {
        private final Map<String, ActiveSoundEntry> activeSounds = new HashMap<String, ActiveSoundEntry>();
        private ResourceLocation lastAutoSound = null;
        private long lastAutoSoundStartMs = 0L;
        private int lastStateHash = Integer.MIN_VALUE;
        private int idleTickCounter = 0;

        public SilentSoundProxy(EntityTrainBase train) {
            super(null, train);
        }

        @Override
        public void update() {
            // 親 update() は呼ばず、updateSilent() 経由で安全に制御
        }

        public void updateSilent(EntityTrainBase train, long nowMs) {
            if (train == null || train.isDead) {
                this.activeSounds.clear();
                return;
            }
            ModelSetVehicleBaseClient<?> modelset;
            try {
                Object raw = train.getModelSet();
                if (!(raw instanceof ModelSetVehicleBaseClient)) {
                    return;
                }
                modelset = (ModelSetVehicleBaseClient<?>) raw;
            } catch (Throwable t) {
                return;
            }

            float speed = Math.abs(train.getSpeed());
            int stateHash = computeVehicleStateHash(train, speed);
            boolean moving = speed > 1.0E-4F;
            if (!moving && stateHash == this.lastStateHash) {
                if (++this.idleTickCounter < IDLE_SCRIPT_INTERVAL_TICKS) {
                    return;
                }
                this.idleTickCounter = 0;
            } else {
                this.idleTickCounter = 0;
                this.lastStateHash = stateHash;
            }

            if (modelset.se != null) {
                try {
                    ScriptUtil.doScriptIgnoreError(modelset.se, "onUpdate", this);
                } catch (Throwable ignored) {
                }
            } else {
                ResourceLocation auto = getSound(modelset);
                if (auto == null ? this.lastAutoSound != null : !auto.equals(this.lastAutoSound)) {
                    this.lastAutoSound = auto;
                    this.lastAutoSoundStartMs = nowMs;
                }
            }
        }

        private static int computeVehicleStateHash(EntityTrainBase train, float speed) {
            int h = Float.floatToIntBits(speed);
            h = 31 * h + train.getNotch();
            h = 31 * h + train.getTrainStateData(4); // door
            h = 31 * h + train.getSignal();
            h = 31 * h + (train.complessorActive ? 1 : 0);
            return h;
        }

        @Override
        public void playSound(String domain, String path, float volume, float pitch) {
            this.playSound(domain, path, volume, pitch, true);
        }

        @Override
        public void playSound(String domain, String path, float volume, float pitch, boolean repeat) {
            if (domain == null || path == null) {
                return;
            }
            String key = domain + ":" + path;
            ActiveSoundEntry entry = this.activeSounds.get(key);
            if (entry == null) {
                this.activeSounds.put(key, new ActiveSoundEntry(domain, path, volume, pitch, repeat, System.currentTimeMillis()));
            } else {
                entry.volume = volume;
                entry.pitch = pitch;
            }
        }

        @Override
        public void stopSound(String domain, String path) {
            if (domain == null || path == null) {
                return;
            }
            this.activeSounds.remove(domain + ":" + path);
        }

        @Override
        public void stopAllSounds() {
            this.activeSounds.clear();
            this.lastAutoSound = null;
        }

        @Override
        public void onModelChanged() {
            this.stopAllSounds();
        }

        public Map<String, ActiveSoundEntry> getActiveSounds() {
            return this.activeSounds;
        }

        public Map<Integer, Object> getInternalDataMap() {
            return this.dataMap;
        }

        public ResourceLocation getLastAutoSound() {
            return this.lastAutoSound;
        }

        public long getLastAutoSoundStartMs() {
            return this.lastAutoSoundStartMs;
        }
    }

    // 車両 ID -> SilentSoundProxy
    private final Map<Integer, SilentSoundProxy> proxiesByEntityId = new HashMap<Integer, SilentSoundProxy>();
    // 遠景受信した車内放送キュー（entityId -> broadcasts）
    private final Map<Integer, List<PendingBroadcast>> pendingBroadcasts = new HashMap<Integer, List<PendingBroadcast>>();
    // 再生開始直後の AL_SEC_OFFSET 適用待ちリスト
    private final List<PendingSeek> pendingSeeks = new ArrayList<PendingSeek>();
    private int roundRobinCursor = 0;
    private final List<Integer> idBuffer = new ArrayList<Integer>();

    // Paulscode リフレクションキャッシュ（初回 1 回のみ解決、失敗時はフォールバック）
    private static boolean reflectAttempted = false;
    private static boolean reflectOk = false;
    private static Field fSoundUpdaterDataMap;
    private static Field fSndManager;
    private static Field fSndSystem;
    private static Field fPlayingSounds;
    private static Field fSoundLibrary;
    private static Field fSourceMap;
    private static Field fChannel;
    private static Field fAlSource;

    private DhShadowSoundTracker() {
    }

    public void clearAll() {
        proxiesByEntityId.clear();
        pendingBroadcasts.clear();
        pendingSeeks.clear();
        idBuffer.clear();
        roundRobinCursor = 0;
    }

    public void removeEntity(int entityId) {
        proxiesByEntityId.remove(Integer.valueOf(entityId));
        pendingBroadcasts.remove(Integer.valueOf(entityId));
    }

    public SilentSoundProxy getOrCreateProxy(EntityTrainBase shadowTrain) {
        Integer key = Integer.valueOf(shadowTrain.getEntityId());
        SilentSoundProxy proxy = proxiesByEntityId.get(key);
        if (proxy == null) {
            proxy = new SilentSoundProxy(shadowTrain);
            proxiesByEntityId.put(key, proxy);
        }
        return proxy;
    }

    /**
     * {@code MessagePlayTrainSoundHandler} から呼ばれる：遠景列車不在時に車内放送を破棄せず時刻付き保持（R-04）。
     */
    public boolean recordFarBroadcast(int entityId, float length, float maxRadius, String soundName, byte type) {
        if (!DhFarEntityManager.INSTANCE.hasShadow(entityId)) {
            return false;
        }
        Integer key = Integer.valueOf(entityId);
        List<PendingBroadcast> list = pendingBroadcasts.get(key);
        if (list == null) {
            list = new ArrayList<PendingBroadcast>(2);
            pendingBroadcasts.put(key, list);
        }
        if (list.size() >= 4) {
            list.remove(0);
        }
        list.add(new PendingBroadcast(entityId, length, maxRadius, soundName, type, System.currentTimeMillis()));
        return true;
    }

    /**
     * 毎クライアント Tick 終了時に呼ばれ、0.5ms 上限ラウンドロビンで無音追跡＆保留シークを処理する。
     */
    public void tick(Map<Integer, DhFarEntityManager.ShadowEntry> shadows, Entity viewer) {
        long nowMs = System.currentTimeMillis();
        long startNs = System.nanoTime();

        // 1. 保留中の OpenAL シークを監視・適用
        if (!pendingSeeks.isEmpty()) {
            processPendingSeeks();
        }

        // 2. 古い遠景放送（60 秒超）を掃除
        if (!pendingBroadcasts.isEmpty()) {
            Iterator<Map.Entry<Integer, List<PendingBroadcast>>> bit = pendingBroadcasts.entrySet().iterator();
            while (bit.hasNext()) {
                List<PendingBroadcast> list = bit.next().getValue();
                for (int i = list.size() - 1; i >= 0; i--) {
                    if (nowMs - list.get(i).startTimeMs > 60_000L) {
                        list.remove(i);
                    }
                }
                if (list.isEmpty()) {
                    bit.remove();
                }
            }
        }

        // 3. 遠景シャドウ列車の無音 soundScript 更新（0.5ms 上限ラウンドロビン）
        if (shadows.isEmpty()) {
            return;
        }
        idBuffer.clear();
        for (Map.Entry<Integer, DhFarEntityManager.ShadowEntry> e : shadows.entrySet()) {
            DhFarEntityManager.ShadowEntry se = e.getValue();
            if (se.shadowEntity instanceof EntityTrainBase && !se.liveActive) {
                idBuffer.add(e.getKey());
            }
        }
        int total = idBuffer.size();
        if (total == 0) {
            return;
        }
        if (roundRobinCursor >= total) {
            roundRobinCursor = 0;
        }
        int processed = 0;
        while (processed < total) {
            if (processed > 0 && (System.nanoTime() - startNs) >= SCRIPT_TIME_BUDGET_NS) {
                break;
            }
            int idx = (roundRobinCursor + processed) % total;
            Integer id = idBuffer.get(idx);
            DhFarEntityManager.ShadowEntry se = shadows.get(id);
            if (se != null && se.shadowEntity instanceof EntityTrainBase) {
                SilentSoundProxy proxy = getOrCreateProxy((EntityTrainBase) se.shadowEntity);
                proxy.updateSilent((EntityTrainBase) se.shadowEntity, nowMs);
            }
            processed++;
        }
        roundRobinCursor = (roundRobinCursor + processed) % total;
    }

    /**
     * TP や移動で実 {@link EntityTrainBase} が音域内に進入・有効化された瞬間に、
     * シャドウで追跡していた {@code dataMap}・サウンド再生進捗・遠景放送を引き継ぎ、
     * 非同期シークキューへ積む。
     */
    public void handoffToLiveTrain(EntityTrainBase liveTrain) {
        if (liveTrain == null) {
            return;
        }
        int entityId = liveTrain.getEntityId();
        Integer key = Integer.valueOf(entityId);
        long nowMs = System.currentTimeMillis();

        // 1. 無音 soundScript プロキシの dataMap & アクティブ音を実車両へ引き継ぎ
        SilentSoundProxy proxy = proxiesByEntityId.get(key);
        if (proxy != null) {
            copyDataMapToLive(liveTrain, proxy);
            try {
                Object rawModel = liveTrain.getModelSet();
                if (rawModel instanceof ModelSetVehicleBaseClient) {
                    ModelSetVehicleBaseClient<?> ms = (ModelSetVehicleBaseClient<?>) rawModel;
                    if (ms.se == null && proxy.getLastAutoSound() != null) {
                        float elapsedSec = Math.max(0.0F, (nowMs - proxy.getLastAutoSoundStartMs()) / 1000.0F);
                        if (elapsedSec > 0.25F) {
                            scheduleSeekForNextPlaying(proxy.getLastAutoSound(), elapsedSec, true);
                        }
                    } else if (!proxy.getActiveSounds().isEmpty()) {
                        for (ActiveSoundEntry entry : proxy.getActiveSounds().values()) {
                            float elapsedSec = Math.max(0.0F, (nowMs - entry.startTimeMs) / 1000.0F);
                            if (elapsedSec > 0.25F) {
                                scheduleSeekForNextPlaying(new ResourceLocation(entry.domain, entry.path), elapsedSec,
                                        entry.repeat);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        // 2. 遠景受信して保留していた車内放送を途中進捗から再生再開
        List<PendingBroadcast> broadcasts = pendingBroadcasts.remove(key);
        if (broadcasts != null && !broadcasts.isEmpty()) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.getSoundHandler() != null) {
                for (int i = 0; i < broadcasts.size(); i++) {
                    PendingBroadcast pb = broadcasts.get(i);
                    float elapsedSec = (nowMs - pb.startTimeMs) / 1000.0F;
                    if (elapsedSec < 0.0F || elapsedSec > 60.0F) {
                        continue;
                    }
                    TrainLineSegmentSound snd = new TrainLineSegmentSound(
                            liveTrain, pb.length, pb.maxRadius, pb.soundName, pb.type);
                    mc.getSoundHandler().playSound(snd);
                    if (elapsedSec > 0.2F) {
                        pendingSeeks.add(new PendingSeek(snd, elapsedSec, false, MAX_SEEK_WAIT_TICKS));
                    }
                }
            }
        }
    }

    private void scheduleSeekForNextPlaying(final ResourceLocation targetLoc, final float offsetSec, final boolean repeat) {
        if (targetLoc == null) {
            return;
        }
        // 既に実 SoundUpdater が生成している再生中 ISound に一致するものがあれば後段のポーリングでシーク
        ensureReflect();
        if (!reflectOk) {
            return;
        }
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc == null || mc.getSoundHandler() == null) {
                return;
            }
            Object sndMgr = fSndManager.get(mc.getSoundHandler());
            if (sndMgr == null) {
                return;
            }
            @SuppressWarnings("unchecked")
            Map<ISound, String> playing = (Map<ISound, String>) fPlayingSounds.get(sndMgr);
            if (playing == null || playing.isEmpty()) {
                return;
            }
            for (ISound snd : playing.keySet()) {
                if (snd != null && targetLoc.equals(snd.getPositionedSoundLocation())) {
                    pendingSeeks.add(new PendingSeek(snd, offsetSec, repeat, MAX_SEEK_WAIT_TICKS));
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void copyDataMapToLive(EntityTrainBase liveTrain, SilentSoundProxy proxy) {
        Map<Integer, Object> srcMap = proxy.getInternalDataMap();
        if (srcMap == null || srcMap.isEmpty()) {
            return;
        }
        try {
            Field fUpdater = EntityVehicleBase.class.getDeclaredField("soundUpdater");
            fUpdater.setAccessible(true);
            Object updater = fUpdater.get(liveTrain);
            if (updater instanceof SoundUpdaterVehicle) {
                if (fSoundUpdaterDataMap == null) {
                    fSoundUpdaterDataMap = SoundUpdaterVehicle.class.getDeclaredField("dataMap");
                    fSoundUpdaterDataMap.setAccessible(true);
                }
                @SuppressWarnings("unchecked")
                Map<Integer, Object> dst = (Map<Integer, Object>) fSoundUpdaterDataMap.get(updater);
                if (dst == null) {
                    dst = new HashMap<Integer, Object>(srcMap);
                    fSoundUpdaterDataMap.set(updater, dst);
                } else {
                    dst.putAll(srcMap);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void processPendingSeeks() {
        ensureReflect();
        if (!reflectOk) {
            pendingSeeks.clear();
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getSoundHandler() == null) {
            return;
        }
        try {
            Object sndMgr = fSndManager.get(mc.getSoundHandler());
            if (sndMgr == null) return;
            Object sndSys = fSndSystem.get(sndMgr);
            if (sndSys == null) return;
            @SuppressWarnings("unchecked")
            Map<ISound, String> playing = (Map<ISound, String>) fPlayingSounds.get(sndMgr);
            Object lib = fSoundLibrary.get(sndSys);
            if (playing == null || lib == null) return;
            @SuppressWarnings("unchecked")
            Map<String, Source> sources = (Map<String, Source>) fSourceMap.get(lib);
            if (sources == null) return;

            for (int i = pendingSeeks.size() - 1; i >= 0; i--) {
                PendingSeek ps = pendingSeeks.get(i);
                if (--ps.remainingTicks <= 0) {
                    pendingSeeks.remove(i);
                    continue;
                }
                String sourceName = playing.get(ps.sound);
                if (sourceName == null) {
                    continue;
                }
                Source src = sources.get(sourceName);
                if (src == null || src.channel == null) {
                    continue;
                }
                if (!(src.channel instanceof ChannelLWJGLOpenAL)) {
                    // OpenAL 以外のカスタム SoundSystem 環境は安全に諦める
                    pendingSeeks.remove(i);
                    continue;
                }
                IntBuffer alBuf = (IntBuffer) fAlSource.get(src.channel);
                if (alBuf == null || alBuf.capacity() < 1) {
                    pendingSeeks.remove(i);
                    continue;
                }
                int srcId = alBuf.get(0);
                if (srcId <= 0) {
                    continue;
                }
                int state = AL10.alGetSourcei(srcId, AL10.AL_SOURCE_STATE);
                if (state != AL10.AL_PLAYING) {
                    continue;
                }
                // ストリーミング再生（AL_BUFFERS_QUEUED > 1）は数秒超シーク不可のため無害スキップ
                int queued = AL10.alGetSourcei(srcId, AL10.AL_BUFFERS_QUEUED);
                if (queued > 1) {
                    pendingSeeks.remove(i);
                    continue;
                }
                int bufId = AL10.alGetSourcei(srcId, AL10.AL_BUFFER);
                if (bufId > 0) {
                    int size = AL10.alGetBufferi(bufId, AL10.AL_SIZE);
                    int bits = AL10.alGetBufferi(bufId, AL10.AL_BITS);
                    int ch = AL10.alGetBufferi(bufId, AL10.AL_CHANNELS);
                    int freq = AL10.alGetBufferi(bufId, AL10.AL_FREQUENCY);
                    if (bits > 0 && ch > 0 && freq > 0 && size > 0) {
                        float duration = (float) size / (float) ((bits >> 3) * ch * freq);
                        if (duration > 0.05F) {
                            float target = ps.repeat ? (ps.targetOffsetSec % duration) : ps.targetOffsetSec;
                            if (target >= 0.0F && target < duration - 0.05F) {
                                AL10.alSourcef(srcId, AL11.AL_SEC_OFFSET, target);
                            }
                        }
                    }
                }
                pendingSeeks.remove(i);
            }
        } catch (Throwable ignored) {
            pendingSeeks.clear();
        }
    }

    private static void ensureReflect() {
        if (reflectAttempted) {
            return;
        }
        reflectAttempted = true;
        try {
            fSndManager = findField(SoundHandler.class, "sndManager", "field_147694_f");
            fSndSystem = findField(SoundManager.class, "sndSystem", "field_148620_e");
            fPlayingSounds = findField(SoundManager.class, "playingSounds", "field_148629_h");
            fSoundLibrary = findField(SoundSystem.class, "soundLibrary");
            fSourceMap = findField(Library.class, "sourceMap");
            fChannel = findField(Source.class, "channel");
            fAlSource = findField(ChannelLWJGLOpenAL.class, "ALSource");
            reflectOk = (fSndManager != null && fSndSystem != null && fPlayingSounds != null
                    && fSoundLibrary != null && fSourceMap != null && fAlSource != null);
        } catch (Throwable t) {
            reflectOk = false;
        }
    }

    private static Field findField(Class<?> cls, String... names) {
        for (Class<?> cur = cls; cur != null; cur = cur.getSuperclass()) {
            for (int i = 0; i < names.length; i++) {
                try {
                    Field f = cur.getDeclaredField(names[i]);
                    f.setAccessible(true);
                    return f;
                } catch (NoSuchFieldException ignored) {
                }
            }
        }
        return null;
    }
}
