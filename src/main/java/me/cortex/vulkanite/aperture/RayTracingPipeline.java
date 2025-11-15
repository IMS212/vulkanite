package me.cortex.vulkanite.aperture;

import com.mojang.blaze3d.systems.RenderPass;
import me.cortex.vulkanite.client.Vulkanite;
import me.cortex.vulkanite.compat.IVGBuffer;
import me.cortex.vulkanite.lib.base.VRef;
import me.cortex.vulkanite.lib.cmd.VCmdBuff;
import me.cortex.vulkanite.lib.descriptors.*;
import me.cortex.vulkanite.lib.pipeline.RaytracePipelineBuilder;
import me.cortex.vulkanite.lib.pipeline.VRaytracePipeline;
import me.cortex.vulkanite.lib.shader.ShaderModule;
import me.cortex.vulkanite.lib.shader.VShader;
import me.cortex.vulkanite.lib.shader.reflection.ShaderReflection;
import net.irisshaders.aperture.pack.AperturePipeline;
import net.irisshaders.aperture.pack.buffer.Buffer;
import net.irisshaders.aperture.pack.compiled.Command;
import net.irisshaders.aperture.pack.compiled.IndirectPointer;
import net.irisshaders.aperture.pack.compiled.TextureView;
import net.irisshaders.aperture.pack.js.objects.ExportModule;
import net.irisshaders.aperture.pack.program.ProgramState;
import net.irisshaders.aperture.pack.texture.Texture;
import net.irisshaders.aperture.platform.PlatformHelpers;
import net.irisshaders.aperture.slang.CompileType;
import net.irisshaders.aperture.slang.SlangCompiler;
import net.irisshaders.slang.*;
import org.joml.Vector3i;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static me.cortex.vulkanite.lib.other.VUtil._CHECK_;
import static org.lwjgl.vulkan.KHRAccelerationStructure.VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR;
import static org.lwjgl.vulkan.KHRRayTracingPipeline.*;
import static org.lwjgl.vulkan.VK10.*;

public class RayTracingPipeline extends Command {
    private final String name;
    private final String location;
    private final Vector3i workGroups;
    private final ExportModule[] exports;
    private final IndirectPointer indirect;
    private final Map<String, String> overrides;

    private static SlangCompiler compiler;
    private final Texture[] samplers;
    private final TextureView[] images;
    private final Buffer[] ssbo;
    private final Buffer[] ubo;
    private final ShaderReflection.Set set;
    private final VRef<VDescriptorPool> pool;
    private final AperturePipeline pipeline;
    private int accelLocation = -1;
    private VRef<VRaytracePipeline> rtPipeline;

    public static void onNewPipeline(AperturePipeline pipeline, Path root) {
        if (compiler != null) compiler.destroy();
        compiler = new SlangCompiler(pipeline, root, true);
    }

    public RayTracingPipeline(AperturePipeline pipeline, String name, String location, Vector3i workGroups, ExportModule[] exports, IndirectPointer indirect, Map<String, String> overrides) {
        this.name = name;
        this.location = location;
        this.workGroups = workGroups;
        this.exports = exports;
        this.indirect = indirect;
        this.overrides = overrides;
        this.pipeline = pipeline;

        SlangModule module = compiler.loadModule(location);
        SlangEntryPoint rGen = module.findEntryPoint("generateRays");
        SlangEntryPoint rHitTerrain = module.findEntryPoint("hitTerrain");
        SlangEntryPoint aHitTerrain = module.findEntryPoint("anyHitTerrain");
        SlangEntryPoint miss = module.findEntryPoint("miss");

        SlangCompile result = compiler.compile(ExportModule.createModuleList(compiler, exports, pipeline.getGlobalExportList(), module), new SlangEntryPoint[] { rGen, rHitTerrain, aHitTerrain, miss }, CompileType.RT);
        SlangLink link = compiler.link(result);
        ReflectedVariable[] reflection = compiler.reflect(result, link);

        String[] samplers = compiler.getType(reflection, VariableType.SAMPLER, overrides);
        String[] images = compiler.getType(reflection, VariableType.IMAGE, overrides);
        String[] ssbo = compiler.getType(reflection, VariableType.SSBO, overrides);
        String[] ubo = compiler.getType(reflection, VariableType.UBO, overrides);

        for (ReflectedVariable var : reflection) {
            if (var.type() == VariableType.ACCELERATION_STRUCTURE) {
                this.accelLocation = var.binding();
            }
        }

        this.samplers = ProgramState.getTextures(pipeline, samplers);
        this.images = ProgramState.getImages(pipeline, images);
        this.ssbo = ProgramState.getBuffers(pipeline, ssbo);
        this.ubo = ProgramState.getBuffers(pipeline, ubo);

        List<ShaderReflection.Binding> bindings = new ArrayList<>();

        for (int i = 0; i < this.samplers.length; i++) {
            if (this.samplers[i] != null) {
                Texture sampler = this.samplers[i];
                bindings.add(new ShaderReflection.Binding(sampler.getSamplerName(), i, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 0, false));
            }
        }

        for (int i = 0; i < this.images.length; i++) {
            if (this.images[i] != null) {
                Texture sampler = this.images[i].texture();
                bindings.add(new ShaderReflection.Binding(sampler.getImageName(), i, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 0, false));
            }
        }

        for (int i = 0; i < this.ssbo.length; i++) {
            if (this.ssbo[i] != null) {
                Buffer buffer = this.ssbo[i];
                bindings.add(new ShaderReflection.Binding(buffer.getLookupName(), i, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 0, false));
            }
        }

        for (int i = 0; i < this.ubo.length; i++) {
            if (this.ubo[i] != null) {
                Buffer buffer = this.ubo[i];
                bindings.add(new ShaderReflection.Binding(buffer.getLookupName(), i, VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 0, false));
            }
        }

        if (accelLocation != -1) {
            bindings.add(new ShaderReflection.Binding("", accelLocation, VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR, 0, false));
        }

        this.set = new ShaderReflection.Set(bindings);

        var ctx = Vulkanite.INSTANCE.getCtx();

        DescriptorSetLayoutBuilder builder2 = new DescriptorSetLayoutBuilder();
        for (ShaderReflection.Binding binding : set.bindings()) {
            builder2.binding(binding.binding(), binding.descriptorType(), VK_SHADER_STAGE_ALL);
        }
        VRef<VDescriptorSetLayout> layout = builder2.build(ctx);
        this.pool = VDescriptorPool.create(ctx, layout, 0);

        byte[] spirv = link.getCodeBinary();
        try {
            Files.write(PlatformHelpers.getInstance().getGameDir().resolve("test.spv"), spirv);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        ByteBuffer buf = MemoryUtil.memAlloc(spirv.length);
        buf.put(spirv);
        buf.rewind();
        VRef<VShader> shader;
        ShaderReflection reflection2 = new ShaderReflection(buf);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkShaderModuleCreateInfo createInfo = VkShaderModuleCreateInfo.calloc(stack)
                    .sType$Default()
                    .pCode(buf);
            LongBuffer pShaderModule = stack.mallocLong(1);
            _CHECK_(vkCreateShaderModule(ctx.device, createInfo, null, pShaderModule));
            shader = new VRef<>(new VShader(ctx, pShaderModule.get(0), reflection2));
        }

        MemoryUtil.memFree(buf);

        RaytracePipelineBuilder rtBuilder = new RaytracePipelineBuilder();
        rtBuilder.addLayout(layout);
        rtBuilder.addLayout(((AperturePipelineAccess) pipeline).getPipeline().getBuiltinLayout());
        rtBuilder.setRayGen(new ShaderModule(shader, "generateRays", VK_SHADER_STAGE_RAYGEN_BIT_KHR));
        rtBuilder.addHit(new ShaderModule(shader, "hitTerrain", VK_SHADER_STAGE_CLOSEST_HIT_BIT_KHR), new ShaderModule(shader, "anyHitTerrain", VK_SHADER_STAGE_ANY_HIT_BIT_KHR), null);
        rtBuilder.addMiss(new ShaderModule(shader, "miss", VK_SHADER_STAGE_MISS_BIT_KHR));
        this.rtPipeline = rtBuilder.build(ctx, 1);
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public void runPass(RenderPass renderPass) {
        throw new IllegalStateException();
    }

    public void runPass(VCmdBuff cmd, VulkanCommandBundle bundle) {
        VRef<VDescriptorSet> descriptorSet = this.pool.get().allocateSet();

        var ctx = Vulkanite.INSTANCE.getCtx();

        DescriptorUpdateBuilder updater = new DescriptorUpdateBuilder(ctx, set);
        updater.set(descriptorSet);

        for (int i = 0; i < samplers.length; i++) {
            if  (samplers[i] != null) {
                Texture sampler = samplers[i];
                updater.imageSampler(i, bundle.getImageView(sampler), bundle.getSampler());
            }
        }

        for (int i = 0; i < images.length; i++) {
            if  (images[i] != null) {
                Texture sampler = images[i].texture(); // TODO: support mipmap
                updater.imageStore(i, bundle.getImageView(sampler));
            }
        }

        for (int i = 0; i < ssbo.length; i++) {
            if  (ssbo[i] != null) {
                Buffer buffer = ssbo[i];
                updater.buffer(i, new VRef<>(((IVGBuffer) buffer).getBuffer().get()), buffer.getOffset(), buffer.getSize());
            }
        }

        for (int i = 0; i < ubo.length; i++) {
            if  (ubo[i] != null) {
                Buffer buffer = ubo[i];
                updater.uniform(i, new VRef<>(((IVGBuffer) buffer).getBuffer().get()), buffer.getOffset(), buffer.getSize());
            }
        }

        if (accelLocation != -1) {
            updater.acceleration(accelLocation, ((AperturePipelineAccess) pipeline).getPipeline().getTLAS());
        }
        updater.apply();

        cmd.bindRT(rtPipeline);
        cmd.bindDSet(descriptorSet, ((AperturePipelineAccess) pipeline).getPipeline().getBuiltinSet());
        cmd.traceRays(workGroups.x, workGroups.y, workGroups.z);

        cmd.encodeMemoryBarrier();
        descriptorSet.close();
    }

    @Override
    public void close() {
        this.pool.close();
    }

    @Override
    public void reloadTextures() {

    }

    public Texture[] getReadTextures() {
        return samplers;
    }

    public TextureView[] getReadImages() {
        return images;
    }

    public Buffer[] getSsbo() {
        return ssbo;
    }

    public Buffer[] getUbo() {
        return ubo;
    }
}
