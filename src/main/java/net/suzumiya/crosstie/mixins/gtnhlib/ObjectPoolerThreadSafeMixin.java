package net.suzumiya.crosstie.mixins.gtnhlib;

import java.util.Arrays;
import java.util.Collection;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * ObjectPoolerにスレッドセーフ性を追加するMixin。
 *
 * <p>
 * 内部プールをロックフリーな {@link ConcurrentLinkedQueue} に置き換えることで、
 * マルチスレッド環境からの同時アクセスに対する安全性を確保しています。
 */
@Mixin(targets = "com.gtnewhorizon.gtnhlib.util.ObjectPooler", remap = false)
public abstract class ObjectPoolerThreadSafeMixin<T> {

    @Unique
    private final ConcurrentLinkedQueue<T> crosstie$lockFreePool = new ConcurrentLinkedQueue<>();

    @Overwrite
    public T getInstance() {
        T obj = crosstie$lockFreePool.poll();
        return obj != null ? obj : crosstie$getInstanceSupplier().get();
    }

    @Overwrite
    public void releaseInstance(T instance) {
        if (instance == null) {
            return;
        }
        crosstie$lockFreePool.offer(instance);
    }

    @Overwrite
    public void releaseInstances(Collection<T> instances) {
        for (T instance : instances) {
            if (instance != null) {
                crosstie$lockFreePool.offer(instance);
            }
        }
        instances.clear();
    }

    /**
     * 配列内の非null要素をロックフリープールへ返却し、配列要素をnullクリアします。
     */
    @Overwrite
    public void releaseInstances(T[] instances) {
        for (T instance : instances) {
            if (instance != null) {
                crosstie$lockFreePool.offer(instance);
            }
        }
        Arrays.fill(instances, null);
    }

    @Accessor(value = "instanceSupplier", remap = false)
    protected abstract Supplier<T> crosstie$getInstanceSupplier();
}