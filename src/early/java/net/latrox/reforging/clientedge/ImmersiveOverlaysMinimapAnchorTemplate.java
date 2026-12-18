package net.latrox.reforging.clientedge;

import com.mojang.blaze3d.platform.Window;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;

/**
 * Bytecode template whose {@link #adjustPlacement} method is copied verbatim into
 * {@code cc.cassian.immersiveoverlays.overlay.OverlayHelpers} by
 * {@link ImmersiveOverlaysMinimapAnchorProvider}. Uses zero {@code invokedynamic} sites
 * and zero direct references to Xaero classes so it stays safe even if Xaero's Minimap is
 * absent, disabled, or moved out of the top-right corner.
 */
final class ImmersiveOverlaysMinimapAnchorTemplate {
    private static volatile Object[] xaeroCache;

    private ImmersiveOverlaysMinimapAnchorTemplate() {}

    static int adjustPlacement(int defaultX, int screenWidth, int width, boolean isLeft) {
        if (isLeft || screenWidth <= 0) {
            return defaultX;
        }
        try {
            Object[] cache = xaeroCache;
            if (cache == null) {
                Object[] resolved = new Object[1];
                resolved[0] = Boolean.FALSE;
                try {
                    ClassLoader cl = Minecraft.class.getClassLoader();
                    Class<?> builtIn = Class.forName("xaero.hud.minimap.BuiltInHudModules", false, cl);
                    Field minimapField = builtIn.getField("MINIMAP");
                    Class<?> hudModule = Class.forName("xaero.hud.module.HudModule", false, cl);
                    Method getCurrentSession = hudModule.getMethod("getCurrentSession");
                    Class<?> moduleSession = Class.forName("xaero.hud.module.ModuleSession", false, cl);
                    Method isActive = moduleSession.getMethod("isActive");
                    Method getEffectiveX = moduleSession.getMethod("getEffectiveX", int.class, double.class);
                    Method getEffectiveY = moduleSession.getMethod("getEffectiveY", int.class, double.class);
                    Method getWidth = moduleSession.getMethod("getWidth", double.class);
                    Method getHeight = moduleSession.getMethod("getHeight", double.class);

                    Class<?> minimapSession = Class.forName("xaero.hud.minimap.module.MinimapSession", false, cl);
                    Method getProcessor = minimapSession.getMethod("getProcessor");
                    Class<?> processorClass = Class.forName("xaero.common.minimap.MinimapProcessor", false, cl);
                    Method isEnlargedMap = processorClass.getMethod("isEnlargedMap");
                    Method getNoMinimap = processorClass.getMethod("getNoMinimapMessageReceived");

                    Class<?> hudMod = Class.forName("xaero.common.HudMod", false, cl);
                    Field hudModInstance = hudMod.getField("INSTANCE");
                    Method getHudConfigs = hudMod.getMethod("getHudConfigs");
                    Class<?> channelClass = Class.forName("xaero.lib.common.config.channel.ConfigChannel", false, cl);
                    Method getClientConfigManager = channelClass.getMethod("getClientConfigManager");
                    Class<?> optionClass = Class.forName("xaero.lib.common.config.option.ConfigOption", false, cl);
                    Class<?> ccmClass = Class.forName("xaero.lib.client.config.ClientConfigManager", false, cl);
                    Method getEffective = ccmClass.getMethod("getEffective", optionClass);
                    Class<?> optClass = Class.forName(
                            "xaero.hud.minimap.common.config.option.MinimapProfiledConfigOptions", false, cl);
                    Field centeredEnlargedField = optClass.getField("CENTERED_ENLARGED");

                    resolved = new Object[] {
                        Boolean.TRUE,
                        minimapField,
                        getCurrentSession,
                        isActive,
                        getEffectiveX,
                        getEffectiveY,
                        getWidth,
                        getHeight,
                        getProcessor,
                        isEnlargedMap,
                        getNoMinimap,
                        hudModInstance,
                        getHudConfigs,
                        getClientConfigManager,
                        getEffective,
                        centeredEnlargedField
                    };
                } catch (Throwable ignored) {
                }
                xaeroCache = resolved;
                cache = resolved;
            }

            if (cache.length < 16 || !Boolean.TRUE.equals(cache[0])) {
                return defaultX;
            }

            Object module = ((Field) cache[1]).get(null);
            if (module == null) {
                return defaultX;
            }
            Object session = ((Method) cache[2]).invoke(module);
            if (session == null) {
                return defaultX;
            }
            if (!Boolean.TRUE.equals(((Method) cache[3]).invoke(session))) {
                return defaultX;
            }

            Object processor = ((Method) cache[8]).invoke(session);
            if (processor != null) {
                if (Boolean.TRUE.equals(((Method) cache[10]).invoke(processor))) {
                    return defaultX;
                }
                if (Boolean.TRUE.equals(((Method) cache[9]).invoke(processor))) {
                    Object hudModObj = ((Field) cache[11]).get(null);
                    if (hudModObj != null) {
                        Object configs = ((Method) cache[12]).invoke(hudModObj);
                        if (configs != null) {
                            Object ccm = ((Method) cache[13]).invoke(configs);
                            Object opt = ((Field) cache[15]).get(null);
                            if (ccm != null && opt != null
                                    && Boolean.TRUE.equals(((Method) cache[14]).invoke(ccm, opt))) {
                                // Enlarged minimap is centered on screen; keep right edge free.
                                return defaultX;
                            }
                        }
                    }
                }
            }

            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                return defaultX;
            }
            Window window = mc.getWindow();
            if (window == null) {
                return defaultX;
            }
            int screenHeight = window.getGuiScaledHeight();
            double guiScale = (double) window.getGuiScale();
            if (guiScale <= 0.0D) {
                return defaultX;
            }

            int minimapW = ((Integer) ((Method) cache[6]).invoke(session, Double.valueOf(guiScale))).intValue();
            int minimapH = ((Integer) ((Method) cache[7]).invoke(session, Double.valueOf(guiScale))).intValue();
            if (minimapW <= 0 || minimapH <= 0) {
                return defaultX;
            }

            int minimapX = ((Integer) ((Method) cache[4]).invoke(
                    session, Integer.valueOf(screenWidth), Double.valueOf(guiScale))).intValue();
            int minimapY = ((Integer) ((Method) cache[5]).invoke(
                    session, Integer.valueOf(screenHeight), Double.valueOf(guiScale))).intValue();

            // Mirror Xaero's PushboxHandler.applyScreenEdges clamp
            if (minimapX < 0) {
                minimapX = 0;
            } else if (minimapX + minimapW > screenWidth) {
                minimapX = Math.max(0, screenWidth - minimapW);
            }
            if (minimapY < 0) {
                minimapY = 0;
            } else if (minimapY + minimapH > screenHeight) {
                minimapY = Math.max(0, screenHeight - minimapH);
            }

            // Only anchor left of the minimap when the minimap occupies the upper-right area
            if (minimapX + minimapW < screenWidth - 48 || minimapY > 120 || minimapX <= 48) {
                return defaultX;
            }

            int gap = 6;
            int anchoredX = minimapX - gap - width;
            if (anchoredX > defaultX) {
                return defaultX;
            }
            return anchoredX < 4 ? 4 : anchoredX;
        } catch (Throwable ignored) {
            return defaultX;
        }
    }
}
