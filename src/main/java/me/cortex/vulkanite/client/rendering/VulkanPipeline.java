package me.cortex.vulkanite.client.rendering;

import com.mojang.blaze3d.opengl.GlTexture;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import me.cortex.vulkanite.acceleration.AccelerationManager;
import me.cortex.vulkanite.client.Vulkanite;
import me.cortex.vulkanite.compat.IVGBuffer;
import me.cortex.vulkanite.compat.IVGImage;
import me.cortex.vulkanite.compat.RaytracingShaderSet;
import me.cortex.vulkanite.lib.base.VContext;
import me.cortex.vulkanite.lib.base.VRef;
import me.cortex.vulkanite.lib.base.VRegistry;
import me.cortex.vulkanite.lib.cmd.VCmdBuff;
import me.cortex.vulkanite.lib.cmd.VCommandPool;
import me.cortex.vulkanite.lib.descriptors.DescriptorSetLayoutBuilder;
import me.cortex.vulkanite.lib.descriptors.DescriptorUpdateBuilder;
import me.cortex.vulkanite.lib.descriptors.VDescriptorSet;
import me.cortex.vulkanite.lib.descriptors.VDescriptorSetLayout;
import me.cortex.vulkanite.lib.memory.*;
import me.cortex.vulkanite.lib.other.VImageView;
import me.cortex.vulkanite.lib.other.VSampler;
import me.cortex.vulkanite.lib.other.VUtil;
import me.cortex.vulkanite.lib.other.sync.VSemaphore;
import me.cortex.vulkanite.lib.pipeline.RaytracePipelineBuilder;
import me.cortex.vulkanite.lib.pipeline.VRaytracePipeline;
import me.cortex.vulkanite.lib.shader.reflection.ShaderReflection;
import net.irisshaders.aperture.pbr.texture.PBRTextureHolder;
import net.irisshaders.aperture.pbr.texture.PBRTextureManager;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.profiling.Profiler;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import java.nio.ByteBuffer;
import java.util.*;

import static org.lwjgl.opengl.EXTSemaphore.GL_LAYOUT_GENERAL_EXT;
import static org.lwjgl.opengl.GL11C.glFinish;
import static org.lwjgl.opengl.GL11C.glFlush;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.util.vma.Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT;
import static org.lwjgl.vulkan.KHRAccelerationStructure.VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR;
import static org.lwjgl.vulkan.KHRRayTracingPipeline.*;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK12.*;

public class VulkanPipeline {
    private final VContext ctx;
    private final AccelerationManager accelerationManager;
    private VRef<VDescriptorSetLayout> textureSetLayout;
    private VRef<VAccelerationStructure> tlas;

    public VRef<VDescriptorSet> getBuiltinSet() {
        return accelerationManager.getGeometrySet();
    }

    public VRef<VAccelerationStructure> getTLAS() {
        return tlas;
    }

    public VRef<VDescriptorSetLayout> getBuiltinLayout() {
        return accelerationManager.getGeometryLayout();
    }

    private record RtPipeline(VRef<VRaytracePipeline> pipeline) {}
    private final ArrayList<RtPipeline> raytracePipelines = new ArrayList<>();

    private final VRef<VSampler> sampler;
    private final VRef<VSampler> ctexSampler;

    private final SharedImageViewTracker blockAtlasView;
    private final SharedImageViewTracker blockAtlasNormalView;
    private final SharedImageViewTracker blockAtlasSpecularView;

    private final VRef<VImage> placeholderSpecular;
    private final VRef<VImageView> placeholderSpecularView;
    private final VRef<VImage> placeholderNormals;
    private final VRef<VImageView> placeholderNormalsView;

    private final int maxIrisRenderTargets = 16;

    private final boolean supportsEntities;

    private final PoolLinearAllocator uboAllocator;

    public VulkanPipeline(VContext ctx, AccelerationManager accelerationManager) {
        this.ctx = ctx;
        this.accelerationManager = accelerationManager;

        var layoutBuilder = new DescriptorSetLayoutBuilder(
                VK_DESCRIPTOR_SET_LAYOUT_CREATE_UPDATE_AFTER_BIND_POOL_BIT);
        layoutBuilder.binding(0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 65536, VK_SHADER_STAGE_ALL);
        layoutBuilder.setBindingFlags(0,
                VK_DESCRIPTOR_BINDING_VARIABLE_DESCRIPTOR_COUNT_BIT
                        | VK_DESCRIPTOR_BINDING_UPDATE_UNUSED_WHILE_PENDING_BIT
                        | VK_DESCRIPTOR_BINDING_PARTIALLY_BOUND_BIT);
        textureSetLayout = layoutBuilder.build(ctx);

        this.blockAtlasView = new SharedImageViewTracker(ctx, () -> {
            AbstractTexture blockAtlas = Minecraft.getInstance().getTextureManager().getTexture(ResourceLocation.fromNamespaceAndPath("minecraft", "textures/atlas/blocks.png"));
            return ((IVGImage) blockAtlas).getVGImage();
        });
        this.blockAtlasNormalView = new SharedImageViewTracker(ctx, () -> {
            AbstractTexture blockAtlas = Minecraft.getInstance().getTextureManager().getTexture(ResourceLocation.fromNamespaceAndPath("minecraft", "textures/atlas/blocks.png"));
            PBRTextureHolder holder = PBRTextureManager.INSTANCE.getOrLoadHolder(((GlTexture) blockAtlas.getTexture()).glId());//((TextureAtlasExtension)blockAtlas).getPBRHolder()
            return ((IVGImage) holder.normalTexture()).getVGImage();
        });
        this.blockAtlasSpecularView = new SharedImageViewTracker(ctx, () -> {
            AbstractTexture blockAtlas = Minecraft.getInstance().getTextureManager().getTexture(ResourceLocation.fromNamespaceAndPath("minecraft", "textures/atlas/blocks.png"));
            PBRTextureHolder holder = PBRTextureManager.INSTANCE.getOrLoadHolder(((GlTexture) blockAtlas.getTexture()).glId());//((TextureAtlasExtension)blockAtlas).getPBRHolder()
            return ((IVGImage) holder.specularTexture()).getVGImage();
        });

        {
            this.placeholderSpecular = ctx.memory.createImage2D(4, 4, 1, VK_FORMAT_R8G8B8A8_UNORM, VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            this.placeholderSpecularView = VImageView.create(ctx, placeholderSpecular);
            this.placeholderNormals = ctx.memory.createImage2D(4, 4, 1, VK_FORMAT_R32G32B32A32_SFLOAT, VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            this.placeholderNormalsView = VImageView.create(ctx, placeholderNormals);

            try (var stack = stackPush()) {
                var initZeros = stack.callocInt(4 * 4);
                var initNormals = stack.mallocFloat(4 * 4 * 4);
                for (int i = 0; i < 4 * 4; i++) {
                    initNormals.put(new float[]{0.5f, 0.5f, 1.0f, 1.0f});
                }
                initNormals.rewind();

                ctx.cmd.executeWait(cmd -> {
                    cmd.encodeImageTransition(placeholderSpecular, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_ASPECT_COLOR_BIT, 1);
                    cmd.encodeImageTransition(placeholderNormals, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_ASPECT_COLOR_BIT, 1);
                    cmd.encodeImageUpload(ctx.memory, MemoryUtil.memAddress(initZeros), placeholderSpecular, initZeros.capacity() * 4L, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
                    cmd.encodeImageUpload(ctx.memory, MemoryUtil.memAddress(initNormals), placeholderNormals, initNormals.capacity() * 4L, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
                    cmd.encodeImageTransition(placeholderSpecular, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_IMAGE_ASPECT_COLOR_BIT, 1);
                    cmd.encodeImageTransition(placeholderNormals, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_IMAGE_ASPECT_COLOR_BIT, 1);
                });
            }
        }

        this.sampler = VSampler.create(ctx, a -> a.magFilter(VK_FILTER_NEAREST)
                .minFilter(VK_FILTER_NEAREST)
                .mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST)
                .addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                .addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                .addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                .compareOp(VK_COMPARE_OP_NEVER)
                .maxLod(1)
                .borderColor(VK_BORDER_COLOR_INT_OPAQUE_BLACK)
                .maxAnisotropy(1.0f));

        this.ctexSampler = VSampler.create(ctx, a -> a.magFilter(VK_FILTER_LINEAR)
                .minFilter(VK_FILTER_LINEAR)
                .mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST)
                .addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                .addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                .addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                .compareOp(VK_COMPARE_OP_NEVER)
                .maxLod(1)
                .borderColor(VK_BORDER_COLOR_INT_OPAQUE_BLACK)
                .maxAnisotropy(1.0f));

        this.uboAllocator = new PoolLinearAllocator(ctx, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                32 * 1024,
                0, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT | VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT, VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT);

        if (true){//passes == null) {
            supportsEntities = false;
            return;
        }

        boolean supportsEntitiesT = true;
        //for (var pass : passes) {
            if(true){//if (pass.getRayHitCount() == 1) {
                supportsEntitiesT = false;
            }
        //}
        supportsEntities = supportsEntitiesT;

    }

    private final EntityCapture capture = new EntityCapture();
    private void captureEntities() {
        accelerationManager.setEntityData(supportsEntities?capture.capture(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false), Minecraft.getInstance().level):null);
    }

    public void newFrame() {
        if (tlas != null)         tlas.close();

        var prof = Profiler.get();

        if (GLFW.glfwGetKey(Minecraft.getInstance().getWindow().handle(), GLFW.GLFW_KEY_BACKSLASH) == GLFW.GLFW_PRESS) {

        }
        for (int i = 0; i < 15; i++) {
            if (VUtil._REPORT_GL_ERROR_()) {
                break;
            } else if (i == 14) {
                System.err.println("Found OpenGL errors generated outside Vulkanite that can't be cleared");
                VUtil._CHECK_GL_ERROR_();
            }
        }

        ctx.cmd.newFrame();
        VRegistry.INSTANCE.threadLocalCollect();

        prof.push("vulkanite_capture_entities");
        captureEntities();
        prof.pop();

        PBRTextureManager.notifyPBRTexturesChanged();

        prof.push("vulkanite_build_tlas");
        var cmd = ctx.cmd.getSingleUsePool().createCommandBuffer();
        this.tlas = accelerationManager.buildTLAS(0, cmd.get());
        ctx.cmd.submit(0, cmd);
        cmd.close();
        prof.pop();

        if (tlas == null) {
            VRegistry.INSTANCE.threadLocalCollect();
            glFinish();
            return;
        }
    }

    private Object2ObjectMap<AbstractTexture, SharedImageViewTracker> tracker = new Object2ObjectOpenHashMap<>();

    private SharedImageViewTracker getView(AbstractTexture texture) {
        return tracker.computeIfAbsent(texture, t -> {
            return new SharedImageViewTracker(ctx, () -> ((IVGImage) t).getVGImage());
        });
    }

    public void destory() {
        vkDeviceWaitIdle(ctx.device);
        ctx.cmd.newFrame();
        System.gc();
    }


}
