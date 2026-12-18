import net.latrox.reforging.clientedge.ImmersiveOverlaysMinimapAnchorProvider;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Offline JDK 25 bytecode + behavioral + real-Xaero-API verification for
 * {@link ImmersiveOverlaysMinimapAnchorProvider} and its injected template on the real
 * {@code cc.cassian.immersiveoverlays.overlay.OverlayHelpers.class}.
 */
public final class OverlayMinimapAnchorOfflineTest implements Opcodes {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("FAIL: " + msg);
        }
        passed++;
    }

    public static void main(String[] args) throws Exception {
        Path overlayJar = Path.of(args[0]).toAbsolutePath();
        boolean verifyRealXaero = args.length > 1 && "verify-xaero-api".equals(args[1]);

        // 1. Read REAL OverlayHelpers.class from immersiveoverlays JAR and transform via provider
        byte[] rawOverlayBytes;
        try (ZipFile zf = new ZipFile(overlayJar.toFile())) {
            ZipEntry entry = zf.getEntry("cc/cassian/immersiveoverlays/overlay/OverlayHelpers.class");
            check(entry != null, "OverlayHelpers.class must exist in immersiveoverlays JAR");
            try (InputStream in = zf.getInputStream(entry)) {
                rawOverlayBytes = in.readAllBytes();
            }
        }

        ClassNode node = new ClassNode();
        new ClassReader(rawOverlayBytes).accept(node, 0);
        boolean changed = ImmersiveOverlaysMinimapAnchorProvider.rewrite(node);
        check(changed, "First rewrite(OverlayHelpers) must return true");

        // Idempotency check
        boolean changedAgain = ImmersiveOverlaysMinimapAnchorProvider.rewrite(node);
        check(!changedAgain, "Second rewrite(OverlayHelpers) must be idempotent and return false");

        // Verify zero references to template owner remain
        for (MethodNode m : node.methods) {
            for (var insn : m.instructions) {
                if (insn instanceof MethodInsnNode mi) {
                    check(!ImmersiveOverlaysMinimapAnchorProvider.TEMPLATE_OWNER.equals(mi.owner),
                            "No template method calls may remain in " + m.name);
                }
            }
        }

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        node.accept(cw);
        byte[] transformedBytes = cw.toByteArray();
        check(transformedBytes.length > rawOverlayBytes.length, "Transformed bytecode must include injected helper");

        // 2. Load transformed OverlayHelpers in isolated ClassLoader WITH synthetic Minecraft/Window/Xaero stubs
        Map<String, byte[]> stubWithXaero = buildStubClasses(true);
        stubWithXaero.put("cc.cassian.immersiveoverlays.overlay.OverlayHelpers", transformedBytes);
        IsolatedLoader loaderWithXaero = new IsolatedLoader(stubWithXaero);

        Class<?> oh = loaderWithXaero.loadClass("cc.cassian.immersiveoverlays.overlay.OverlayHelpers");
        Method getPlacement = oh.getMethod("getPlacement", int.class, int.class, boolean.class);
        Class<?> state = loaderWithXaero.loadClass("teststub.MockState");

        // Case A: isLeft=true -> always 9 regardless of Xaero state
        setMock(state, 360, 3, true, false, false, false, 568, 0, 72, 72);
        check((int) getPlacement.invoke(null, 640, 50, true) == 9,
                "isLeft=true must remain 9");

        // Case B: Default top-right minimap (640x360, minimapX=568, minimapY=0, minimapW=72, width=50)
        // Expected: 568 - 6 - 50 = 512 (right edge 562 -> exact 6px gap before minimap at 568!)
        check((int) getPlacement.invoke(null, 640, 50, false) == 512,
                "Default top-right minimap must place 50px badge at x=512 (got " + getPlacement.invoke(null, 640, 50, false) + ")");

        // Case C: Larger minimap (minimapW=120, minimapX=520, width=80) -> 520 - 6 - 80 = 434
        setMock(state, 360, 3, true, false, false, false, 520, 0, 120, 120);
        check((int) getPlacement.invoke(null, 640, 80, false) == 434,
                "Larger minimap must shift dynamically to x=434");

        // Case D: Enlarged non-centered minimap (minimapW=180, minimapX=460, width=60) -> 460 - 6 - 60 = 394
        setMock(state, 360, 3, true, true, false, false, 460, 0, 180, 180);
        check((int) getPlacement.invoke(null, 640, 60, false) == 394,
                "Enlarged top-right minimap must shift dynamically to x=394");

        // Case E: Enlarged CENTERED minimap -> fallback to default right edge (640 - 2 - 60 = 578)
        setMock(state, 360, 3, true, true, true, false, 230, 90, 180, 180);
        check((int) getPlacement.invoke(null, 640, 60, false) == 578,
                "Centered enlarged minimap must fall back to defaultX=578");

        // Case F: Minimap disabled (isActive=false) -> fallback to defaultX (640 - 2 - 50 = 588)
        setMock(state, 360, 3, false, false, false, false, 568, 0, 72, 72);
        check((int) getPlacement.invoke(null, 640, 50, false) == 588,
                "Hidden minimap must fall back to defaultX=588");

        // Case G: Server no-minimap message -> fallback to defaultX (588)
        setMock(state, 360, 3, true, false, false, true, 568, 0, 72, 72);
        check((int) getPlacement.invoke(null, 640, 50, false) == 588,
                "Server no-minimap message must fall back to defaultX=588");

        // Case H: Minimap moved to top-left (minimapX=0, minimapY=0) -> fallback to defaultX (588)
        setMock(state, 360, 3, true, false, false, false, 0, 0, 72, 72);
        check((int) getPlacement.invoke(null, 640, 50, false) == 588,
                "Top-left minimap must fall back to defaultX=588");

        // Case I: Minimap moved to bottom-right (minimapX=568, minimapY=280) -> fallback to defaultX (588)
        setMock(state, 360, 3, true, false, false, false, 568, 280, 72, 72);
        check((int) getPlacement.invoke(null, 640, 50, false) == 588,
                "Bottom-right minimap must fall back to defaultX=588");

        // Case J: Very narrow screen clamping (screenWidth=160, minimapX=88, minimapW=72, width=120) -> clamped to 4
        setMock(state, 360, 3, true, false, false, false, 88, 0, 72, 72);
        check((int) getPlacement.invoke(null, 160, 120, false) == 4,
                "Narrow screen must clamp safely to x=4");

        // 3. Load transformed OverlayHelpers in isolated ClassLoader WITHOUT Xaero classes -> graceful fallback!
        Map<String, byte[]> stubNoXaero = buildStubClasses(false);
        stubNoXaero.put("cc.cassian.immersiveoverlays.overlay.OverlayHelpers", transformedBytes);
        IsolatedLoader loaderNoXaero = new IsolatedLoader(stubNoXaero);
        Class<?> ohNoXaero = loaderNoXaero.loadClass("cc.cassian.immersiveoverlays.overlay.OverlayHelpers");
        Method gpNoXaero = ohNoXaero.getMethod("getPlacement", int.class, int.class, boolean.class);
        check((int) gpNoXaero.invoke(null, 640, 50, false) == 588,
                "Without Xaero installed, right placement must fall back cleanly to 588");
        check((int) gpNoXaero.invoke(null, 640, 50, true) == 9,
                "Without Xaero installed, left placement must remain 9");

        // 4. Verify ALL 16 reflected Xaero signatures exist on real XaeroMinimap + XaeroLib JARs
        if (verifyRealXaero) {
            ClassLoader cl = OverlayMinimapAnchorOfflineTest.class.getClassLoader();
            Class<?> builtIn = Class.forName("xaero.hud.minimap.BuiltInHudModules", false, cl);
            check(builtIn.getField("MINIMAP") != null, "Real BuiltInHudModules.MINIMAP exists");
            Class<?> hudModule = Class.forName("xaero.hud.module.HudModule", false, cl);
            check(hudModule.getMethod("getCurrentSession") != null, "Real HudModule.getCurrentSession() exists");
            Class<?> moduleSession = Class.forName("xaero.hud.module.ModuleSession", false, cl);
            check(moduleSession.getMethod("isActive").getReturnType() == boolean.class, "Real ModuleSession.isActive() -> boolean");
            check(moduleSession.getMethod("getEffectiveX", int.class, double.class).getReturnType() == int.class, "Real ModuleSession.getEffectiveX(int, double) -> int");
            check(moduleSession.getMethod("getEffectiveY", int.class, double.class).getReturnType() == int.class, "Real ModuleSession.getEffectiveY(int, double) -> int");
            check(moduleSession.getMethod("getWidth", double.class).getReturnType() == int.class, "Real ModuleSession.getWidth(double) -> int");
            check(moduleSession.getMethod("getHeight", double.class).getReturnType() == int.class, "Real ModuleSession.getHeight(double) -> int");
            Class<?> minimapSession = Class.forName("xaero.hud.minimap.module.MinimapSession", false, cl);
            check(minimapSession.getMethod("getProcessor") != null, "Real MinimapSession.getProcessor() exists");
            Class<?> processor = Class.forName("xaero.common.minimap.MinimapProcessor", false, cl);
            check(processor.getMethod("isEnlargedMap").getReturnType() == boolean.class, "Real MinimapProcessor.isEnlargedMap() -> boolean");
            check(processor.getMethod("getNoMinimapMessageReceived").getReturnType() == boolean.class, "Real MinimapProcessor.getNoMinimapMessageReceived() -> boolean");
            Class<?> hudMod = Class.forName("xaero.common.HudMod", false, cl);
            check(hudMod.getField("INSTANCE") != null, "Real HudMod.INSTANCE exists");
            check(hudMod.getMethod("getHudConfigs") != null, "Real HudMod.getHudConfigs() exists");
            Class<?> channel = Class.forName("xaero.lib.common.config.channel.ConfigChannel", false, cl);
            check(channel.getMethod("getClientConfigManager") != null, "Real ConfigChannel.getClientConfigManager() exists");
            Class<?> option = Class.forName("xaero.lib.common.config.option.ConfigOption", false, cl);
            Class<?> ccm = Class.forName("xaero.lib.client.config.ClientConfigManager", false, cl);
            check(ccm.getMethod("getEffective", option) != null, "Real ClientConfigManager.getEffective(ConfigOption) exists");
            Class<?> opts = Class.forName("xaero.hud.minimap.common.config.option.MinimapProfiledConfigOptions", false, cl);
            check(opts.getField("CENTERED_ENLARGED") != null, "Real MinimapProfiledConfigOptions.CENTERED_ENLARGED exists");
        }

        System.out.println("OverlayMinimapAnchorOfflineTest: " + passed + "/" + passed + " PASS");
    }

    private static void setMock(
            Class<?> state, int screenH, int guiScale,
            boolean active, boolean enlarged, boolean centeredEnlarged, boolean noMinimap,
            int effX, int effY, int w, int h) throws Exception {
        state.getField("screenHeight").setInt(null, screenH);
        state.getField("guiScale").setInt(null, guiScale);
        state.getField("active").setBoolean(null, active);
        state.getField("enlarged").setBoolean(null, enlarged);
        state.getField("centeredEnlarged").setBoolean(null, centeredEnlarged);
        state.getField("noMinimap").setBoolean(null, noMinimap);
        state.getField("effX").setInt(null, effX);
        state.getField("effY").setInt(null, effY);
        state.getField("width").setInt(null, w);
        state.getField("height").setInt(null, h);
    }

    private static Map<String, byte[]> buildStubClasses(boolean includeXaero) {
        Map<String, byte[]> map = new HashMap<>();

        // teststub.MockState
        ClassWriter st = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        st.visit(V25, ACC_PUBLIC, "teststub/MockState", null, "java/lang/Object", null);
        for (String intF : new String[]{"screenHeight", "guiScale", "effX", "effY", "width", "height"}) {
            st.visitField(ACC_PUBLIC | ACC_STATIC, intF, "I", null, null).visitEnd();
        }
        for (String boolF : new String[]{"active", "enlarged", "centeredEnlarged", "noMinimap"}) {
            st.visitField(ACC_PUBLIC | ACC_STATIC, boolF, "Z", null, null).visitEnd();
        }
        addDefaultCtor(st, "java/lang/Object");
        st.visitEnd();
        map.put("teststub.MockState", st.toByteArray());

        // com.mojang.blaze3d.platform.Window
        ClassWriter win = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        win.visit(V25, ACC_PUBLIC, "com/mojang/blaze3d/platform/Window", null, "java/lang/Object", null);
        addDefaultCtor(win, "java/lang/Object");
        addIntStateGetter(win, "getGuiScaledHeight", "screenHeight");
        addIntStateGetter(win, "getGuiScale", "guiScale");
        win.visitEnd();
        map.put("com.mojang.blaze3d.platform.Window", win.toByteArray());

        // net.minecraft.client.Minecraft
        ClassWriter mc = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        mc.visit(V25, ACC_PUBLIC, "net/minecraft/client/Minecraft", null, "java/lang/Object", null);
        mc.visitField(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, "INST", "Lnet/minecraft/client/Minecraft;", null, null).visitEnd();
        mc.visitField(ACC_PRIVATE | ACC_FINAL, "win", "Lcom/mojang/blaze3d/platform/Window;", null, null).visitEnd();
        var mcInit = mc.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        mcInit.visitCode();
        mcInit.visitVarInsn(ALOAD, 0);
        mcInit.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mcInit.visitVarInsn(ALOAD, 0);
        mcInit.visitTypeInsn(NEW, "com/mojang/blaze3d/platform/Window");
        mcInit.visitInsn(DUP);
        mcInit.visitMethodInsn(INVOKESPECIAL, "com/mojang/blaze3d/platform/Window", "<init>", "()V", false);
        mcInit.visitFieldInsn(PUTFIELD, "net/minecraft/client/Minecraft", "win", "Lcom/mojang/blaze3d/platform/Window;");
        mcInit.visitInsn(RETURN);
        mcInit.visitMaxs(0, 0);
        mcInit.visitEnd();
        var mcClinit = mc.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        mcClinit.visitCode();
        mcClinit.visitTypeInsn(NEW, "net/minecraft/client/Minecraft");
        mcClinit.visitInsn(DUP);
        mcClinit.visitMethodInsn(INVOKESPECIAL, "net/minecraft/client/Minecraft", "<init>", "()V", false);
        mcClinit.visitFieldInsn(PUTSTATIC, "net/minecraft/client/Minecraft", "INST", "Lnet/minecraft/client/Minecraft;");
        mcClinit.visitInsn(RETURN);
        mcClinit.visitMaxs(0, 0);
        mcClinit.visitEnd();
        var mcGet = mc.visitMethod(ACC_PUBLIC | ACC_STATIC, "getInstance", "()Lnet/minecraft/client/Minecraft;", null, null);
        mcGet.visitCode();
        mcGet.visitFieldInsn(GETSTATIC, "net/minecraft/client/Minecraft", "INST", "Lnet/minecraft/client/Minecraft;");
        mcGet.visitInsn(ARETURN);
        mcGet.visitMaxs(0, 0);
        mcGet.visitEnd();
        var mcWin = mc.visitMethod(ACC_PUBLIC, "getWindow", "()Lcom/mojang/blaze3d/platform/Window;", null, null);
        mcWin.visitCode();
        mcWin.visitVarInsn(ALOAD, 0);
        mcWin.visitFieldInsn(GETFIELD, "net/minecraft/client/Minecraft", "win", "Lcom/mojang/blaze3d/platform/Window;");
        mcWin.visitInsn(ARETURN);
        mcWin.visitMaxs(0, 0);
        mcWin.visitEnd();
        mc.visitEnd();
        map.put("net.minecraft.client.Minecraft", mc.toByteArray());

        if (!includeXaero) {
            return map;
        }

        // xaero.lib.common.config.option.ConfigOption
        ClassWriter co = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        co.visit(V25, ACC_PUBLIC, "xaero/lib/common/config/option/ConfigOption", null, "java/lang/Object", null);
        addDefaultCtor(co, "java/lang/Object");
        co.visitEnd();
        map.put("xaero.lib.common.config.option.ConfigOption", co.toByteArray());

        // xaero.hud.minimap.common.config.option.MinimapProfiledConfigOptions
        ClassWriter mpco = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        mpco.visit(V25, ACC_PUBLIC, "xaero/hud/minimap/common/config/option/MinimapProfiledConfigOptions", null, "java/lang/Object", null);
        mpco.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "CENTERED_ENLARGED", "Lxaero/lib/common/config/option/ConfigOption;", null, null).visitEnd();
        addDefaultCtor(mpco, "java/lang/Object");
        var mpcoCl = mpco.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        mpcoCl.visitCode();
        mpcoCl.visitTypeInsn(NEW, "xaero/lib/common/config/option/ConfigOption");
        mpcoCl.visitInsn(DUP);
        mpcoCl.visitMethodInsn(INVOKESPECIAL, "xaero/lib/common/config/option/ConfigOption", "<init>", "()V", false);
        mpcoCl.visitFieldInsn(PUTSTATIC, "xaero/hud/minimap/common/config/option/MinimapProfiledConfigOptions", "CENTERED_ENLARGED", "Lxaero/lib/common/config/option/ConfigOption;");
        mpcoCl.visitInsn(RETURN);
        mpcoCl.visitMaxs(0, 0);
        mpcoCl.visitEnd();
        mpco.visitEnd();
        map.put("xaero.hud.minimap.common.config.option.MinimapProfiledConfigOptions", mpco.toByteArray());

        // xaero.lib.client.config.ClientConfigManager
        ClassWriter ccm = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        ccm.visit(V25, ACC_PUBLIC, "xaero/lib/client/config/ClientConfigManager", null, "java/lang/Object", null);
        addDefaultCtor(ccm, "java/lang/Object");
        var getEff = ccm.visitMethod(ACC_PUBLIC, "getEffective", "(Lxaero/lib/common/config/option/ConfigOption;)Ljava/lang/Object;", null, null);
        getEff.visitCode();
        getEff.visitFieldInsn(GETSTATIC, "teststub/MockState", "centeredEnlarged", "Z");
        getEff.visitMethodInsn(INVOKESTATIC, "java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;", false);
        getEff.visitInsn(ARETURN);
        getEff.visitMaxs(0, 0);
        getEff.visitEnd();
        ccm.visitEnd();
        map.put("xaero.lib.client.config.ClientConfigManager", ccm.toByteArray());

        // xaero.lib.common.config.channel.ConfigChannel
        ClassWriter ch = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        ch.visit(V25, ACC_PUBLIC, "xaero/lib/common/config/channel/ConfigChannel", null, "java/lang/Object", null);
        addDefaultCtor(ch, "java/lang/Object");
        addNewObjectGetter(ch, "getClientConfigManager", "xaero/lib/client/config/ClientConfigManager");
        ch.visitEnd();
        map.put("xaero.lib.common.config.channel.ConfigChannel", ch.toByteArray());

        // xaero.common.HudMod
        ClassWriter hm = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        hm.visit(V25, ACC_PUBLIC, "xaero/common/HudMod", null, "java/lang/Object", null);
        hm.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "INSTANCE", "Lxaero/common/HudMod;", null, null).visitEnd();
        addDefaultCtor(hm, "java/lang/Object");
        var hmCl = hm.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        hmCl.visitCode();
        hmCl.visitTypeInsn(NEW, "xaero/common/HudMod");
        hmCl.visitInsn(DUP);
        hmCl.visitMethodInsn(INVOKESPECIAL, "xaero/common/HudMod", "<init>", "()V", false);
        hmCl.visitFieldInsn(PUTSTATIC, "xaero/common/HudMod", "INSTANCE", "Lxaero/common/HudMod;");
        hmCl.visitInsn(RETURN);
        hmCl.visitMaxs(0, 0);
        hmCl.visitEnd();
        addNewObjectGetter(hm, "getHudConfigs", "xaero/lib/common/config/channel/ConfigChannel");
        hm.visitEnd();
        map.put("xaero.common.HudMod", hm.toByteArray());

        // xaero.common.minimap.MinimapProcessor
        ClassWriter proc = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        proc.visit(V25, ACC_PUBLIC, "xaero/common/minimap/MinimapProcessor", null, "java/lang/Object", null);
        addDefaultCtor(proc, "java/lang/Object");
        addBoolStateGetter(proc, "isEnlargedMap", "enlarged");
        addBoolStateGetter(proc, "getNoMinimapMessageReceived", "noMinimap");
        proc.visitEnd();
        map.put("xaero.common.minimap.MinimapProcessor", proc.toByteArray());

        // xaero.hud.module.ModuleSession
        ClassWriter ms = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        ms.visit(V25, ACC_PUBLIC, "xaero/hud/module/ModuleSession", null, "java/lang/Object", null);
        addDefaultCtor(ms, "java/lang/Object");
        addBoolStateGetter(ms, "isActive", "active");
        addIntStateMethod(ms, "getEffectiveX", "(ID)I", "effX");
        addIntStateMethod(ms, "getEffectiveY", "(ID)I", "effY");
        addIntStateMethod(ms, "getWidth", "(D)I", "width");
        addIntStateMethod(ms, "getHeight", "(D)I", "height");
        ms.visitEnd();
        map.put("xaero.hud.module.ModuleSession", ms.toByteArray());

        // xaero.hud.minimap.module.MinimapSession extends ModuleSession
        ClassWriter mms = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        mms.visit(V25, ACC_PUBLIC, "xaero/hud/minimap/module/MinimapSession", null, "xaero/hud/module/ModuleSession", null);
        addDefaultCtor(mms, "xaero/hud/module/ModuleSession");
        addNewObjectGetter(mms, "getProcessor", "xaero/common/minimap/MinimapProcessor");
        mms.visitEnd();
        map.put("xaero.hud.minimap.module.MinimapSession", mms.toByteArray());

        // xaero.hud.module.HudModule
        ClassWriter mod = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        mod.visit(V25, ACC_PUBLIC, "xaero/hud/module/HudModule", null, "java/lang/Object", null);
        addDefaultCtor(mod, "java/lang/Object");
        addNewObjectGetter(mod, "getCurrentSession", "xaero/hud/minimap/module/MinimapSession");
        mod.visitEnd();
        map.put("xaero.hud.module.HudModule", mod.toByteArray());

        // xaero.hud.minimap.BuiltInHudModules
        ClassWriter bi = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        bi.visit(V25, ACC_PUBLIC, "xaero/hud/minimap/BuiltInHudModules", null, "java/lang/Object", null);
        bi.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "MINIMAP", "Lxaero/hud/module/HudModule;", null, null).visitEnd();
        addDefaultCtor(bi, "java/lang/Object");
        var biCl = bi.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        biCl.visitCode();
        biCl.visitTypeInsn(NEW, "xaero/hud/module/HudModule");
        biCl.visitInsn(DUP);
        biCl.visitMethodInsn(INVOKESPECIAL, "xaero/hud/module/HudModule", "<init>", "()V", false);
        biCl.visitFieldInsn(PUTSTATIC, "xaero/hud/minimap/BuiltInHudModules", "MINIMAP", "Lxaero/hud/module/HudModule;");
        biCl.visitInsn(RETURN);
        biCl.visitMaxs(0, 0);
        biCl.visitEnd();
        bi.visitEnd();
        map.put("xaero.hud.minimap.BuiltInHudModules", bi.toByteArray());

        return map;
    }

    private static void addDefaultCtor(ClassWriter cw, String superName) {
        var m = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESPECIAL, superName, "<init>", "()V", false);
        m.visitInsn(RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
    }

    private static void addIntStateGetter(ClassWriter cw, String name, String field) {
        addIntStateMethod(cw, name, "()I", field);
    }

    private static void addIntStateMethod(ClassWriter cw, String name, String desc, String field) {
        var m = cw.visitMethod(ACC_PUBLIC, name, desc, null, null);
        m.visitCode();
        m.visitFieldInsn(GETSTATIC, "teststub/MockState", field, "I");
        m.visitInsn(IRETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
    }

    private static void addBoolStateGetter(ClassWriter cw, String name, String field) {
        var m = cw.visitMethod(ACC_PUBLIC, name, "()Z", null, null);
        m.visitCode();
        m.visitFieldInsn(GETSTATIC, "teststub/MockState", field, "Z");
        m.visitInsn(IRETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
    }

    private static void addNewObjectGetter(ClassWriter cw, String name, String internalType) {
        var m = cw.visitMethod(ACC_PUBLIC, name, "()L" + internalType + ";", null, null);
        m.visitCode();
        m.visitTypeInsn(NEW, internalType);
        m.visitInsn(DUP);
        m.visitMethodInsn(INVOKESPECIAL, internalType, "<init>", "()V", false);
        m.visitInsn(ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
    }

    private static final class IsolatedLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        IsolatedLoader(Map<String, byte[]> classes) {
            super(null); // strict bootstrap parent ONLY -> zero leakage from host classpath!
            this.classes = classes;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classes.get(name);
            if (bytes == null && (name.startsWith("net.minecraft.") || name.startsWith("cc.cassian."))) {
                String superName = "java/lang/Object";
                if ("net.minecraft.client.player.LocalPlayer".equals(name)) {
                    superName = "net/minecraft/world/entity/player/Player";
                } else if ("net.minecraft.client.multiplayer.ClientLevel".equals(name)) {
                    superName = "net/minecraft/world/level/Level";
                }
                ClassWriter stub = new ClassWriter(0);
                stub.visit(V25, ACC_PUBLIC, name.replace('.', '/'), null, superName, null);
                stub.visitEnd();
                bytes = stub.toByteArray();
            }
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
