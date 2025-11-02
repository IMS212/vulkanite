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
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import net.minecraft.client.texture.TextureManager;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.util.Pair;
import net.minecraft.world.World;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import java.util.*;

import static org.lwjgl.util.vma.Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT;
import static org.lwjgl.vulkan.KHRAccelerationStructure.*;
import static org.lwjgl.vulkan.KHRAccelerationStructure.VK_ACCELERATION_STRUCTURE_TYPE_BOTTOM_LEVEL_KHR;
import static org.lwjgl.vulkan.KHRBufferDeviceAddress.VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT_KHR;
import static org.lwjgl.vulkan.VK10.*;

public class EntityCapture {
    private final VertexCaptureProvider capture = new VertexCaptureProvider();

    //TODO: dont pass camera position of 0,0,0 in due to loss of precision
    public List<Pair<RenderLayer, BuiltBuffer>> capture(float delta, ClientWorld world) {
        LevelRendererAccessor lra = (LevelRendererAccessor) MinecraftClient.getInstance().worldRenderer;

        MatrixStack stack = new MatrixStack();

        //ImmediateState.renderWithExtendedVertexFormat = true;
        for (var entity : world.getEntities()) {
            // TODO
            //lra.invokeRenderEntity(entity, 0,0,0, delta, stack, capture);
        }
        //ImmediateState.renderWithExtendedVertexFormat = false;

        //Note the lifetime of the buffer data is till the next call of render
        var buffers = capture.end();
        if (buffers.isEmpty()) {
            return null;
        }
        return buffers;
    }


    private static class VertexCaptureProvider implements VertexConsumerProvider {
        private final Map<RenderLayer, BufferAllocator> storageMap = new HashMap<>();
        private final Map<RenderLayer, List<BufferBuilder>> builderMap = new HashMap<>();

        @Override
        public VertexConsumer getBuffer(RenderLayer layer) {
            BufferAllocator allocator = storageMap.computeIfAbsent(layer, (builder)-> {
                return new BufferAllocator(420);
            });

            BufferBuilder builder = new BufferBuilder(allocator, layer.getDrawMode(), layer.getVertexFormat());
            builderMap.computeIfAbsent(layer, (k) -> new ArrayList<>()).add(builder);
            return builder;
        }

        public List<Pair<RenderLayer, BuiltBuffer>> end() {
            List<Pair<RenderLayer, BuiltBuffer>> buffers = new ArrayList<>();
            builderMap.forEach((layer,allocator)->{
                for (BufferBuilder buffer : allocator) {
                    var builtBuffer = buffer.endNullable();
                    if (builtBuffer == null) {
                        continue;//Dont add empty buffers
                    }
                    //TODO: Doesnt support terrian vertex format yet, requires a second blas so that the instance offset can be the same
                    // as terrain instance offset
                    if (builtBuffer.getDrawParameters().format().equals(IrisVertexFormats.TERRAIN)) {
                        System.out.println("Skipping block entities (TERRAIN format)");
                        return;
                    }

                    // TODO: Support anything other than ENTITY
                    if (!builtBuffer.getDrawParameters().format().equals(IrisVertexFormats.ENTITY)) {
                        System.out.println("Skipping non-Entity format: " + builtBuffer.getDrawParameters().format().toString());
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

                    buffers.add(new Pair<>(layer, builtBuffer));
                }
                allocator.clear();
            });
            builderMap.clear();
            return buffers;
        }
    }
}

