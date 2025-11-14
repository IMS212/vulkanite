package me.cortex.vulkanite.client.rendering;

import me.cortex.vulkanite.acceleration.SharedQuadVkIndexBuffer;
import me.cortex.vulkanite.compat.IVGImage;
import me.cortex.vulkanite.lib.base.VContext;
import me.cortex.vulkanite.lib.cmd.VCmdBuff;
import me.cortex.vulkanite.lib.memory.VAccelerationStructure;
import me.cortex.vulkanite.lib.memory.VBuffer;
import me.cortex.vulkanite.lib.other.VUtil;
import me.cortex.vulkanite.lib.other.sync.VFence;
import net.irisshaders.iris.layer.OuterWrappedRenderType;
import net.irisshaders.iris.mixin.LevelRendererAccessor;
import net.irisshaders.iris.vertices.IrisVertexFormats;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.util.Tuple;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import java.util.*;

import static org.lwjgl.util.vma.Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT;
import static org.lwjgl.vulkan.KHRAccelerationStructure.*;
import static org.lwjgl.vulkan.KHRAccelerationStructure.VK_ACCELERATION_STRUCTURE_TYPE_BOTTOM_LEVEL_KHR;
import static org.lwjgl.vulkan.KHRBufferDeviceAddress.VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT_KHR;
import static org.lwjgl.vulkan.VK10.*;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

public class EntityCapture {
    private final VertexCaptureProvider capture = new VertexCaptureProvider(new ByteBufferBuilder(0), new LinkedHashMap<>());
    private final SubmitNodeStorage storage = new SubmitNodeStorage();
    private final FeatureRenderDispatcher featureRenderDispatcher = new FeatureRenderDispatcher(
            storage, Minecraft.getInstance().getBlockRenderer(), capture, Minecraft.getInstance().getAtlasManager(),
            Minecraft.getInstance().renderBuffers().outlineBufferSource(), capture, Minecraft.getInstance().font);


    //TODO: dont pass camera position of 0,0,0 in due to loss of precision
    public List<Tuple<RenderType, MeshData>> capture(float delta, ClientLevel world) {
        LevelRendererAccessor lra = (LevelRendererAccessor) Minecraft.getInstance().levelRenderer;

        PoseStack stack = new PoseStack();

        double cameraX = Minecraft.getInstance().gameRenderer.getMainCamera().position().x;
        double cameraY = Minecraft.getInstance().gameRenderer.getMainCamera().position().y;
        double cameraZ = Minecraft.getInstance().gameRenderer.getMainCamera().position().z;

        //ImmediateState.renderWithExtendedVertexFormat = true;
        for (var entity : world.entitiesForRendering()) {
            EntityRenderState entityRenderState = Minecraft.getInstance().getEntityRenderDispatcher().extractEntity(entity, delta);
            Minecraft.getInstance().getEntityRenderDispatcher().submit(entityRenderState,
                    Minecraft.getInstance().gameRenderer.getLevelRenderState().cameraRenderState, entityRenderState.x, entityRenderState.y, entityRenderState.z, stack, storage);
        }
        //ImmediateState.renderWithExtendedVertexFormat = false;

        featureRenderDispatcher.renderAllFeatures();

        //Note the lifetime of the buffer data is till the next call of render
        var buffers = capture.end();
        storage.endFrame();

        if (buffers.isEmpty()) {
            return null;
        }
        return buffers;
    }


    private static class VertexCaptureProvider extends MultiBufferSource.BufferSource {
        private final Map<RenderType, ByteBufferBuilder> storageMap = new HashMap<>();
        private final Map<RenderType, List<BufferBuilder>> builderMap = new HashMap<>();

        protected VertexCaptureProvider(ByteBufferBuilder byteBufferBuilder, SequencedMap<RenderType, ByteBufferBuilder> sequencedMap) {
            super(byteBufferBuilder, sequencedMap);
        }

        @Override
        public VertexConsumer getBuffer(RenderType layer) {
            ByteBufferBuilder allocator = storageMap.computeIfAbsent(layer, (builder)-> {
                return new ByteBufferBuilder(420);
            });

            BufferBuilder builder = new BufferBuilder(allocator, layer.mode(), layer.format());
            builderMap.computeIfAbsent(layer, (k) -> new ArrayList<>()).add(builder);
            return builder;
        }

        public List<Tuple<RenderType, MeshData>> end() {
            List<Tuple<RenderType, MeshData>> buffers = new ArrayList<>();
            builderMap.forEach((layer,allocator)->{
                for (BufferBuilder buffer : allocator) {
                    var builtBuffer = buffer.build();
                    if (builtBuffer == null) {
                        continue;//Dont add empty buffers
                    }
                    //TODO: Doesnt support terrian vertex format yet, requires a second blas so that the instance offset can be the same
                    // as terrain instance offset
                    if (builtBuffer.drawState().format().equals(IrisVertexFormats.TERRAIN)) {
                        System.out.println("Skipping block entities (TERRAIN format)");
                        return;
                    }

                    // TODO: Support anything other than ENTITY
                    if (!builtBuffer.drawState().format().equals(IrisVertexFormats.ENTITY)) {
                        System.out.println("Skipping non-Entity format: " + builtBuffer.drawState().format().toString());
                        return;
                    }

                    //Dont support no texture things
//                    if (!(layer instanceof OuterWrappedRenderType)) {
//                        System.out.println("Skipping render layer that's not a MultiPhase, is " + layer.getClass().getName() + " instead");
//                        return;
//                    }
//
//                    var texture = ((RenderLayer.MultiPhase)layer).phases.texture;
//                    if ((texture == null) || (texture.getId().isEmpty())) {
//                        System.out.println("Skipping render layer with no texture");
//                        return;
//                    }

                    buffers.add(new Tuple<>(layer, builtBuffer));
                }
                allocator.clear();
            });
            builderMap.clear();
            return buffers;
        }
    }
}

