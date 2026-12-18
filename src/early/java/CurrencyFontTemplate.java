import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import com.lowdragmc.lowdraglib2.client.font.LDFonts;

/** Compiled method template only; never defined as a class in the early layer. */
final class CurrencyFontTemplate {
    private static boolean reforging$coloredCurrency(Component component) {
        boolean[] found = {false};
        component.visit((style, text) -> {
            if (text.indexOf(0xE9F0) >= 0
                    && style.getFont() instanceof FontDescription.Resource resource
                    && resource.id().toString().equals("reforging:currency")) {
                found[0] = true;
            }
            return Optional.empty();
        }, Style.EMPTY);
        return found[0];
    }
    private static Font reforging$currencyFont(Component component) {
        return reforging$coloredCurrency(component) ? Minecraft.getInstance().font : LDFonts.font();
    }
}
