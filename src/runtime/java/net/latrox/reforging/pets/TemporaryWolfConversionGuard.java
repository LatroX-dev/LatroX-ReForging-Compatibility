package net.latrox.reforging.pets;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Keeps Arcadia's short-lived Pack Call wolves on their original expiry path. */
@Mod("reforging_pet_conversion_guard")
public final class TemporaryWolfConversionGuard {
    private static final Map<String, String> SOURCE_HASHES = Map.of(
        "com/arcadia/pets/server/SkillHandler.class",
        "60e307eef7ec2d2c913e2c92816a33684a282dc74c3b4f1f54f49fc87e50f331",
        "com/arcadia/pets/skill/PetSkills$PackCallSkill.class",
        "5d87db4d9b0b33d5c8c95d664d9b9fdc8cd0dba2187dc3d2b22c448d2fbc669c",
        "sophisticated_wolves/event/WSEventsItem.class",
        "6f21e69a252c627ca02398b52770551f36a187969c2c298aaf06312f51b9522c",
        "sophisticated_wolves/item/ItemDogTreat.class",
        "5345804b3bef6c41f0d2565da986c11eeea5abe2813dbd8c58befd81c1f2fd04",
        "sophisticated_wolves/item/ItemPetCarrier.class",
        "88649dc2316a3c57e929856bc43c658fb1e2628a30a17f4e61faef21b4e7ca72"
    );
    private static Field temporaryEntities;

    public TemporaryWolfConversionGuard() {
        if (!ModList.get().isLoaded("arcadia_pets")
                || !ModList.get().isLoaded("sophisticated_wolves")) return;
        verifySources();
        try {
            // Arcadia exposes registration but no query for temporary entities.
            // Read its exact reviewed UUID map; never replace it, mutate it, or
            // invent persistent tags/expiry rules for ordinary tamed wolves.
            Class<?> handler = Class.forName("com.arcadia.pets.server.SkillHandler", false,
                    TemporaryWolfConversionGuard.class.getClassLoader());
            Field field = handler.getDeclaredField("TEMP_ENTITIES");
            var registration = handler.getDeclaredMethod("registerTemp", Entity.class, int.class);
            int flags = field.getModifiers();
            if (!Modifier.isStatic(flags) || !Modifier.isFinal(flags)
                    || field.getType() != Map.class
                    || !field.getGenericType().getTypeName().equals(
                            "java.util.Map<java.util.UUID, java.lang.Integer>")
                    || !Modifier.isPublic(registration.getModifiers())
                    || !Modifier.isStatic(registration.getModifiers())
                    || registration.getReturnType() != void.class
                    || !field.trySetAccessible()) {
                throw new IllegalStateException("Arcadia temporary-entity contract changed");
            }
            temporaryEntities = field;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Review Arcadia temporary-wolf compatibility", error);
        }
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false,
                TemporaryWolfConversionGuard::beforeEntityInteraction);
    }

    private static void verifySources() {
        for (var entry : SOURCE_HASHES.entrySet()) {
            try (var input = TemporaryWolfConversionGuard.class.getClassLoader()
                    .getResourceAsStream(entry.getKey())) {
                if (input == null || !entry.getValue().equals(HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(input.readAllBytes())))) {
                    throw new IllegalStateException(
                            "Review ReForging temporary-wolf compatibility after upstream change: "
                            + entry.getKey());
                }
            } catch (IOException | NoSuchAlgorithmException error) {
                throw new IllegalStateException("Cannot verify temporary-wolf compatibility", error);
            }
        }
    }

    private static boolean isTemporary(UUID entityId) {
        try {
            Object value = temporaryEntities.get(null);
            if (!(value instanceof Map<?, ?> entries)) {
                throw new IllegalStateException("Arcadia temporary-entity map is unavailable");
            }
            Object remaining = entries.get(entityId);
            if (remaining == null) return false;
            if (!(remaining instanceof Integer)) {
                throw new IllegalStateException("Arcadia temporary-entity duration changed");
            }
            // Zero/negative durations remain temporary until Arcadia removes
            // the entry. Membership, not the countdown, owns that lifecycle.
            return true;
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot read Arcadia temporary-entity status", error);
        }
    }

    private static void beforeEntityInteraction(PlayerInteractEvent.EntityInteract event) {
        if (event.isCanceled() || event.getLevel().isClientSide()
                || event.getTarget().getType() != EntityType.WOLF) return;
        String item = BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem()).toString();
        if (!item.equals("sophisticated_wolves:dog_treat")
                && !item.equals("sophisticated_wolves:pet_carrier")) return;
        boolean temporary;
        try {
            temporary = isTemporary(event.getTarget().getUUID());
        } catch (RuntimeException error) {
            // Refuse this narrowly scoped destructive interaction if the
            // reviewed query breaks; preserve the diagnostic instead of silently
            // converting an entity whose expiration can no longer be checked.
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            throw error;
        }
        if (!temporary) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        event.getEntity().sendOverlayMessage(Component.literal(
                "Summoned wolves cannot be converted or captured."));
    }
}
