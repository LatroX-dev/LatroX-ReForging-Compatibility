package net.mehvahdjukaar.amendments;
import net.minecraft.resources.Identifier;
/** Test-only namespace helper; avoids booting Amendments registries. */
public final class Amendments { public static Identifier res(String path){ return Identifier.fromNamespaceAndPath("amendments",path); } }
