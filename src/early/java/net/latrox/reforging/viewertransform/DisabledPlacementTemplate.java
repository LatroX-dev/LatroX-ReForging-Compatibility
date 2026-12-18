package net.latrox.reforging.viewertransform;
import java.util.List;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
/** Copied into the reviewed upstream class in memory; no access to private Minecraft fields. */
public final class DisabledPlacementTemplate {
    public static boolean reforging$disabledPlacement(List<?> placements){
        for(Object placement:placements) if(placement instanceof CountPlacement count){
            JsonElement encoded=CountPlacement.CODEC.codec().encodeStart(JsonOps.INSTANCE,count).result().orElse(null);
            if(encoded!=null&&encoded.isJsonObject()){
                JsonElement value=encoded.getAsJsonObject().get("count");
                if(value!=null&&value.isJsonPrimitive()&&value.getAsJsonPrimitive().isNumber()&&value.getAsDouble()==0.0)return true;
            }
        }
        return false;
    }
}
