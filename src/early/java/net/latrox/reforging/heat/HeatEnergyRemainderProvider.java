package net.latrox.reforging.heat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;

/** Preserves fractional Heat Generator FE using the native transaction journal. */
public final class HeatEnergyRemainderProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "mekanism/generators/common/tile/TileEntityHeatGenerator";
    public static final String PARENT = "mekanism/generators/common/tile/TileEntityGenerator";
    public static final String ENERGY = "mekanism/common/capabilities/energy/BasicEnergyContainer";
    public static final String JOURNAL = "mekanism/common/lib/transaction/SimpleDoubleJournal";
    public static final String ENERGY_API = "mekanism/api/energy/IEnergyContainer";
    public static final String TRANSACTION = "Lnet/neoforged/neoforge/transfer/transaction/TransactionContext;";
    public static final String AUTOMATION = "mekanism/api/AutomationType";
    public static final String LIMIT = "mekanism/common/config/listener/ConfigBasedCachedIntSupplier";
    public static final String SIMULATE = "(" + TRANSACTION + ")Lmekanism/api/heat/HeatAPI$HeatTransfer;";
    public static final String INSERT = "(I" + TRANSACTION + "L" + AUTOMATION + ";)I";
    public static final String HELPER = "reforging$insertHeatEnergy";
    public static final String HELPER_DESC = "(DI" + TRANSACTION + ")V";
    public static final String TEMPLATE = "reforging/templates/HeatEnergyTemplate";
    public static final Map<String, String> HASHES = Map.of(
        TARGET, "fcc584be2f1d89818aafbe2347afe3501c7a14b0f63770db2075c151ead6f27c",
        JOURNAL, "dca6b4480e61697af0c157bf7c13c9693b25a976a36612bf2623b2d57c221248",
        ENERGY, "6d47ed15434a48ba3001d5407d0c0f81796aa3f924b4e59bf43fedad2e69fc93",
        ENERGY_API, "93f0d066899bce10ea58470ad61211e0ac23b36440c8e6e56f57e15111e8a05b");

    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "mekanism_heat_fraction"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && HASHES.containsKey(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            verify(context.node().name, context.initialSha256());
            if (!TARGET.equals(context.node().name)) {
                return ComputeFlags.NO_REWRITE;
            }
            rewrite(context.node());
            context.audit("Preserved Heat Generator fractional FE with a bounded transactional remainder; thermal model, fuel use and native output limit retained");
            org.slf4j.LoggerFactory.getLogger("ReForgingHeat").info(
                "[REFORGING] Applied guarded Mekanism Heat Generator fractional-energy compatibility");
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    public static void verify(String name, byte[] hash) {
        require(HASHES.containsKey(name) && HASHES.get(name).equals(HexFormat.of().formatHex(hash)),
            "ReForging Heat Generator compatibility requires review after a relevant Mekanism class update: " + name);
    }

    private static boolean call(AbstractInsnNode instruction, int opcode, String owner, String name, String descriptor) {
        return instruction instanceof MethodInsnNode method && method.getOpcode() == opcode
            && method.owner.equals(owner) && method.name.equals(name) && method.desc.equals(descriptor) && !method.itf;
    }

    private static boolean local(AbstractInsnNode instruction, int opcode, int slot) {
        return instruction instanceof VarInsnNode variable && variable.getOpcode() == opcode && variable.var == slot;
    }

    private static boolean field(AbstractInsnNode instruction, int opcode, String owner, String name, String descriptor) {
        return instruction instanceof FieldInsnNode value && value.getOpcode() == opcode && value.owner.equals(owner)
            && value.name.equals(name) && value.desc.equals(descriptor);
    }

    public static void rewrite(ClassNode node) {
        require(TARGET.equals(node.name) && PARENT.equals(node.superName), "Unexpected Heat Generator hierarchy");
        require(node.fields.stream().noneMatch(f -> f.name.startsWith("reforging$heat"))
            && node.methods.stream().noneMatch(m -> m.name.startsWith("reforging$insertHeat") || m.name.startsWith("reforging$clearHeat")),
            "Heat remainder already declared; review or remove duplicate compatibility");
        var methods = node.methods.stream().filter(m -> m.name.equals("simulate") && m.desc.equals(SIMULATE)).toList();
        require(methods.size() == 1, "Expected one Heat Generator simulation method");
        MethodNode method = methods.getFirst();
        require((method.access & (ACC_PUBLIC | ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) == ACC_PUBLIC
            && method.tryCatchBlocks.isEmpty(), "Unexpected Heat Generator simulation structure");
        var instructions = new ArrayList<AbstractInsnNode>();
        for (var instruction : method.instructions) if (instruction.getOpcode() >= 0) instructions.add(instruction);
        var offsets = new ArrayList<Integer>();
        for (int index = 0; index < instructions.size(); index++) {
            if (call(instructions.get(index), INVOKESTATIC, "mekanism/api/math/MathUtils", "clampToInt", "(D)I")) offsets.add(index);
        }
        require(offsets.size() == 1, "Expected one Heat Generator integer energy truncation");
        int offset = offsets.getFirst();
        require(offset + 15 < instructions.size(), "Incomplete native energy insertion");
        List<AbstractInsnNode> block = instructions.subList(offset, offset + 12);
        require(local(block.get(1), ISTORE, 10)
            && local(block.get(2), ALOAD, 0)
            && call(block.get(3), INVOKEVIRTUAL, TARGET, "energyContainer", "()L" + ENERGY + ";")
            && local(block.get(4), ILOAD, 10)
            && field(block.get(5), GETSTATIC, TARGET, "MAX_PRODUCTION", "L" + LIMIT + ";")
            && call(block.get(6), INVOKEVIRTUAL, LIMIT, "getAsInt", "()I")
            && call(block.get(7), INVOKESTATIC, "java/lang/Math", "min", "(II)I")
            && local(block.get(8), ALOAD, 1)
            && field(block.get(9), GETSTATIC, AUTOMATION, "INTERNAL", "L" + AUTOMATION + ";")
            && call(block.get(10), INVOKEVIRTUAL, ENERGY, "insert", INSERT)
            && block.get(11).getOpcode() == POP,
            "Native Heat Generator energy insertion changed");
        require(local(instructions.get(offset + 12), ALOAD, 0)
            && local(instructions.get(offset + 13), ALOAD, 1)
            && call(instructions.get(offset + 14), INVOKESPECIAL, PARENT, "simulate", SIMULATE)
            && instructions.get(offset + 15).getOpcode() == ARETURN,
            "Native Heat Generator heat-loss delegation changed");

        // The original unrounded double is on the operand stack here. Keep the
        // preceding heat/Carnot calculation and following heat-loss simulation.
        int rawSlot = method.maxLocals;
        var replacement = new InsnList();
        replacement.add(new VarInsnNode(DSTORE, rawSlot));
        replacement.add(new VarInsnNode(ALOAD, 0));
        replacement.add(new VarInsnNode(DLOAD, rawSlot));
        replacement.add(new FieldInsnNode(GETSTATIC, TARGET, "MAX_PRODUCTION", "L" + LIMIT + ";"));
        replacement.add(new MethodInsnNode(INVOKEVIRTUAL, LIMIT, "getAsInt", "()I", false));
        replacement.add(new VarInsnNode(ALOAD, 1));
        replacement.add(new MethodInsnNode(INVOKESPECIAL, TARGET, HELPER, HELPER_DESC, false));
        method.instructions.insertBefore(block.getFirst(), replacement);
        for (var instruction : block) method.instructions.remove(instruction);
        method.maxLocals = rawSlot + 2;
        if (method.localVariables != null) method.localVariables.clear();
        if (method.visibleLocalVariableAnnotations != null) method.visibleLocalVariableAnnotations.clear();
        if (method.invisibleLocalVariableAnnotations != null) method.invisibleLocalVariableAnnotations.clear();
        copyTemplate(node);
    }

    private static void copyTemplate(ClassNode target) {
        try (var stream = HeatEnergyRemainderProvider.class.getResourceAsStream("/" + TEMPLATE + ".class")) {
            require(stream != null, "Missing own Heat Generator remainder template");
            var template = new ClassNode();
            new ClassReader(stream).accept(template, 0);
            require(TEMPLATE.equals(template.name) && "java/lang/Object".equals(template.superName), "Unexpected heat template hierarchy");
            var mapped = new ClassNode();
            template.accept(new ClassRemapper(mapped, new SimpleRemapper(Opcodes.ASM9, TEMPLATE, TARGET)));
            require(mapped.fields.size() == 1
                && mapped.fields.getFirst().name.equals("reforging$heatEnergyRemainder")
                && mapped.fields.getFirst().desc.equals("L" + JOURNAL + ";")
                && mapped.fields.getFirst().access == (ACC_PRIVATE | ACC_TRANSIENT), "Unexpected heat template field scope");
            var methods = mapped.methods.stream().filter(m -> !m.name.equals("<init>")).toList();
            require(methods.size() == 2 && methods.stream().allMatch(m -> m.access == ACC_PRIVATE)
                && methods.stream().anyMatch(m -> m.name.equals(HELPER) && m.desc.equals(HELPER_DESC))
                && methods.stream().anyMatch(m -> m.name.equals("reforging$clearHeatEnergyRemainder") && m.desc.equals("(" + TRANSACTION + ")V")),
                "Unexpected heat template method scope");
            target.fields.addAll(mapped.fields);
            target.methods.addAll(methods);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read Heat Generator remainder template", error);
        }
    }
}
