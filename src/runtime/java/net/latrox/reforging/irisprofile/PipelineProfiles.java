package net.latrox.reforging.irisprofile;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.irisshaders.iris.shaderpack.loading.ProgramId;
import net.minecraft.resources.Identifier;
import org.slf4j.LoggerFactory;

/**
 * Explicit client registrations for observed shader programs, including shadow passes.
 * Keep the original selector for unknown locations or any change to the requested program,
 * vertex format identity or ALPHA_CUTOUT definition. The public Iris API still binds the key.
 */
public final class PipelineProfiles {
    private PipelineProfiles() {}

    private record Request(Identifier location, ProgramId program) {}
    private record Profile(VertexFormat format, String alpha, ShaderKey key) {}
    private static final Map<Request, Profile> INDEX = build();
    private static final Set<Request> PENDING = new HashSet<>(INDEX.keySet());

    public static ShaderKey resolve(RenderPipeline pipeline, ProgramId program) {
        if (pipeline == null || program == null) return null;
        Request request = new Request(pipeline.getLocation(), program);
        Profile binding = INDEX.get(request);
        if (binding == null || binding.key().getProgram() != program
                || binding.format() != pipeline.getVertexFormat()
                || !Objects.equals(binding.alpha(), pipeline.getShaderDefines().values().get("ALPHA_CUTOUT"))) {
            return null;
        }
        synchronized (PENDING) {
            if (PENDING.remove(request) && PENDING.isEmpty()) {
                LoggerFactory.getLogger("ReForgingIrisBridge").info(
                        "[REFORGING] Matched all {} reviewed Iris pipeline registrations", INDEX.size());
            }
        }
        return binding.key();
    }

    private static void bind(Map<Request, Profile> index, ProgramId program, VertexFormat format, String alpha,
                             ShaderKey key, String... locations) {
        Profile binding = new Profile(format, alpha, key);
        for (String location : locations) {
            Request request = new Request(Identifier.parse(location), program);
            if (index.putIfAbsent(request, binding) != null) {
                throw new IllegalStateException("Duplicate Iris pipeline " + request);
            }
        }
    }

    private static Map<Request, Profile> build() {
        Map<Request, Profile> index = new HashMap<>();
        bind(index, ProgramId.ArmorGlint, DefaultVertexFormat.POSITION_TEX, null, ShaderKey.GLINT,
                "spell_engine:pipeline/item_glow_glint");
        bind(index, ProgramId.Basic, DefaultVertexFormat.POSITION, null, ShaderKey.BASIC,
                "hextale:pipeline/void_sky_over_pack");
        bind(index, ProgramId.Basic, DefaultVertexFormat.POSITION_COLOR, null, ShaderKey.BASIC_COLOR,
                "hextale:pipeline/hex_glow",
                "minecraft:position_color",
                "sophisticatedcore:pipeline/outline_quads",
                "supermartijn642corelib:quads",
                "supermartijn642corelib:quads_no_depth",
                "thaumaturge:pipeline/sparkle",
                "thaumaturge:pipeline/sparkle_culled");
        bind(index, ProgramId.BeaconBeam, DefaultVertexFormat.BLOCK, null, ShaderKey.BEACON,
                "spell_engine:pipeline/beacon_beam_additive",
                "spell_engine:pipeline/beacon_beam_opaque_no_cull",
                "spell_engine:pipeline/beacon_beam_translucent_no_cull");
        bind(index, ProgramId.Entities, DefaultVertexFormat.ENTITY, null, ShaderKey.ENTITIES_ALPHA,
                "hextale:pipeline/the_void",
                "hextale:pipeline/vault_space");
        bind(index, ProgramId.Entities, DefaultVertexFormat.ENTITY, "0.1", ShaderKey.ENTITIES_CUTOUT,
                "neoforge:pipeline/entity_smooth_cutout_cull",
                "terrariums:pipeline/entity_cutout_cull");
        bind(index, ProgramId.EntitiesTrans, DefaultVertexFormat.ENTITY, null, ShaderKey.ENTITIES_TRANSLUCENT,
                "hextale:pipeline/the_void_halo",
                "thaumaturge:pipeline/entity_additive_emissive",
                "thaumaturge:pipeline/entity_translucent_no_depth");
        bind(index, ProgramId.EntitiesTrans, DefaultVertexFormat.ENTITY, "0.1", ShaderKey.ENTITIES_TRANSLUCENT,
                "neoforge:pipeline/entity_translucent_cull",
                "neoforge:pipeline/entity_unlit_translucent",
                "spell_engine:pipeline/armor_cutout_no_cull_translucent",
                "spell_engine:pipeline/entity_translucent_depth_write",
                "terrariums:pipeline/miniature_precipitation",
                "terrariums:pipeline/miniature_water",
                "thaumaturge:pipeline/entity_cutout_flat",
                "thaumaturge:pipeline/entity_translucent_flat",
                "thaumaturge:pipeline/entity_translucent_test_only");
        bind(index, ProgramId.Line, DefaultVertexFormat.POSITION_COLOR, null, ShaderKey.LINES,
                "minecraft:pipeline/debug_lines");
        bind(index, ProgramId.Line, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, null, ShaderKey.LINES,
                "supermartijn642corelib:lines",
                "supermartijn642corelib:lines_no_depth");
        bind(index, ProgramId.ParticlesTrans, DefaultVertexFormat.PARTICLE, null, ShaderKey.PARTICLES_TRANS,
                "subtle_effects:pipeline/alpha_blend",
                "subtle_effects:pipeline/entity_particle_translucent",
                "thaumaturge:pipeline/fx_additive",
                "thaumaturge:pipeline/fx_additive_no_depth",
                "thaumaturge:pipeline/fx_translucent",
                "thaumaturge:pipeline/fx_translucent_no_depth");
        bind(index, ProgramId.ParticlesTrans, DefaultVertexFormat.PARTICLE, "0.003921569", ShaderKey.PARTICLES_TRANS,
                "thaumaturge:pipeline/fx_additive_alpha_test");
        bind(index, ProgramId.ShadowEntities, DefaultVertexFormat.ENTITY, null, ShaderKey.SHADOW_ENTITIES_CUTOUT,
                "hextale:pipeline/hex_glow_textured",
                "hextale:pipeline/the_void",
                "hextale:pipeline/the_void_halo",
                "hextale:pipeline/vault_space");
        bind(index, ProgramId.ShadowEntities, DefaultVertexFormat.ENTITY, "0.1", ShaderKey.SHADOW_ENTITIES_CUTOUT,
                "terrariums:pipeline/entity_cutout_cull");
        bind(index, ProgramId.ShadowLightning, DefaultVertexFormat.POSITION, null, ShaderKey.SHADOW_LIGHTNING,
                "hextale:pipeline/void_sky_over_pack");
        bind(index, ProgramId.ShadowLightning, DefaultVertexFormat.POSITION_COLOR, null, ShaderKey.SHADOW_LIGHTNING,
                "hextale:pipeline/hex_glow");
        bind(index, ProgramId.ShadowWater, DefaultVertexFormat.ENTITY, "0.1", ShaderKey.SHADOW_TRANSLUCENT,
                "terrariums:pipeline/miniature_precipitation",
                "terrariums:pipeline/miniature_water");
        bind(index, ProgramId.SkyBasic, DefaultVertexFormat.POSITION, null, ShaderKey.SKY_BASIC,
                "minecraft:pipeline/skyaesthetics_sky_disc_blend");
        bind(index, ProgramId.SkyBasic, DefaultVertexFormat.POSITION_COLOR, null, ShaderKey.SKY_BASIC_COLOR,
                "minecraft:pipeline/skyaesthetics_colored_stars");
        bind(index, ProgramId.SkyTextured, DefaultVertexFormat.POSITION_TEX, null, ShaderKey.SKY_TEXTURED,
                "minecraft:pipeline/skyaesthetics_celestial",
                "minecraft:pipeline/skyaesthetics_celestial_blend",
                "sky_aesthetics:pipeline/skybox_add",
                "sky_aesthetics:pipeline/skybox_alpha",
                "sky_aesthetics:pipeline/skybox_multiply",
                "sky_aesthetics:pipeline/skybox_opaque",
                "sky_aesthetics:pipeline/skybox_screen");
        bind(index, ProgramId.SkyTextured, DefaultVertexFormat.POSITION_TEX_COLOR, null, ShaderKey.SKY_TEXTURED_COLOR,
                "particular:pipeline/rainbow",
                "particular:pipeline/rainbow_shader");
        bind(index, ProgramId.SpiderEyes, DefaultVertexFormat.ENTITY, null, ShaderKey.SPS,
                "hextale:pipeline/hex_glow_textured");
        bind(index, ProgramId.SpiderEyes, DefaultVertexFormat.ENTITY, "0.1", ShaderKey.ENTITIES_EYES_TRANS,
                "archers:pipeline/spirit",
                "armor_model_api:pipeline/radiant_burn",
                "armor_model_api:pipeline/radiant_fill",
                "spell_engine:pipeline/entity_emissive_depth_write",
                "spell_engine:pipeline/item_glow");
        bind(index, ProgramId.SpiderEyes, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL, null, ShaderKey.SPS,
                "nautec:pipeline/crystal_core",
                "nautec:pipeline/crystal_shell");
        bind(index, ProgramId.Textured, DefaultVertexFormat.POSITION_TEX_COLOR, null, ShaderKey.TEXTURED_COLOR,
                "thaumaturge:pipeline/arc",
                "thaumaturge:pipeline/architect_overlay",
                "thaumaturge:pipeline/beam",
                "thaumaturge:pipeline/bolt",
                "thaumaturge:pipeline/dioptra",
                "thaumaturge:pipeline/essentia_stream",
                "thaumaturge:pipeline/gui_textured_additive",
                "thaumaturge:pipeline/seal_marker",
                "thaumaturge:pipeline/seal_marker_see_through",
                "thaumaturge:pipeline/void_stream_add",
                "thaumaturge:pipeline/void_stream_tr",
                "thaumaturge:pipeline/ward_runes");
        return Map.copyOf(index);
    }
}
