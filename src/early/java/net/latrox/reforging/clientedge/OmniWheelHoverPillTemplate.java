package net.latrox.reforging.clientedge;

import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;

/**
 * Bytecode template whose {@link #renderHoverPill} method is copied verbatim into
 * {@code de.artemis.omniwheel.client.overlay.OmniWheelOverlay} by
 * {@link OmniWheelHoverPillProvider}. Uses explicit {@link StringBuilder} operations so no
 * {@code invokedynamic} bootstrap entries are emitted into the copied method.
 */
final class OmniWheelHoverPillTemplate {
    private OmniWheelHoverPillTemplate() {}

    static void renderHoverPill(
            GuiGraphicsExtractor graphics,
            Minecraft mc,
            int uiWidth,
            int uiHeight,
            String label,
            String description,
            String glyph,
            Object action) {
        if (graphics == null || mc == null || mc.font == null) {
            return;
        }
        String rawDesc = description == null ? "" : description.trim();
        String rawLabel = label == null ? "" : label.trim();
        String modTag = "";
        String detail = rawDesc;
        boolean isSubmenu = false;

        if (rawDesc.startsWith("[")) {
            int close = rawDesc.indexOf(']');
            if (close > 1 && close < 42) {
                modTag = rawDesc.substring(1, close).trim();
                detail = rawDesc.substring(close + 1).trim();
                if ("Submenu".equalsIgnoreCase(modTag)) {
                    isSubmenu = true;
                }
            }
        }

        if (modTag.isEmpty()) {
            String actionName = action == null ? "" : action.getClass().getSimpleName();
            if ("OpenWheelAction".equals(actionName)) {
                modTag = "Submenu";
                isSubmenu = true;
            } else if ("CommandAction".equals(actionName)) {
                modTag = "Command";
            } else {
                String candidateModId = "";
                if ("KeybindAction".equals(actionName) && action != null) {
                    String s = action.toString();
                    int eq = s.indexOf('=');
                    int end = s.lastIndexOf(']');
                    if (eq > 0 && end > eq + 1) {
                        String keyId = s.substring(eq + 1, end).trim();
                        if (keyId.startsWith("key.")) {
                            int dot = keyId.indexOf('.', 4);
                            if (dot > 4) {
                                candidateModId = keyId.substring(4, dot);
                            }
                        } else if (keyId.startsWith("keybind.")) {
                            int dot = keyId.indexOf('.', 8);
                            if (dot > 8) {
                                candidateModId = keyId.substring(8, dot);
                            }
                        } else if (keyId.startsWith("gui.xaero_")) {
                            boolean isMinimap = keyId.contains("minimap")
                                    || keyId.contains("waypoint")
                                    || keyId.contains("radar")
                                    || keyId.contains("entity")
                                    || keyId.contains("enlarge")
                                    || keyId.contains("zoom")
                                    || keyId.contains("toggle_map");
                            candidateModId = isMinimap ? "xaerominimap" : "xaeroworldmap";
                        } else {
                            int dot = keyId.indexOf('.');
                            if (dot > 0) {
                                candidateModId = keyId.substring(0, dot);
                            }
                        }
                    }
                }
                if ((candidateModId.isEmpty() || "minecraft".equals(candidateModId))
                        && glyph != null && !glyph.isEmpty()) {
                    int colon = glyph.indexOf(':');
                    if (colon > 0) {
                        String ns = glyph.substring(0, colon).trim();
                        if (!ns.isEmpty() && !"minecraft".equals(ns)) {
                            candidateModId = ns;
                        }
                    }
                }
                if (!candidateModId.isEmpty()) {
                    if ("minecraft".equals(candidateModId)) {
                        modTag = "Minecraft";
                    } else {
                        try {
                            ModList list = ModList.get();
                            if (list != null) {
                                Optional<? extends ModContainer> container = list.getModContainerById(candidateModId);
                                if (container.isPresent()) {
                                    String display = container.get().getModInfo().getDisplayName();
                                    if (display != null && !display.trim().isEmpty()) {
                                        modTag = display.trim();
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                        if (modTag.isEmpty()) {
                            StringBuilder sb = new StringBuilder(candidateModId.length());
                            boolean upper = true;
                            for (int i = 0; i < candidateModId.length(); i++) {
                                char c = candidateModId.charAt(i);
                                if (c == '_' || c == '-') {
                                    sb.append(' ');
                                    upper = true;
                                } else {
                                    sb.append(upper ? Character.toUpperCase(c) : c);
                                    upper = false;
                                }
                            }
                            modTag = sb.toString().trim();
                        }
                    }
                }
            }
        }

        if (detail.isEmpty()) {
            detail = rawLabel;
        }
        if (modTag.isEmpty() && detail.isEmpty()) {
            return;
        }

        Font font = mc.font;
        String sep = " | ";
        int padX = 8;
        int maxPillW = Math.min(uiWidth - 16, 360);
        if (maxPillW < 72) {
            return;
        }
        int maxContentW = maxPillW - padX * 2;
        int modW = modTag.isEmpty() ? 0 : font.width(modTag);
        if (modW > maxContentW / 2 && !detail.isEmpty()) {
            String trimmedMod = font.plainSubstrByWidth(modTag, Math.max(24, maxContentW / 2 - 8));
            StringBuilder sb = new StringBuilder(trimmedMod.length() + 3);
            sb.append(trimmedMod).append("...");
            modTag = sb.toString();
            modW = font.width(modTag);
        }

        int sepW = (!modTag.isEmpty() && !detail.isEmpty()) ? font.width(sep) : 0;
        int availDetailW = maxContentW - modW - sepW;
        if (!detail.isEmpty() && availDetailW < 24) {
            detail = "";
            sepW = 0;
        } else if (!detail.isEmpty() && font.width(detail) > availDetailW) {
            int ellipsisW = font.width("...");
            String trimmed = font.plainSubstrByWidth(detail, Math.max(8, availDetailW - ellipsisW));
            StringBuilder sb = new StringBuilder(trimmed.length() + 3);
            sb.append(trimmed).append("...");
            detail = sb.toString();
        }

        int detailW = detail.isEmpty() ? 0 : font.width(detail);
        int contentW = modW + sepW + detailW;
        int pillW = contentW + padX * 2;
        int pillH = 18;
        int pillX = (uiWidth - pillW) / 2;
        int pillY = (uiHeight / 2) + 127;
        if (pillY + pillH > uiHeight - 6) {
            pillY = Math.max(6, uiHeight - pillH - 6);
        }

        int shadowColor = 0x7A040810;
        int bgColor = 0xEA0B1220;
        int borderColor = isSubmenu ? 0xE038E8FF : 0xCC2BB8DC;
        int topSheenColor = isSubmenu ? 0x3A5EEAD4 : 0x2E38E8FF;
        int modColor = isSubmenu ? 0xFF5EEAD4 : 0xFF38E8FF;
        int sepColor = 0xFF5A7390;
        int detailColor = 0xFFF2F6FC;

        // Outer subtle shadow
        graphics.fill(pillX - 1, pillY - 1, pillX + pillW + 1, pillY + pillH + 1, shadowColor);
        // Dark obsidian glass body
        graphics.fill(pillX, pillY, pillX + pillW, pillY + pillH, bgColor);
        // 1px ReForging cyan border (top, bottom, left, right)
        graphics.fill(pillX, pillY, pillX + pillW, pillY + 1, borderColor);
        graphics.fill(pillX, pillY + pillH - 1, pillX + pillW, pillY + pillH, borderColor);
        graphics.fill(pillX, pillY + 1, pillX + 1, pillY + pillH - 1, borderColor);
        graphics.fill(pillX + pillW - 1, pillY + 1, pillX + pillW, pillY + pillH - 1, borderColor);
        // Subtle top interior sheen
        graphics.fill(pillX + 1, pillY + 1, pillX + pillW - 1, pillY + 2, topSheenColor);

        int cursorX = pillX + padX;
        int textY = pillY + 5;
        if (!modTag.isEmpty()) {
            graphics.text(font, modTag, cursorX, textY, modColor, true);
            cursorX += modW;
        }
        if (sepW > 0) {
            graphics.text(font, sep, cursorX, textY, sepColor, true);
            cursorX += sepW;
        }
        if (!detail.isEmpty()) {
            graphics.text(font, detail, cursorX, textY, detailColor, true);
        }
    }
}
