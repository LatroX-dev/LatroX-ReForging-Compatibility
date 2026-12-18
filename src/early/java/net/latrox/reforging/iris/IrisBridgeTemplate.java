package net.latrox.reforging.iris;

import java.util.Map;
import java.util.Set;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.irisshaders.iris.pipeline.IrisPipelines;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.irisshaders.iris.vertices.IrisVertexFormats;

/** Compiled only as a method template. Never loaded by the early module. */
public final class IrisBridgeTemplate {
    public static void reforging$bindKnown(RenderPipeline pipeline, Map<?,?> main, Map<?,?> shadow) {
        if (main.containsKey(pipeline) && shadow.containsKey(pipeline)) return;
        String id = pipeline.getLocation().toString();
        ShaderKey program;
        ShaderKey shadowProgram;
        if (id.equals("amendments:pipeline/entity_lit")) {
            // Amendments 3.0.0: opaque, fullbright entity cutout with alpha 0.1.
            // Reject changed semantics instead of guessing a shader for the same ID.
            if (pipeline.getVertexFormat() != DefaultVertexFormat.ENTITY && pipeline.getVertexFormat() != IrisVertexFormats.ENTITY) return;
            if (pipeline.getVertexFormatMode() != VertexFormat.Mode.QUADS
                    || !pipeline.getVertexShader().toString().equals("minecraft:core/entity")
                    || !pipeline.getFragmentShader().toString().equals("minecraft:core/entity")
                    || !pipeline.getShaderDefines().values().equals(Map.of("ALPHA_CUTOUT", "0.1"))
                    || !pipeline.getShaderDefines().flags().equals(Set.of("EMISSIVE", "NO_CARDINAL_LIGHTING", "NO_OVERLAY"))
                    || !pipeline.getColorTargetState().equals(ColorTargetState.DEFAULT)
                    || !pipeline.getDepthStencilState().equals(DepthStencilState.DEFAULT)
                    || pipeline.isCull() || pipeline.getStencilTest().isPresent()) return;
            // This key retains fullbright lighting and the 0.1 alpha threshold.
            // Its name does not alter the source pipeline's opaque blend/depth state.
            program = ShaderKey.ENTITIES_EYES_TRANS;
            shadowProgram = ShaderKey.SHADOW_ENTITIES_CUTOUT;
        } else if (id.equals("alexsmobs:pipeline/ghost_pickaxe")) {
            if (pipeline.getVertexFormat() != DefaultVertexFormat.ENTITY && pipeline.getVertexFormat() != IrisVertexFormats.ENTITY) return;
            program = ShaderKey.ENTITIES_TRANSLUCENT;
            shadowProgram = ShaderKey.SHADOW_ENTITIES_CUTOUT;
        } else if (id.equals("alexsmobs:pipeline/underminer") || id.equals("geckolib:pipeline/emissive")) {
            if (pipeline.getVertexFormat() != DefaultVertexFormat.ENTITY && pipeline.getVertexFormat() != IrisVertexFormats.ENTITY) return;
            program = id.equals("alexsmobs:pipeline/underminer") ? ShaderKey.ENTITIES_EYES_TRANS : ShaderKey.ENTITIES_EYES;
            shadowProgram = ShaderKey.SHADOW_ENTITIES_CUTOUT;
        } else if (id.equals("thaumaturge:pipeline/fx_translucent") || id.equals("thaumaturge:pipeline/fx_additive") || id.equals("thaumaturge:pipeline/fx_additive_alpha_test") || id.equals("thaumaturge:pipeline/fx_additive_no_depth") || id.equals("thaumaturge:pipeline/fx_translucent_no_depth")) {
            if (pipeline.getVertexFormat() != DefaultVertexFormat.PARTICLE) return;
            program = ShaderKey.PARTICLES_TRANS;
            shadowProgram = ShaderKey.SHADOW_PARTICLES;
        } else return;
        // Use the reviewed keys for this hash-locked Iris build. Its API heuristic
        // can choose SPS (a different vertex format) for unextended emissive entities.
        // The original blend/depth/cull state stays on the original pipeline.
        if (!main.containsKey(pipeline)) IrisPipelines.assignPipeline(pipeline, program);
        if (!shadow.containsKey(pipeline)) IrisPipelines.assignPipelineShadow(pipeline, shadowProgram);
    }
}
