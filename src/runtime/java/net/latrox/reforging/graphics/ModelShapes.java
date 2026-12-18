package net.latrox.reforging.graphics;

import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class ModelShapes {
    private ModelShapes() {}

    /** A local resource pack cannot redefine collision bounds or server-side hit boxes. */
    public static boolean matches(VoxelShape loaded, VoxelShape authoritative, VoxelShape current) {
        return loaded != null && authoritative != null && current != null && !loaded.isEmpty()
                && Shapes.equal(loaded, authoritative) && Shapes.equal(loaded, current);
    }
}
