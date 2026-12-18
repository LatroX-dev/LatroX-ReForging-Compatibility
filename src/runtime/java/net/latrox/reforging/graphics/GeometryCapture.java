package net.latrox.reforging.graphics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Vector3f;
import org.slf4j.LoggerFactory;
import java.util.concurrent.atomic.AtomicBoolean;

/** CPU-only model baking. Preserve polygon order, UVs and full-precision normals. */
public final class GeometryCapture {
    private static final AtomicBoolean REPORTED = new AtomicBoolean();
    private GeometryCapture() {}

    public static void collect(ModelPart.Cube cube, PoseStack.Pose pose, VertexConsumer destination,
                               int light, int overlay, int color) {
        if (cube.getClass() != ModelPart.Cube.class || !destination.getClass().getName().equals(
                "com.arcadia.pets.client.model.PurchasedGeometry$QuadRecorder")) {
            cube.compile(pose, destination, light, overlay, color);
            return;
        }
        var normal = new Vector3f();
        var position = new Vector3f();
        for (var face : cube.polygons) {
            pose.transformNormal(face.normal(), normal);
            for (var point : face.vertices()) {
                pose.pose().transformPosition(point.worldX(), point.worldY(), point.worldZ(), position);
                destination.addVertex(position.x, position.y, position.z, color, point.u(), point.v(),
                        overlay, light, normal.x, normal.y, normal.z);
            }
        }
        if (REPORTED.compareAndSet(false, true)) {
            LoggerFactory.getLogger("ReForgingGeometry").info(
                    "[REFORGING] Captured Arcadia Pets model polygons with full-precision normals");
        }
    }
}
