package net.latrox.reforging.initsafety;

import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.jar.JarFile;
import net.latrox.reforging.clientedge.ClientEdgeProvider;
import net.latrox.reforging.clientedge.OmniWheelHoverPillProvider;
import net.latrox.reforging.resources.AcmLangGuardProvider;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/**
 * Comprehensive offline verification for Companion 1.0.22 against real upstream JARs:
 * 1. InputConstants.isKeyDown (minecraft-client-patched-26.1.2.129.jar)
 * 2. libIPN KeyCodes.isKeyDown (libIPN-neoforge-26.1.2-6.9.0.jar)
 * 3. ClientLanguage.appendFrom + AcmLangGuardProvider.repair (another_config_manager-1.1.0.0.0)
 * 4. SpriteMipmapPatch + updated SpriteMipmapTemplate with Drink Beer 36x36 sprites
 */
public final class KeyDownGuardTests implements Opcodes {
    private static final String TARGET = KeyDownGuardProvider.TARGET;
    private static final String IPN_TARGET = KeyDownGuardProvider.IPN_TARGET;
    private static final String IPN_VANILLA = KeyDownGuardProvider.IPN_VANILLA;
    private static final String WINDOW = KeyDownGuardProvider.WINDOW;
    private static final String GLFW = KeyDownGuardProvider.GLFW;
    private static final String CLIENT_LANG = AcmLangGuardProvider.TARGET;
    private static final String SPRITE_LOADER = "net/minecraft/client/renderer/texture/atlas/SpriteResourceLoader";
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        passed++;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 5) {
            throw new IllegalArgumentException(
                    "Usage: KeyDownGuardTests <mc.jar> <libipn.jar> <acm.jar> <omniwheel.jar> <companion-1.0.22.jar>");
        }
        Path mcJar = Path.of(args[0]);
        Path ipnJar = Path.of(args[1]);
        Path acmJar = Path.of(args[2]);
        Path omniJar = Path.of(args[3]);
        Path compJar = Path.of(args[4]);
        String mcBeforeSha = sha(Files.readAllBytes(mcJar));
        String ipnBeforeSha = sha(Files.readAllBytes(ipnJar));
        String acmBeforeSha = sha(Files.readAllBytes(acmJar));
        String omniBeforeSha = sha(Files.readAllBytes(omniJar));

        // 0. Verify all classes load from Companion 1.0.22 JAR and services are registered
        check(Files.isSameFile(Path.of(KeyDownGuardProvider.class.getProtectionDomain().getCodeSource().getLocation().toURI()), compJar),
                "KeyDownGuardProvider loaded from Companion 1.0.22 JAR");
        check(Files.isSameFile(Path.of(AcmLangGuardProvider.class.getProtectionDomain().getCodeSource().getLocation().toURI()), compJar),
                "AcmLangGuardProvider loaded from Companion 1.0.22 JAR");
        check(Files.isSameFile(Path.of(OmniWheelHoverPillProvider.class.getProtectionDomain().getCodeSource().getLocation().toURI()), compJar),
                "OmniWheelHoverPillProvider loaded from Companion 1.0.22 JAR");
        try (JarFile jf = new JarFile(compJar.toFile())) {
            var entry = jf.getEntry("META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider");
            check(entry != null, "ClassProcessorProvider service file exists");
            List<String> lines = new String(jf.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8)
                    .lines().map(String::trim).toList();
            check(lines.contains("net.latrox.reforging.initsafety.KeyDownGuardProvider"), "KeyDownGuardProvider registered");
            check(lines.contains("net.latrox.reforging.resources.AcmLangGuardProvider"), "AcmLangGuardProvider registered");
            check(lines.contains("net.latrox.reforging.clientedge.OmniWheelHoverPillProvider"), "OmniWheelHoverPillProvider registered");
        }

        // === PART 1: InputConstants.isKeyDown ===
        List<ClassProcessor> kdProcessors = new ArrayList<>();
        new KeyDownGuardProvider().createProcessors(null, kdProcessors::add);
        check(kdProcessors.size() == 1, "KeyDownGuardProvider emits one processor");
        ClassProcessor kdProc = kdProcessors.getFirst();
        check(new ProcessorName("reforging", "unknown_keydown_guard").equals(kdProc.name()), "kd processor name");
        check(kdProc.runsBefore().contains(ClassProcessorIds.MIXIN), "kd runsBefore MIXIN");
        check(kdProc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), false)), "handles InputConstants");
        check(kdProc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(IPN_TARGET), false)), "handles libIPN KeyCodes");
        check(!kdProc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), true)), "ignores empty InputConstants");
        check(!kdProc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(IPN_TARGET), true)), "ignores empty KeyCodes");
        check(!kdProc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType("net/minecraft/server/MinecraftServer"), false)), "ignores server class");

        byte[] mcInputBytes = readJarEntry(mcJar, TARGET + ".class");
        ClassNode mcUntouched = readNode(mcInputBytes);
        ClassNode mcTransformed = readNode(mcInputBytes);
        List<String> mcAudits = new ArrayList<>();
        check(kdProc.processClass(ctx(TARGET, mcTransformed, mcAudits, mcInputBytes)) == ClassProcessor.ComputeFlags.COMPUTE_FRAMES,
                "InputConstants first pass returns COMPUTE_FRAMES");
        check(mcAudits.size() == 1 && mcAudits.getFirst().contains("InputConstants.isKeyDown"), "InputConstants audit recorded");

        MethodNode mcPatched = verifySingleMethodMutation(mcUntouched, mcTransformed, "isKeyDown", KeyDownGuardProvider.METHOD_DESC);
        new Analyzer<>(new BasicVerifier()).analyze(mcTransformed.name, mcPatched);
        passed++;

        String mcSummary = methodBytecodeSummary(mcPatched);
        check(kdProc.processClass(ctx(TARGET, mcTransformed, mcAudits, mcInputBytes)) == ClassProcessor.ComputeFlags.SIMPLE_REWRITE,
                "InputConstants second pass idempotent");
        check(mcSummary.equals(methodBytecodeSummary(mcPatched)), "InputConstants second pass bytecode identical");

        ClassNode mcCorrupted = readNode(mcInputBytes);
        findMethod(mcCorrupted, "isKeyDown", KeyDownGuardProvider.METHOD_DESC).instructions.insert(new InsnNode(NOP));
        expectIllegalState(() -> KeyDownGuardProvider.rewrite(mcCorrupted), "changed native isKeyDown body", "InputConstants rejects altered bytecode");

        // === PART 2: libIPN KeyCodes.isKeyDown ===
        byte[] ipnBytes = readJarEntry(ipnJar, IPN_TARGET + ".class");
        ClassNode ipnUntouched = readNode(ipnBytes);
        ClassNode ipnTransformed = readNode(ipnBytes);
        List<String> ipnAudits = new ArrayList<>();
        check(kdProc.processClass(ctx(IPN_TARGET, ipnTransformed, ipnAudits, ipnBytes)) == ClassProcessor.ComputeFlags.COMPUTE_FRAMES,
                "libIPN first pass returns COMPUTE_FRAMES");
        check(ipnAudits.size() == 1 && ipnAudits.getFirst().contains("libIPN KeyCodes.isKeyDown"), "libIPN audit recorded");

        MethodNode ipnPatched = verifySingleMethodMutation(ipnUntouched, ipnTransformed, "isKeyDown", KeyDownGuardProvider.IPN_METHOD_DESC);
        new Analyzer<>(new BasicVerifier()).analyze(ipnTransformed.name, ipnPatched);
        passed++;

        String ipnSummary = methodBytecodeSummary(ipnPatched);
        check(kdProc.processClass(ctx(IPN_TARGET, ipnTransformed, ipnAudits, ipnBytes)) == ClassProcessor.ComputeFlags.SIMPLE_REWRITE,
                "libIPN second pass idempotent");
        check(ipnSummary.equals(methodBytecodeSummary(ipnPatched)), "libIPN second pass bytecode identical");

        ClassNode ipnCorrupted = readNode(ipnBytes);
        findMethod(ipnCorrupted, "isKeyDown", KeyDownGuardProvider.IPN_METHOD_DESC).instructions.insert(new InsnNode(NOP));
        expectIllegalState(() -> KeyDownGuardProvider.rewriteLibIpn(ipnCorrupted), "changed libIPN isKeyDown body", "libIPN rejects altered bytecode");

        // Live isolated JVM execution of BOTH InputConstants.isKeyDown AND libIPN KeyCodes.isKeyDown under -Xverify:all -ea
        Map<String, byte[]> isolated = new HashMap<>();
        isolated.put(WINDOW.replace('/', '.'), buildWindowStub());
        isolated.put(GLFW.replace('/', '.'), buildGlfwStub());
        isolated.put(IPN_VANILLA.replace('/', '.'), buildIpnVanillaStub());
        isolated.put("reforging.test.KeyDownHarness", buildHarness("reforging/test/KeyDownHarness", mcPatched, false));
        isolated.put("reforging.test.IpnHarness", buildHarness("reforging/test/IpnHarness", ipnPatched, true));
        ClassLoader cl = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] b = isolated.get(name);
                if (b == null) throw new ClassNotFoundException(name);
                return defineClass(name, b, 0, b.length);
            }
        };

        Class<?> winCls = cl.loadClass(WINDOW.replace('/', '.'));
        Class<?> glfwCls = cl.loadClass(GLFW.replace('/', '.'));
        Class<?> vanillaCls = cl.loadClass(IPN_VANILLA.replace('/', '.'));
        Class<?> mcHarnessCls = cl.loadClass("reforging.test.KeyDownHarness");
        Class<?> ipnHarnessCls = cl.loadClass("reforging.test.IpnHarness");

        Object winInst = winCls.getConstructor(long.class).newInstance(0xCAFEBABEL);
        vanillaCls.getField("WINDOW_INST").set(null, winInst);
        Method mcIsKeyDown = mcHarnessCls.getMethod("isKeyDown", winCls, int.class);
        Object ipnHarnessInst = ipnHarnessCls.getConstructor().newInstance();
        Method ipnIsKeyDown = ipnHarnessCls.getMethod("isKeyDown", int.class);

        var keyCalls = glfwCls.getField("keyCalls");
        var mouseCalls = glfwCls.getField("mouseCalls");
        var lastHandle = glfwCls.getField("lastHandle");
        var lastKey = glfwCls.getField("lastKey");
        var lastMouse = glfwCls.getField("lastMouse");
        var returnVal = glfwCls.getField("returnValue");

        // Test InputConstants.isKeyDown
        returnVal.setInt(null, 1);
        for (int bad : new int[]{Integer.MIN_VALUE, -999, -100, -1, 0, 1, 7, 31, 349, 500, Integer.MAX_VALUE}) {
            keyCalls.setInt(null, 0);
            check(!(boolean) mcIsKeyDown.invoke(null, winInst, bad), "InputConstants invalid " + bad + " -> false");
            check(keyCalls.getInt(null) == 0, "InputConstants invalid " + bad + " skips GLFW");
        }
        for (int good : new int[]{32, 65, 256, 348}) {
            keyCalls.setInt(null, 0); returnVal.setInt(null, 1);
            check((boolean) mcIsKeyDown.invoke(null, winInst, good), "InputConstants valid " + good + " press");
            check(keyCalls.getInt(null) == 1 && lastHandle.getLong(null) == 0xCAFEBABEL && lastKey.getInt(null) == good, "InputConstants delegates " + good);
            keyCalls.setInt(null, 0); returnVal.setInt(null, 0);
            check(!(boolean) mcIsKeyDown.invoke(null, winInst, good), "InputConstants valid " + good + " release");
        }

        // Test libIPN KeyCodes.isKeyDown (including -1 -> would have been button 99!)
        returnVal.setInt(null, 1);
        for (int bad : new int[]{Integer.MIN_VALUE, -10000, -101, -92, -50, -2, -1, 0, 1, 31, 349, 500, Integer.MAX_VALUE}) {
            keyCalls.setInt(null, 0); mouseCalls.setInt(null, 0);
            check(!(boolean) ipnIsKeyDown.invoke(ipnHarnessInst, bad), "libIPN invalid " + bad + " -> false");
            check(keyCalls.getInt(null) == 0 && mouseCalls.getInt(null) == 0, "libIPN invalid " + bad + " skips GLFW");
        }
        for (int goodKey : new int[]{32, 65, 256, 348}) {
            keyCalls.setInt(null, 0); mouseCalls.setInt(null, 0); returnVal.setInt(null, 1);
            check((boolean) ipnIsKeyDown.invoke(ipnHarnessInst, goodKey), "libIPN valid key " + goodKey + " press");
            check(keyCalls.getInt(null) == 1 && mouseCalls.getInt(null) == 0 && lastKey.getInt(null) == goodKey, "libIPN delegates key " + goodKey);
        }
        for (int goodMouseCode = -100; goodMouseCode <= -93; goodMouseCode++) {
            int expectedBtn = goodMouseCode + 100; // 0..7
            keyCalls.setInt(null, 0); mouseCalls.setInt(null, 0); returnVal.setInt(null, 1);
            check((boolean) ipnIsKeyDown.invoke(ipnHarnessInst, goodMouseCode), "libIPN valid mouse " + goodMouseCode + " press");
            check(mouseCalls.getInt(null) == 1 && keyCalls.getInt(null) == 0 && lastMouse.getInt(null) == expectedBtn,
                    "libIPN delegates mouse button " + expectedBtn);
            mouseCalls.setInt(null, 0); returnVal.setInt(null, 0);
            check(!(boolean) ipnIsKeyDown.invoke(ipnHarnessInst, goodMouseCode), "libIPN valid mouse " + goodMouseCode + " release");
        }

        // === PART 3: AcmLangGuardProvider on real ClientLanguage.class & real ACM 1.1.0.0.0 lang JSON ===
        List<ClassProcessor> acmProcessors = new ArrayList<>();
        new AcmLangGuardProvider().createProcessors(null, acmProcessors::add);
        check(acmProcessors.size() == 1, "AcmLangGuardProvider emits one processor");
        ClassProcessor acmProc = acmProcessors.getFirst();
        check(new ProcessorName("reforging", "acm_lang_json_guard").equals(acmProc.name()), "acm processor name");
        check(acmProc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(CLIENT_LANG), false)), "handles ClientLanguage");
        check(!acmProc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), false)), "acm ignores InputConstants");

        byte[] langBytes = readJarEntry(mcJar, CLIENT_LANG + ".class");
        ClassNode langUntouched = readNode(langBytes);
        ClassNode langTransformed = readNode(langBytes);
        List<String> langAudits = new ArrayList<>();
        check(acmProc.processClass(ctx(CLIENT_LANG, langTransformed, langAudits, langBytes)) == ClassProcessor.ComputeFlags.COMPUTE_FRAMES,
                "ClientLanguage first pass returns COMPUTE_FRAMES");
        MethodNode langPatched = verifySingleMethodMutation(langUntouched, langTransformed, "appendFrom", AcmLangGuardProvider.METHOD_DESC);
        new Analyzer<>(new BasicVerifier()).analyze(langTransformed.name, langPatched);
        passed++;
        check(acmProc.processClass(ctx(CLIENT_LANG, langTransformed, langAudits, langBytes)) == ClassProcessor.ComputeFlags.SIMPLE_REWRITE,
                "ClientLanguage second pass idempotent");

        // Test AcmLangGuardProvider.repair on REAL broken en_us.json and it_it.json from another_config_manager 1.1.0.0.0
        for (String langFile : new String[]{"assets/another_config_manager/lang/en_us.json", "assets/another_config_manager/lang/it_it.json"}) {
            byte[] broken = readJarEntry(acmJar, langFile);
            boolean brokenFailed = false;
            try {
                JsonParser.parseString(new String(broken, StandardCharsets.UTF_8));
            } catch (Exception e) {
                brokenFailed = true;
            }
            check(brokenFailed, "upstream " + langFile + " confirmed malformed before repair");

            try (InputStream repaired = AcmLangGuardProvider.repair(new ByteArrayInputStream(broken), AcmLangGuardProvider.PACK_ID)) {
                String fixedText = new String(repaired.readAllBytes(), StandardCharsets.UTF_8);
                var obj = JsonParser.parseString(fixedText).getAsJsonObject();
                check(obj.size() > 100 && obj.has("screen.another_config_manager.config.browser.no_config.tooltip"),
                        "repaired " + langFile + " parses cleanly as JSON with all entries (" + obj.size() + ")");
            }
        }
        // Unrelated pack & already-fixed ACM file pass through untouched
        byte[] otherJson = "{\"a\":\"b\"}".getBytes(StandardCharsets.UTF_8);
        InputStream passthrough = new ByteArrayInputStream(otherJson);
        check(AcmLangGuardProvider.repair(passthrough, "vanilla") == passthrough, "non-ACM pack returns same stream instance");
        try (InputStream futureFixed = AcmLangGuardProvider.repair(new ByteArrayInputStream(otherJson), AcmLangGuardProvider.PACK_ID)) {
            check(Arrays.equals(otherJson, futureFixed.readAllBytes()), "unknown/updated ACM file passes through unchanged");
        }

        // === PART 4: Updated SpriteMipmapTemplate with Drink Beer 36x36 sprites ===
        List<ClassProcessor> edgeProcs = new ArrayList<>();
        new ClientEdgeProvider().createProcessors(null, edgeProcs::add);
        ClassProcessor edgeProc = edgeProcs.getFirst();
        byte[] spriteLoaderBytes = readJarEntry(mcJar, SPRITE_LOADER + ".class");
        ClassNode spriteLoaderNode = readNode(spriteLoaderBytes);
        List<String> spriteAudits = new ArrayList<>();
        check(edgeProc.processClass(ctx(SPRITE_LOADER, spriteLoaderNode, spriteAudits, spriteLoaderBytes)) == ClassProcessor.ComputeFlags.COMPUTE_FRAMES,
                "SpriteResourceLoader transforms cleanly with updated SpriteMipmapTemplate");
        MethodNode injectedAdjust = findMethod(spriteLoaderNode, "reforging$expandKnownStaticSprite",
                "(Ljava/lang/String;Lcom/mojang/blaze3d/platform/NativeImage;Ljava/util/Optional;)Lcom/mojang/blaze3d/platform/NativeImage;");
        new Analyzer<>(new BasicVerifier()).analyze(spriteLoaderNode.name, injectedAdjust);
        passed++;
        Set<String> ldcStrings = new HashSet<>();
        for (AbstractInsnNode insn : injectedAdjust.instructions) {
            if (insn instanceof LdcInsnNode l && l.cst instanceof String s) ldcStrings.add(s);
        }
        for (String expectedDrinkBeer : new String[]{
                "drinkbeer:block/beer_mug_night_howl_kvass_paw",
                "drinkbeer:block/beer_mug_night_howl_kvass_pow",
                "drinkbeer:block/recipe_board_beer_mug_night_howl_kvass_paw",
                "mobflowutilities:block/fan_powered",
                "productivefarming:block/herbs/spearmint/stage_4"}) {
            check(ldcStrings.contains(expectedDrinkBeer), "SpriteMipmapTemplate includes " + expectedDrinkBeer);
        }

        // === PART 5: OmniWheelHoverPillProvider on real OmniWheelOverlay.class ===
        List<ClassProcessor> owProcs = new ArrayList<>();
        new OmniWheelHoverPillProvider().createProcessors(null, owProcs::add);
        check(owProcs.size() == 1, "OmniWheelHoverPillProvider emits one processor");
        ClassProcessor owProc = owProcs.getFirst();
        check(new ProcessorName("reforging", "omniwheel_hover_pill").equals(owProc.name()), "ow processor name");
        check(owProc.runsBefore().contains(ClassProcessorIds.MIXIN), "ow runsBefore MIXIN");
        check(owProc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(OmniWheelHoverPillProvider.TARGET), false)), "handles OmniWheelOverlay");
        check(!owProc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(OmniWheelHoverPillProvider.TARGET), true)), "ignores empty OmniWheelOverlay");
        check(!owProc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), false)), "ow ignores InputConstants");

        byte[] owBytes = readJarEntry(omniJar, OmniWheelHoverPillProvider.TARGET + ".class");
        ClassNode owUntouched = readNode(owBytes);
        ClassNode owTransformed = readNode(owBytes);
        List<String> owAudits = new ArrayList<>();
        check(owProc.processClass(ctx(OmniWheelHoverPillProvider.TARGET, owTransformed, owAudits, owBytes)) == ClassProcessor.ComputeFlags.COMPUTE_FRAMES,
                "OmniWheelOverlay first pass returns COMPUTE_FRAMES");
        check(owAudits.size() == 1 && owAudits.getFirst().contains("OmniWheel hover info pill"), "ow audit recorded");
        check(owTransformed.methods.size() == owUntouched.methods.size() + 2, "OmniWheelOverlay gains bridge + pill methods");

        MethodNode owRenderPatched = findMethod(owTransformed, OmniWheelHoverPillProvider.RENDER_NAME, OmniWheelHoverPillProvider.RENDER_DESC);
        MethodNode owBridge = findMethod(owTransformed, OmniWheelHoverPillProvider.BRIDGE_NAME, OmniWheelHoverPillProvider.BRIDGE_DESC);
        MethodNode owPill = findMethod(owTransformed, OmniWheelHoverPillProvider.PILL_NAME, OmniWheelHoverPillProvider.PILL_DESC);
        new Analyzer<>(new BasicVerifier()).analyze(owTransformed.name, owRenderPatched); passed++;
        new Analyzer<>(new BasicVerifier()).analyze(owTransformed.name, owBridge); passed++;
        new Analyzer<>(new BasicVerifier()).analyze(owTransformed.name, owPill); passed++;

        String owRenderSummary = methodBytecodeSummary(owRenderPatched);
        check(owProc.processClass(ctx(OmniWheelHoverPillProvider.TARGET, owTransformed, owAudits, owBytes)) == ClassProcessor.ComputeFlags.SIMPLE_REWRITE,
                "OmniWheelOverlay second pass idempotent");
        check(owRenderSummary.equals(methodBytecodeSummary(owRenderPatched)), "OmniWheelOverlay second pass bytecode identical");

        // Reject altered drawCenterPanel locals
        ClassNode owCorrupted = readNode(owBytes);
        MethodNode badRender = findMethod(owCorrupted, OmniWheelHoverPillProvider.RENDER_NAME, OmniWheelHoverPillProvider.RENDER_DESC);
        for (AbstractInsnNode insn : badRender.instructions.toArray()) {
            if (insn instanceof MethodInsnNode m && m.name.equals("drawCenterPanel")) {
                badRender.instructions.insertBefore(m, new InsnNode(NOP));
                break;
            }
        }
        expectIllegalState(() -> OmniWheelHoverPillProvider.rewrite(owCorrupted), "unexpected local slots", "OmniWheelOverlay rejects altered locals");

        // Live isolated JVM execution of injected reforging$renderHoverPill under -Xverify:all -ea
        Map<String, byte[]> pillIso = new HashMap<>();
        pillIso.put("net.minecraft.client.gui.Font", buildFontStub());
        pillIso.put("net.minecraft.client.Minecraft", buildMinecraftStub());
        pillIso.put("net.minecraft.client.gui.GuiGraphicsExtractor", buildGuiGraphicsStub());
        pillIso.put("net.neoforged.neoforgespi.language.IModInfo", buildModInfoStub());
        pillIso.put("net.neoforged.fml.ModContainer", buildModContainerStub());
        pillIso.put("net.neoforged.fml.ModList", buildModListStub());
        MethodNode publicPill = new MethodNode(ACC_PUBLIC | ACC_STATIC, "renderHoverPill", owPill.desc, null, null);
        Map<LabelNode, LabelNode> lblMap = new IdentityHashMap<>();
        for (AbstractInsnNode insn : owPill.instructions) if (insn instanceof LabelNode l) lblMap.put(l, new LabelNode());
        for (AbstractInsnNode insn : owPill.instructions) if (!(insn instanceof FrameNode)) publicPill.instructions.add(insn.clone(lblMap));
        pillIso.put("reforging.test.PillHarness", buildHarness("reforging/test/PillHarness", publicPill, false));
        ClassLoader pillCl = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] b = pillIso.get(name);
                if (b == null) throw new ClassNotFoundException(name);
                return defineClass(name, b, 0, b.length);
            }
        };
        Class<?> fontCls = pillCl.loadClass("net.minecraft.client.gui.Font");
        Class<?> mcStubCls = pillCl.loadClass("net.minecraft.client.Minecraft");
        Class<?> gfxCls = pillCl.loadClass("net.minecraft.client.gui.GuiGraphicsExtractor");
        Class<?> pillHarnessCls = pillCl.loadClass("reforging.test.PillHarness");
        Object fontObj = fontCls.getConstructor().newInstance();
        Object mcObj = mcStubCls.getConstructor(fontCls).newInstance(fontObj);
        Object gfxObj = gfxCls.getConstructor().newInstance();
        Method drawPill = pillHarnessCls.getMethod("renderHoverPill", gfxCls, mcStubCls, int.class, int.class, String.class, String.class, String.class, Object.class);
        @SuppressWarnings("unchecked")
        List<String> drawnTexts = (List<String>) gfxCls.getField("texts").get(gfxObj);
        @SuppressWarnings("unchecked")
        List<Integer> drawnColors = (List<Integer>) gfxCls.getField("colors").get(gfxObj);
        var fillCountField = gfxCls.getField("fillCount");

        // Case A: Structured [ModName] Full Description
        drawnTexts.clear(); drawnColors.clear(); fillCountField.setInt(gfxObj, 0);
        drawPill.invoke(null, gfxObj, mcObj, 640, 360, "Patterns", "[AE2WTLib] Wireless Pattern Access Terminal", "ae2wtlib:wireless_pattern_access_terminal", null);
        check(fillCountField.getInt(gfxObj) == 7, "action pill draws shadow + body + 4 borders + top sheen");
        check(drawnTexts.equals(List.of("AE2WTLib", " | ", "Wireless Pattern Access Terminal")), "action pill renders mod + sep + detail: " + drawnTexts);
        check(drawnColors.get(0) == 0xFF38E8FF && drawnColors.get(2) == 0xFFF2F6FC, "action pill uses cyan mod color and white detail");

        // Case B: Submenu [Submenu]
        drawnTexts.clear(); drawnColors.clear(); fillCountField.setInt(gfxObj, 0);
        drawPill.invoke(null, gfxObj, mcObj, 640, 360, "AE2 More »", "[Submenu] Pattern, Requester & Portable Cells", "ae2:quantum_link", null);
        check(drawnTexts.equals(List.of("Submenu", " | ", "Pattern, Requester & Portable Cells")), "submenu pill renders Submenu + sep + detail");
        check(drawnColors.get(0) == 0xFF5EEAD4, "submenu pill uses teal accent");

        // Case C: Custom entry without [Mod] tag -> falls back to glyph namespace via ModList displayName!
        drawnTexts.clear(); drawnColors.clear(); fillCountField.setInt(gfxObj, 0);
        drawPill.invoke(null, gfxObj, mcObj, 640, 360, "Custom Entry", "My Custom Bind", "mekanism:meka_tool", null);
        check(drawnTexts.equals(List.of("Mekanism Display", " | ", "My Custom Bind")), "untagged entry resolves real ModList display name: " + drawnTexts);

        // Case C2: Untagged gui.xaero_* KeybindAction resolves xaerominimap vs xaeroworldmap accurately
        record KeybindAction(String keybind) {}
        drawnTexts.clear(); drawnColors.clear(); fillCountField.setInt(gfxObj, 0);
        drawPill.invoke(null, gfxObj, mcObj, 640, 360, "Waypoints", "Waypoints", "", new KeybindAction("gui.xaero_waypoints_key"));
        check(drawnTexts.equals(List.of("Xaero Minimap Display", " | ", "Waypoints")), "untagged gui.xaero_waypoints_key maps to xaerominimap: " + drawnTexts);
        drawnTexts.clear(); drawnColors.clear(); fillCountField.setInt(gfxObj, 0);
        drawPill.invoke(null, gfxObj, mcObj, 640, 360, "World Map", "World Map", "", new KeybindAction("gui.xaero_open_map"));
        check(drawnTexts.equals(List.of("Xaero World Map Display", " | ", "World Map")), "untagged gui.xaero_open_map maps to xaeroworldmap: " + drawnTexts);

        // Case D: Null/empty inputs never throw
        drawnTexts.clear(); fillCountField.setInt(gfxObj, 0);
        drawPill.invoke(null, gfxObj, mcObj, 640, 360, "", "", "", null);
        check(fillCountField.getInt(gfxObj) == 0 && drawnTexts.isEmpty(), "empty entry draws nothing cleanly");

        // Verify all original upstream JARs completely untouched
        check(mcBeforeSha.equals(sha(Files.readAllBytes(mcJar))), "patched Minecraft JAR untouched");
        check(ipnBeforeSha.equals(sha(Files.readAllBytes(ipnJar))), "libIPN JAR untouched");
        check(acmBeforeSha.equals(sha(Files.readAllBytes(acmJar))), "another_config_manager JAR untouched");
        check(omniBeforeSha.equals(sha(Files.readAllBytes(omniJar))), "omniwheel JAR untouched");
        System.out.println("COMPANION_122_OFFLINE_TESTS_PASS assertions=" + passed);
    }

    private static ClassProcessor.TransformationContext ctx(String internal, ClassNode node, List<String> audits, byte[] raw) {
        return new ClassProcessor.TransformationContext(
                Type.getObjectType(internal), node, false, (msg, data) -> audits.add(msg), () -> rawDigest(raw));
    }

    private static byte[] readJarEntry(Path jar, String entryName) throws Exception {
        try (JarFile jf = new JarFile(jar.toFile())) {
            var e = jf.getEntry(entryName);
            check(e != null, entryName + " exists in " + jar.getFileName());
            return jf.getInputStream(e).readAllBytes();
        }
    }

    private static ClassNode readNode(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode findMethod(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElseThrow();
    }

    private static MethodNode verifySingleMethodMutation(ClassNode before, ClassNode after, String targetName, String targetDesc) {
        check(before.fields.size() == after.fields.size(), before.name + " field count unchanged");
        check(before.methods.size() == after.methods.size(), before.name + " method count unchanged");
        MethodNode patched = null;
        int changed = 0;
        for (int i = 0; i < before.methods.size(); i++) {
            MethodNode bm = before.methods.get(i);
            MethodNode am = after.methods.get(i);
            check(bm.name.equals(am.name) && bm.desc.equals(am.desc), "method order preserved");
            boolean same = methodBytecodeSummary(bm).equals(methodBytecodeSummary(am));
            if (bm.name.equals(targetName) && bm.desc.equals(targetDesc)) {
                check(!same, targetName + " mutated");
                patched = am;
                changed++;
            } else {
                check(same, "unrelated method unchanged: " + bm.name + bm.desc);
            }
        }
        check(changed == 1 && patched != null, "exactly one method mutated in " + before.name);
        return patched;
    }

    private static void expectIllegalState(Runnable action, String expectedSubstr, String label) {
        boolean rejected = false;
        try {
            action.run();
        } catch (IllegalStateException ex) {
            rejected = ex.getMessage() != null && ex.getMessage().contains(expectedSubstr);
        }
        check(rejected, label);
    }

    private static String methodBytecodeSummary(MethodNode m) {
        StringBuilder sb = new StringBuilder();
        for (AbstractInsnNode insn : m.instructions) {
            int op = insn.getOpcode();
            if (op < 0) continue;
            sb.append(op);
            if (insn instanceof VarInsnNode v) sb.append(':').append(v.var);
            else if (insn instanceof IntInsnNode i) sb.append(':').append(i.operand);
            else if (insn instanceof MethodInsnNode mi) sb.append(':').append(mi.owner).append('.').append(mi.name).append(mi.desc);
            else if (insn instanceof FieldInsnNode fi) sb.append(':').append(fi.owner).append('.').append(fi.name).append(fi.desc);
            sb.append(';');
        }
        return sb.toString();
    }

    private static byte[] buildWindowStub() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V25, ACC_PUBLIC | ACC_FINAL, WINDOW, null, "java/lang/Object", null);
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "h", "J", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "(J)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(LLOAD, 1);
        init.visitFieldInsn(PUTFIELD, WINDOW, "h", "J");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor handle = cw.visitMethod(ACC_PUBLIC, "handle", "()J", null, null);
        handle.visitCode();
        handle.visitVarInsn(ALOAD, 0);
        handle.visitFieldInsn(GETFIELD, WINDOW, "h", "J");
        handle.visitInsn(LRETURN);
        handle.visitMaxs(0, 0);
        handle.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildIpnVanillaStub() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V25, ACC_PUBLIC | ACC_FINAL, IPN_VANILLA, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "INSTANCE", "L" + IPN_VANILLA + ";", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "WINDOW_INST", "L" + WINDOW + ";", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor clinit = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitTypeInsn(NEW, IPN_VANILLA);
        clinit.visitInsn(DUP);
        clinit.visitMethodInsn(INVOKESPECIAL, IPN_VANILLA, "<init>", "()V", false);
        clinit.visitFieldInsn(PUTSTATIC, IPN_VANILLA, "INSTANCE", "L" + IPN_VANILLA + ";");
        clinit.visitInsn(RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
        MethodVisitor win = cw.visitMethod(ACC_PUBLIC, "window", "()L" + WINDOW + ";", null, null);
        win.visitCode();
        win.visitFieldInsn(GETSTATIC, IPN_VANILLA, "WINDOW_INST", "L" + WINDOW + ";");
        win.visitInsn(ARETURN);
        win.visitMaxs(0, 0);
        win.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildGlfwStub() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V25, ACC_PUBLIC | ACC_FINAL, GLFW, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "keyCalls", "I", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "mouseCalls", "I", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "lastHandle", "J", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "lastKey", "I", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "lastMouse", "I", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "returnValue", "I", null, null).visitEnd();
        emitGlfwPoll(cw, "glfwGetKey", "keyCalls", "lastKey");
        emitGlfwPoll(cw, "glfwGetMouseButton", "mouseCalls", "lastMouse");
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitGlfwPoll(ClassWriter cw, String name, String countField, String codeField) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, name, "(JI)I", null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, GLFW, countField, "I");
        mv.visitInsn(ICONST_1);
        mv.visitInsn(IADD);
        mv.visitFieldInsn(PUTSTATIC, GLFW, countField, "I");
        mv.visitVarInsn(LLOAD, 0);
        mv.visitFieldInsn(PUTSTATIC, GLFW, "lastHandle", "J");
        mv.visitVarInsn(ILOAD, 2);
        mv.visitFieldInsn(PUTSTATIC, GLFW, codeField, "I");
        mv.visitFieldInsn(GETSTATIC, GLFW, "returnValue", "I");
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static byte[] buildHarness(String internalName, MethodNode method, boolean addDefaultCtor) {
        ClassNode harness = new ClassNode();
        harness.version = V25;
        harness.access = ACC_PUBLIC | ACC_FINAL;
        harness.name = internalName;
        harness.superName = "java/lang/Object";
        if (addDefaultCtor) {
            MethodNode init = new MethodNode(ACC_PUBLIC, "<init>", "()V", null, null);
            init.instructions.add(new VarInsnNode(ALOAD, 0));
            init.instructions.add(new MethodInsnNode(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
            init.instructions.add(new InsnNode(RETURN));
            harness.methods.add(init);
        }
        MethodNode copy = new MethodNode(method.access, method.name, method.desc, method.signature,
                method.exceptions.toArray(String[]::new));
        Map<LabelNode, LabelNode> labels = new IdentityHashMap<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof LabelNode l) labels.put(l, new LabelNode());
        }
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FrameNode) continue;
            copy.instructions.add(insn.clone(labels));
        }
        harness.methods.add(copy);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String type1, String type2) {
                return "java/lang/Object";
            }
        };
        harness.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] buildFontStub() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V25, ACC_PUBLIC | ACC_FINAL, "net/minecraft/client/gui/Font", null, "java/lang/Object", null);
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode(); init.visitVarInsn(ALOAD, 0); init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false); init.visitInsn(RETURN); init.visitMaxs(0, 0); init.visitEnd();
        // width(String) = s.length() * 6
        MethodVisitor w = cw.visitMethod(ACC_PUBLIC, "width", "(Ljava/lang/String;)I", null, null);
        w.visitCode(); w.visitVarInsn(ALOAD, 1); w.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "length", "()I", false); w.visitIntInsn(BIPUSH, 6); w.visitInsn(IMUL); w.visitInsn(IRETURN); w.visitMaxs(0, 0); w.visitEnd();
        // plainSubstrByWidth(String, int) = s.substring(0, Math.min(s.length(), maxW / 6))
        MethodVisitor sub = cw.visitMethod(ACC_PUBLIC, "plainSubstrByWidth", "(Ljava/lang/String;I)Ljava/lang/String;", null, null);
        sub.visitCode();
        sub.visitVarInsn(ALOAD, 1); sub.visitInsn(ICONST_0);
        sub.visitVarInsn(ALOAD, 1); sub.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "length", "()I", false);
        sub.visitVarInsn(ILOAD, 2); sub.visitIntInsn(BIPUSH, 6); sub.visitInsn(IDIV);
        sub.visitMethodInsn(INVOKESTATIC, "java/lang/Math", "min", "(II)I", false);
        sub.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "substring", "(II)Ljava/lang/String;", false);
        sub.visitInsn(ARETURN); sub.visitMaxs(0, 0); sub.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildMinecraftStub() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V25, ACC_PUBLIC | ACC_FINAL, "net/minecraft/client/Minecraft", null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_FINAL, "font", "Lnet/minecraft/client/gui/Font;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "(Lnet/minecraft/client/gui/Font;)V", null, null);
        init.visitCode(); init.visitVarInsn(ALOAD, 0); init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0); init.visitVarInsn(ALOAD, 1); init.visitFieldInsn(PUTFIELD, "net/minecraft/client/Minecraft", "font", "Lnet/minecraft/client/gui/Font;");
        init.visitInsn(RETURN); init.visitMaxs(0, 0); init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildGuiGraphicsStub() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V25, ACC_PUBLIC | ACC_FINAL, "net/minecraft/client/gui/GuiGraphicsExtractor", null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC, "fillCount", "I", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_FINAL, "texts", "Ljava/util/List;", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_FINAL, "colors", "Ljava/util/List;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode(); init.visitVarInsn(ALOAD, 0); init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0); init.visitTypeInsn(NEW, "java/util/ArrayList"); init.visitInsn(DUP); init.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false); init.visitFieldInsn(PUTFIELD, "net/minecraft/client/gui/GuiGraphicsExtractor", "texts", "Ljava/util/List;");
        init.visitVarInsn(ALOAD, 0); init.visitTypeInsn(NEW, "java/util/ArrayList"); init.visitInsn(DUP); init.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false); init.visitFieldInsn(PUTFIELD, "net/minecraft/client/gui/GuiGraphicsExtractor", "colors", "Ljava/util/List;");
        init.visitInsn(RETURN); init.visitMaxs(0, 0); init.visitEnd();
        MethodVisitor fill = cw.visitMethod(ACC_PUBLIC, "fill", "(IIIII)V", null, null);
        fill.visitCode(); fill.visitVarInsn(ALOAD, 0); fill.visitInsn(DUP); fill.visitFieldInsn(GETFIELD, "net/minecraft/client/gui/GuiGraphicsExtractor", "fillCount", "I"); fill.visitInsn(ICONST_1); fill.visitInsn(IADD); fill.visitFieldInsn(PUTFIELD, "net/minecraft/client/gui/GuiGraphicsExtractor", "fillCount", "I"); fill.visitInsn(RETURN); fill.visitMaxs(0, 0); fill.visitEnd();
        MethodVisitor txt = cw.visitMethod(ACC_PUBLIC, "text", "(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V", null, null);
        txt.visitCode();
        txt.visitVarInsn(ALOAD, 0); txt.visitFieldInsn(GETFIELD, "net/minecraft/client/gui/GuiGraphicsExtractor", "texts", "Ljava/util/List;"); txt.visitVarInsn(ALOAD, 2); txt.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true); txt.visitInsn(POP);
        txt.visitVarInsn(ALOAD, 0); txt.visitFieldInsn(GETFIELD, "net/minecraft/client/gui/GuiGraphicsExtractor", "colors", "Ljava/util/List;"); txt.visitVarInsn(ILOAD, 5); txt.visitMethodInsn(INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false); txt.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true); txt.visitInsn(POP);
        txt.visitInsn(RETURN); txt.visitMaxs(0, 0); txt.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildModInfoStub() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V25, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, "net/neoforged/neoforgespi/language/IModInfo", null, "java/lang/Object", null);
        cw.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "getDisplayName", "()Ljava/lang/String;", null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildModContainerStub() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V25, ACC_PUBLIC | ACC_FINAL, "net/neoforged/fml/ModContainer", null, "java/lang/Object", new String[]{"net/neoforged/neoforgespi/language/IModInfo"});
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "disp", "Ljava/lang/String;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0); init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0); init.visitVarInsn(ALOAD, 1); init.visitFieldInsn(PUTFIELD, "net/neoforged/fml/ModContainer", "disp", "Ljava/lang/String;");
        init.visitInsn(RETURN); init.visitMaxs(0, 0); init.visitEnd();
        MethodVisitor info = cw.visitMethod(ACC_PUBLIC, "getModInfo", "()Lnet/neoforged/neoforgespi/language/IModInfo;", null, null);
        info.visitCode(); info.visitVarInsn(ALOAD, 0); info.visitInsn(ARETURN); info.visitMaxs(0, 0); info.visitEnd();
        MethodVisitor name = cw.visitMethod(ACC_PUBLIC, "getDisplayName", "()Ljava/lang/String;", null, null);
        name.visitCode(); name.visitVarInsn(ALOAD, 0); name.visitFieldInsn(GETFIELD, "net/neoforged/fml/ModContainer", "disp", "Ljava/lang/String;"); name.visitInsn(ARETURN); name.visitMaxs(0, 0); name.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildModListStub() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V25, ACC_PUBLIC | ACC_FINAL, "net/neoforged/fml/ModList", null, "java/lang/Object", null);
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode(); init.visitVarInsn(ALOAD, 0); init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false); init.visitInsn(RETURN); init.visitMaxs(0, 0); init.visitEnd();
        MethodVisitor get = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "get", "()Lnet/neoforged/fml/ModList;", null, null);
        get.visitCode(); get.visitTypeInsn(NEW, "net/neoforged/fml/ModList"); get.visitInsn(DUP); get.visitMethodInsn(INVOKESPECIAL, "net/neoforged/fml/ModList", "<init>", "()V", false); get.visitInsn(ARETURN); get.visitMaxs(0, 0); get.visitEnd();
        MethodVisitor byId = cw.visitMethod(ACC_PUBLIC, "getModContainerById", "(Ljava/lang/String;)Ljava/util/Optional;", null, null);
        byId.visitCode();
        String[][] entries = {
                {"mekanism", "Mekanism Display"},
                {"xaerominimap", "Xaero Minimap Display"},
                {"xaeroworldmap", "Xaero World Map Display"}
        };
        for (String[] pair : entries) {
            Label next = new Label();
            byId.visitLdcInsn(pair[0]); byId.visitVarInsn(ALOAD, 1); byId.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
            byId.visitJumpInsn(IFEQ, next);
            byId.visitTypeInsn(NEW, "net/neoforged/fml/ModContainer"); byId.visitInsn(DUP); byId.visitLdcInsn(pair[1]);
            byId.visitMethodInsn(INVOKESPECIAL, "net/neoforged/fml/ModContainer", "<init>", "(Ljava/lang/String;)V", false);
            byId.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "of", "(Ljava/lang/Object;)Ljava/util/Optional;", false); byId.visitInsn(ARETURN);
            byId.visitLabel(next);
        }
        byId.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "empty", "()Ljava/util/Optional;", false); byId.visitInsn(ARETURN);
        byId.visitMaxs(0, 0); byId.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] rawDigest(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha(byte[] bytes) {
        return HexFormat.of().formatHex(rawDigest(bytes));
    }
}
