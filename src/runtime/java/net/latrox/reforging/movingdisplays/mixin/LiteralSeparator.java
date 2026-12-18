package net.latrox.reforging.movingdisplays.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The checked upstream sanitizer uses ':' as a literal and '_' as replacement.
 * Keep its own ROOT lowercasing and property serialization in place. */
@Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.common.subtypes.PropertyBasedSubtypeInterpreter")
public class LiteralSeparator {
    @Redirect(method = "sanitize(Ljava/lang/String;)Ljava/lang/String;", require = 1, allow = 1,
            at = @At(value = "INVOKE", target = "Ljava/lang/String;replaceAll(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"))
    private String reforging$literal(String value, String pattern, String replacement) {
        if (":".equals(pattern) && "_".equals(replacement)) return value.replace(':', '_');
        return value.replaceAll(pattern, replacement);
    }
}
