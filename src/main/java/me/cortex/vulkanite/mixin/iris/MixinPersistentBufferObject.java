package me.cortex.vulkanite.mixin.iris;

import me.cortex.vulkanite.client.Vulkanite;
import me.cortex.vulkanite.compat.IVGBuffer;
import me.cortex.vulkanite.lib.base.VRef;
import me.cortex.vulkanite.lib.memory.VGBuffer;
import net.irisshaders.aperture.pack.uniform.PersistentBufferObject;
import org.lwjgl.opengl.GL46C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import static org.lwjgl.opengl.GL15C.glDeleteBuffers;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK10.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT;

@Mixin(PersistentBufferObject.class)
public class MixinPersistentBufferObject implements IVGBuffer {
    @Shadow
    protected int bufferId;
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
            glDeleteBuffers(bufferId);
            bufferId = vkBuffer.get().glId;
        }
    }

    /**
     * @author
     * @reason
     */
    @Overwrite
    private int createBuffer(long size) {
        VRef<VGBuffer> buf = Vulkanite.INSTANCE.getCtx().memory.createSharedBufferMapping(size * 3, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, VK_MEMORY_PROPERTY_HOST_COHERENT_BIT | VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT);
        this.vkBuffer = buf;
        int id = buf.get().glId;
        GL46C.glClearNamedBufferSubData(id, 33330, 0L, size * 3, 36244, 5121, new int[]{0});
        return id;
    }

    @Overwrite
    private long mapBuffer(int bufferId, long size) {
        return vkBuffer.get().map();
    }

    @Redirect(method = "uploadData", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL46C;glFlushMappedNamedBufferRange(IJJ)V"))
    private void iris$noFlush(int i, long l, long g) {

    }

    //Vulkanite.INSTANCE.getCtx().memory.createSharedBuffer(size, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);

    @Redirect(method = "destroy", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL46C;glUnmapNamedBuffer(I)Z"))
    private boolean redirectDelete(int i) {
        if (vkBuffer != null) {
            vkBuffer.get().unmap();
            vkBuffer = null;
        }
        return false;
    }
}
