package net.suzumiya.crosstie.diagnostics;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * D-7: RTM 描画・JS スクリプト負荷プロファイラ。
 *
 * <p>非サンプリング時は {@code volatile boolean sampling == false} の 1 分岐のみでスキップされるため、
 * 通常プレイ時のオーバーヘッドは実質ゼロ。サンプリング中のみロックフリー構造で計測し、
 * 指定秒数経過または {@code /ct profile stop} で自動集計・レポート出力する。</p>
 */
public final class RtmPerformanceProfiler {

    public static final RtmPerformanceProfiler INSTANCE = new RtmPerformanceProfiler();

    public static final int DEFAULT_DURATION_SECONDS = 5;
    public static final int MIN_DURATION_SECONDS = 1;
    public static final int MAX_DURATION_SECONDS = 30;

    /**
     * サンプリング有効フラグ。全フック箇所はまずこのフラグのみを参照する。
     */
    public static volatile boolean sampling = false;

    private final ConcurrentHashMap<String, ProfileBucket> scriptBuckets = new ConcurrentHashMap<String, ProfileBucket>();
    private final ConcurrentHashMap<String, ProfileBucket> renderBuckets = new ConcurrentHashMap<String, ProfileBucket>();
    private final Object stateLock = new Object();

    private ICommandSender activeSender = null;
    private long startTimeNanos = 0L;
    private long endTimeNanos = 0L;
    private int plannedDurationSeconds = DEFAULT_DURATION_SECONDS;

    private RtmPerformanceProfiler() {
    }

    public boolean start(ICommandSender sender, int requestedSeconds) {
        int clamped = Math.max(MIN_DURATION_SECONDS, Math.min(MAX_DURATION_SECONDS, requestedSeconds));
        synchronized (stateLock) {
            if (sampling) {
                sendLang(sender, "crosstie.command.profile.already_running", EnumChatFormatting.YELLOW);
                return false;
            }
            scriptBuckets.clear();
            renderBuckets.clear();
            activeSender = sender;
            plannedDurationSeconds = clamped;
            startTimeNanos = System.nanoTime();
            endTimeNanos = startTimeNanos + (long) clamped * 1_000_000_000L;
            sampling = true;
        }
        sendLangArgs(sender, "crosstie.command.profile.started", EnumChatFormatting.AQUA, clamped);
        return true;
    }

    public boolean stop(ICommandSender stopper) {
        ProfileSnapshot snapshot;
        ICommandSender recipient;
        synchronized (stateLock) {
            if (!sampling) {
                sendLang(stopper, "crosstie.command.profile.not_running", EnumChatFormatting.YELLOW);
                return false;
            }
            sampling = false;
            long now = System.nanoTime();
            recipient = stopper != null ? stopper : activeSender;
            snapshot = buildSnapshotLocked(now);
            activeSender = null;
        }
        PackDiagnosticsReportWriter.deliverProfileResult(recipient, snapshot);
        return true;
    }

    public void clear() {
        synchronized (stateLock) {
            sampling = false;
            activeSender = null;
            scriptBuckets.clear();
            renderBuckets.clear();
        }
    }

    public static void recordScript(String key, long elapsedNanos) {
        if (!sampling || key == null || elapsedNanos < 0L) {
            return;
        }
        INSTANCE.recordInto(INSTANCE.scriptBuckets, key, elapsedNanos);
    }

    public static void recordRender(String key, long elapsedNanos) {
        if (!sampling || key == null || elapsedNanos < 0L) {
            return;
        }
        INSTANCE.recordInto(INSTANCE.renderBuckets, key, elapsedNanos);
    }

    private void recordInto(ConcurrentHashMap<String, ProfileBucket> map, String key, long elapsedNanos) {
        ProfileBucket bucket = map.get(key);
        if (bucket == null) {
            ProfileBucket created = new ProfileBucket();
            ProfileBucket existing = map.putIfAbsent(key, created);
            bucket = existing != null ? existing : created;
        }
        bucket.record(elapsedNanos);
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !sampling) {
            return;
        }
        checkAutoFinish();
    }

    public void checkAutoFinish() {
        if (!sampling) {
            return;
        }
        long now = System.nanoTime();
        if (now < endTimeNanos) {
            return;
        }
        ProfileSnapshot snapshot;
        ICommandSender recipient;
        synchronized (stateLock) {
            if (!sampling || now < endTimeNanos) {
                return;
            }
            sampling = false;
            recipient = activeSender;
            snapshot = buildSnapshotLocked(now);
            activeSender = null;
        }
        PackDiagnosticsReportWriter.deliverProfileResult(recipient, snapshot);
    }

    private ProfileSnapshot buildSnapshotLocked(long finishedNanos) {
        long actualNanos = Math.max(1L, finishedNanos - startTimeNanos);
        List<ProfileEntry> scripts = collectSortedEntries(scriptBuckets);
        List<ProfileEntry> renders = collectSortedEntries(renderBuckets);
        scriptBuckets.clear();
        renderBuckets.clear();
        return new ProfileSnapshot(plannedDurationSeconds, actualNanos, scripts, renders);
    }

    private static List<ProfileEntry> collectSortedEntries(ConcurrentHashMap<String, ProfileBucket> map) {
        List<ProfileEntry> list = new ArrayList<ProfileEntry>(map.size());
        for (Map.Entry<String, ProfileBucket> e : map.entrySet()) {
            ProfileBucket b = e.getValue();
            long total = b.totalNanos.sum();
            long calls = b.calls.sum();
            long max = b.maxNanos.get();
            if (calls > 0L) {
                list.add(new ProfileEntry(e.getKey(), total, calls, max));
            }
        }
        Collections.sort(list, new Comparator<ProfileEntry>() {
            @Override
            public int compare(ProfileEntry a, ProfileEntry b) {
                return Long.compare(b.totalNanos, a.totalNanos);
            }
        });
        return list;
    }

    private static void sendLang(ICommandSender sender, String key, EnumChatFormatting color) {
        if (sender == null) {
            return;
        }
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
        ChatComponentTranslation body = new ChatComponentTranslation(key);
        body.setChatStyle(new ChatStyle().setColor(color));
        root.appendSibling(body);
        sender.addChatMessage(root);
    }

    private static void sendLangArgs(ICommandSender sender, String key, EnumChatFormatting color, Object... args) {
        if (sender == null) {
            return;
        }
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
        ChatComponentTranslation body = new ChatComponentTranslation(key, args);
        body.setChatStyle(new ChatStyle().setColor(color));
        root.appendSibling(body);
        sender.addChatMessage(root);
    }

    private static final class ProfileBucket {
        final LongAdder totalNanos = new LongAdder();
        final LongAdder calls = new LongAdder();
        final AtomicLong maxNanos = new AtomicLong(0L);

        void record(long elapsedNanos) {
            totalNanos.add(elapsedNanos);
            calls.increment();
            long prev = maxNanos.get();
            while (elapsedNanos > prev) {
                if (maxNanos.compareAndSet(prev, elapsedNanos)) {
                    break;
                }
                prev = maxNanos.get();
            }
        }
    }

    public static final class ProfileEntry {
        public final String key;
        public final long totalNanos;
        public final long calls;
        public final long maxNanos;

        public ProfileEntry(String key, long totalNanos, long calls, long maxNanos) {
            this.key = key;
            this.totalNanos = totalNanos;
            this.calls = calls;
            this.maxNanos = maxNanos;
        }

        public double getTotalMs() {
            return totalNanos / 1_000_000.0D;
        }

        public double getAvgUs() {
            return calls > 0L ? (totalNanos / (double) calls) / 1_000.0D : 0.0D;
        }

        public double getMaxMs() {
            return maxNanos / 1_000_000.0D;
        }
    }

    public static final class ProfileSnapshot {
        public final int plannedSeconds;
        public final long actualNanos;
        public final List<ProfileEntry> scriptEntries;
        public final List<ProfileEntry> renderEntries;

        public ProfileSnapshot(int plannedSeconds, long actualNanos,
                List<ProfileEntry> scriptEntries, List<ProfileEntry> renderEntries) {
            this.plannedSeconds = plannedSeconds;
            this.actualNanos = actualNanos;
            this.scriptEntries = scriptEntries;
            this.renderEntries = renderEntries;
        }

        public double getActualSeconds() {
            return actualNanos / 1_000_000_000.0D;
        }
    }
}
