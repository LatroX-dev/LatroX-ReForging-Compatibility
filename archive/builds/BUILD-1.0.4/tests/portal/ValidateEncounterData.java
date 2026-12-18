package com.leclowndu93150.thaumaturge.content.eldritch.altar;

import java.nio.file.*;
import com.google.gson.*;
import com.mojang.serialization.*;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.random.WeightedList;

/** Native primitive/weighted-list codecs used by the installed cult-ritual codec.
 * Full modded registry decoding is separately checked when the TEST world loads. */
public final class ValidateEncounterData {
    public static void main(String[] args) throws Exception {
        var value=JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonObject();
        var behavior=value.getAsJsonObject("behavior");
        for(var field:new String[]{"ritualists","activation_range"})
            ExtraCodecs.POSITIVE_INT.parse(JsonOps.INSTANCE,behavior.get(field)).getOrThrow();
        for(var field:new String[]{"max_guards","reinforcements"})
            ExtraCodecs.NON_NEGATIVE_INT.parse(JsonOps.INSTANCE,behavior.get(field)).getOrThrow();
        var guards=WeightedList.nonEmptyCodec(Codec.STRING).parse(JsonOps.INSTANCE,behavior.get("guards")).getOrThrow();
        if(guards.isEmpty()) throw new AssertionError("No progression encounter guards");
        if(ExtraCodecs.POSITIVE_INT.parse(JsonOps.INSTANCE,new JsonPrimitive(0)).isSuccess()) throw new AssertionError("Native positive validator was bypassed");
        if(ExtraCodecs.NON_NEGATIVE_INT.parse(JsonOps.INSTANCE,new JsonPrimitive(-1)).isSuccess()) throw new AssertionError("Native nonnegative validator was bypassed");
        var garrison=GarrisonState.CODEC.parse(JsonOps.INSTANCE,JsonParser.parseString("{\"activated\":false,\"budget\":0,\"quelled\":false}")).getOrThrow();
        if(garrison.activated() || garrison.quelled() || garrison.budget()!=0) throw new AssertionError("Fresh QA garrison data invalid");
        System.out.println("PASS installed native integer, weighted-list and garrison codecs; full modded registry decode remains runtime QA");
    }
}
