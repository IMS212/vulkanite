package me.cortex.vulkanite.aperture;

import com.mojang.blaze3d.systems.RenderPass;
import me.cortex.vulkanite.client.Vulkanite;
import me.cortex.vulkanite.client.rendering.SharedImageViewTracker;
import me.cortex.vulkanite.compat.IRenderTargetVkGetter;
import me.cortex.vulkanite.lib.base.VRef;
import me.cortex.vulkanite.lib.cmd.VCmdBuff;
import me.cortex.vulkanite.lib.memory.VImage;
import me.cortex.vulkanite.lib.other.VImageView;
import me.cortex.vulkanite.lib.other.VSampler;
import me.cortex.vulkanite.lib.other.sync.VGSemaphore;
import me.cortex.vulkanite.lib.other.sync.VSemaphore;
import net.irisshaders.aperture.pack.buffer.Buffer;
import net.irisshaders.aperture.pack.compiled.Command;
import net.irisshaders.aperture.pack.compiled.TextureView;
import net.irisshaders.aperture.pack.texture.Texture;

import java.util.*;

import static org.lwjgl.opengl.EXTSemaphore.GL_LAYOUT_GENERAL_EXT;
import static org.lwjgl.vulkan.VK10.*;

public class VulkanCommandBundle extends Command {
    private final RayTracingPipeline[] pipelines;
    private final Texture[] textures;
    private final Buffer[] buffers;
    private final VRef<VSampler> sampler;

    private VRef<VCmdBuff> cmdRef;
    private VCmdBuff cmd;
    private VRef<VSemaphore> vref_in;
    private VRef<VSemaphore> vref_out;
    private VRef<VGSemaphore> in;
    private int[] outImgsGlIds;
    private int[] outImgsGlLayouts;
    private VRef<VGSemaphore> out;
    private int[] outBufsGlIds;

    public VulkanCommandBundle(List<Command> pipelines) {
        this.pipelines = new RayTracingPipeline[pipelines.size()];
        for (int i = 0; i < pipelines.size(); i++) {
            if (pipelines.get(i) instanceof RayTracingPipeline) {
                this.pipelines[i] = (RayTracingPipeline) pipelines.get(i);
            } else if (pipelines.get(i) != null) {
                throw new IllegalArgumentException("All commands must be RayTracingPipelines");
            }
        }

        Set<Texture> textures = new HashSet<>();
        Set<Buffer> buffers = new HashSet<>();
        for (Command cmd : pipelines) {
            RayTracingPipeline pipeline = (RayTracingPipeline) cmd;
            for (Texture texture : pipeline.getReadTextures()) {
                if (texture != null) textures.add(texture);
            }
            for (TextureView texture : pipeline.getReadImages()) {
                if (texture != null) textures.add(texture.texture());
            }
            for (Buffer buffer : pipeline.getSsbo()) {
                if (buffer != null) buffers.add(buffer);
            }
            for (Buffer buffer : pipeline.getUbo()) {
                if (buffer != null) buffers.add(buffer);
            }
        }

        this.sampler = VSampler.create(Vulkanite.INSTANCE.getCtx(), a -> a.magFilter(VK_FILTER_NEAREST)
                .minFilter(VK_FILTER_NEAREST)
                .mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST)
                .addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                .addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                .addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                .compareOp(VK_COMPARE_OP_NEVER)
                .maxLod(1)
                .borderColor(VK_BORDER_COLOR_INT_OPAQUE_BLACK)
                .maxAnisotropy(1.0f));

        this.textures = textures.toArray(Texture[]::new);
        for (Texture texture : textures) {
            trackers.computeIfAbsent(texture, i -> new SharedImageViewTracker(Vulkanite.INSTANCE.getCtx(), () -> null));
        }
        this.buffers = buffers.toArray(Buffer[]::new);
    }

    @Override
    public String getName() {
        return "rtPipeline_" + hashCode();
    }

    @Override
    public void runPass(RenderPass renderPass) {
        startPass();
        for (RayTracingPipeline pipeline : pipelines) {
            pipeline.runPass(cmd, this);
        }
        endPass();
    }

    private void startPass() {
        var ctx = Vulkanite.INSTANCE.getCtx();

        this.in = ctx.sync.createSharedBinarySemaphore();
        this.outImgsGlIds = Arrays.stream(textures).mapToInt(i -> i.getId()).toArray();
        this.outBufsGlIds = Arrays.stream(buffers).mapToInt(i -> i.getId()).toArray();
        this.outImgsGlLayouts = Arrays.stream(textures).mapToInt(i -> GL_LAYOUT_GENERAL_EXT).toArray();
        in.get().glSignal(new int[0], outImgsGlIds, outImgsGlLayouts);

        this.cmdRef = ctx.cmd.getSingleUsePool().createCommandBuffer();
        this.cmd = cmdRef.get();

        var outImgs = Arrays.stream(textures).map(i -> new VRef<VImage>(((IRenderTargetVkGetter) (Object) i).getMain().get())).toList();

        this.out = ctx.sync.createSharedBinarySemaphore();

        this.vref_in = new VRef<VSemaphore>(in.get());
        this.vref_out = new VRef<VSemaphore>(out.get());

        for (VRef<VImage> texture : outImgs) {
            var img = texture;
            cmd.encodeImageTransition(img, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_ASPECT_COLOR_BIT, VK_REMAINING_MIP_LEVELS);
        }
    }

    private void endPass() {
        var ctx = Vulkanite.INSTANCE.getCtx();

        ctx.cmd.submit(0, cmdRef, Arrays.asList(vref_in), Arrays.asList(vref_out), null);
        cmdRef.close();
        out.get().glWait(new int[0], outImgsGlIds, outImgsGlLayouts);
        // glFlush();
        vref_in.close();
        vref_out.close();
        in.close();
        out.close();
    }

    public VRef<VSampler> getSampler() {
        return sampler;
    }

    @Override
    public void close() {
        for (RayTracingPipeline pipeline : pipelines) {
            pipeline.close();
        }
        sampler.close();
    }

    @Override
    public void reloadTextures() {

    }
    Map<Texture, SharedImageViewTracker> trackers = new HashMap<>();

    public VRef<VImageView> getImageView(Texture sampler) {
        return trackers.get(sampler).getView(() -> ((IRenderTargetVkGetter) sampler).getMain());
    }
}
