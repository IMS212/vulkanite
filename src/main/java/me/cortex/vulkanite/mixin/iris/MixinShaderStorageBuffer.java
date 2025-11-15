package me.cortex.vulkanite.mixin.iris;

import me.cortex.vulkanite.client.Vulkanite;
import me.cortex.vulkanite.compat.IVGBuffer;
import me.cortex.vulkanite.lib.base.VRef;
import me.cortex.vulkanite.lib.memory.VGBuffer;
import net.irisshaders.aperture.pack.buffer.GPUBuffer;
import org.lwjgl.opengl.GL46C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static org.lwjgl.opengl.GL15C.glDeleteBuffers;
import static org.lwjgl.vulkan.VK10.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
import static org.lwjgl.vulkan.VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT;

@Mixin(value = GPUBuffer.class, remap = false)
public class MixinShaderStorageBuffer implements IVGBuffer {
    @Shadow protected int id;
    @Unique
    private VRef<VGBuffer> vkBuffer;

    public VRef<VGBuffer> getBuffer() {
        return vkBuffer == null ? null : vkBuffer.addRef();
    }

    public void setBuffer(VRef<VGBuffer> buffer) {
        if (vkBuffer != null && buffer != null) {
            throw new IllegalStateException("Override buffer not null");
        }
        this.vkBuffer = buffer;
        if (buffer != null) {
            glDeleteBuffers(id);
            id = vkBuffer.get().glId;
        }
    }

    /**
     * @author
     * @reason
     */
    @Overwrite
    private int createBuffer(long size) {
        VRef<VGBuffer> buf = Vulkanite.INSTANCE.getCtx().memory.createSharedBuffer(size, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        this.vkBuffer = buf;
        int id = buf.get().glId;
        GL46C.glClearNamedBufferSubData(id, 33330, 0L, size, 36244, 5121, new int[]{0});
        return id;
    }

    //Vulkanite.INSTANCE.getCtx().memory.createSharedBuffer(size, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);

    @Inject(method = "destroy", at = @At(value = "TAIL"))
    private void redirectDelete(CallbackInfo ci) {
        if (vkBuffer != null) {
            vkBuffer = null;
        }
    }
}
