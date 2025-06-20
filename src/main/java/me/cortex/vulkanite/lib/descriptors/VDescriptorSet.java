package me.cortex.vulkanite.lib.descriptors;

import it.unimi.dsi.fastutil.ints.Int2ObjectArrayMap;
import me.cortex.vulkanite.lib.base.VContext;
import me.cortex.vulkanite.lib.base.VObject;
import me.cortex.vulkanite.lib.base.VRef;
import org.lwjgl.vulkan.VkCopyDescriptorSet;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK10.vkUpdateDescriptorSets;

public class VDescriptorSet extends VObject {
    public final long poolHandle;
    public final long set;
    private final VRef<VDescriptorPool> pool;
    private final Int2ObjectArrayMap<VRef<VObject>> refs = new Int2ObjectArrayMap<>();
    public boolean freed;

    protected VDescriptorSet(VRef<VDescriptorPool> pool, long poolHandle, long set) {
        this.pool = pool;
        this.poolHandle = poolHandle;
        this.set = set;
    }

    public void addRef(int binding, VRef<VObject> ref) {
        if (freed) throw new IllegalStateException("Cannot add reference to freed descriptor set");
        var old = refs.put(binding, ref);
        if (old != null) {
            old.close();
        }
    }

    public void removeRef(int binding) {
        var old = refs.remove(binding);
        if (old != null) {
            old.close();
        }
    }

    @Override
    protected void free() {
        freed = true;
        pool.get().freeSet(this);
        refs.values().forEach(VRef::close);
    }

    public void copyFrom(VContext ctx, VRef<VDescriptorSet> other, int setCapacity) {
        if (freed) throw new IllegalStateException("Cannot add reference to freed descriptor set");

        for (var entry : other.get().refs.int2ObjectEntrySet()) {
            refs.put(entry.getIntKey(), entry.getValue().addRef());
        }

        try (var stack = stackPush()) {
            var setCopy = VkCopyDescriptorSet.calloc(1, stack);
            setCopy.get(0)
                    .sType$Default()
                    .srcSet(other.get().set)
                    .dstSet(set)
                    .descriptorCount(setCapacity);
            vkUpdateDescriptorSets(ctx.device, null, setCopy);
        }
    }
}
