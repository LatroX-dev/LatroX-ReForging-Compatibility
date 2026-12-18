package net.latrox.reforging.infinity;

import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.LoggerFactory;

/** Only a null File.listFiles result is a listing failure. Empty template sets are valid. */
final class StructureDirectoryProcessor implements ClassProcessor, Opcodes {
    private static final AtomicBoolean UPDATE_REPORTED = new AtomicBoolean();
    private static final String TARGET = "com/Infinity/Nexus/Mod/utils/StructureLoader";
    private static final String SHA256 = "970e374d629e69a00727220203d0693ad8c2c0b1af3a4df4e07a24abb54916c4";

    @Override public ProcessorName name() {
        return new ProcessorName("reforging", "infinity_structure_directory");
    }

    @Override public Set<ProcessorName> runsBefore() {
        return Set.of(ClassProcessorIds.MIXIN);
    }

    @Override public boolean handlesClass(SelectionContext context) {
        return !context.empty() && TARGET.equals(context.type().getInternalName());
    }

    @Override public ComputeFlags processClass(TransformationContext context) {
        var node = context.node();
        if (!TARGET.equals(node.name)) {
            throw new IllegalStateException("Unexpected Infinity Nexus processor target");
        }
        String hash = HexFormat.of().formatHex(context.initialSha256());
        if (!SHA256.equals(hash)) {
            if (UPDATE_REPORTED.compareAndSet(false, true)) {
                LoggerFactory.getLogger("ReForgingInfinityCompat").warn(
                        "Infinity Nexus StructureLoader changed (SHA-256 {}). Keeping the original template "
                        + "directory check until the compatibility fix is reviewed.", hash);
            }
            return ComputeFlags.NO_REWRITE;
        }
        var method = node.methods.stream().filter(m -> m.name.equals("loadStructures") && m.desc.equals("()V"))
                .findFirst().orElseThrow();
        var code = method.instructions;
        var tests = java.util.Arrays.stream(code.toArray())
                .filter(i -> i.getOpcode() == IFNULL && i.getNext().getOpcode() == ALOAD).toList();
        if (tests.size() != 1 || !(tests.getFirst() instanceof JumpInsnNode missing)
                || !(missing.getPrevious() instanceof VarInsnNode files) || files.getOpcode() != ALOAD
                || !(missing.getNext() instanceof VarInsnNode again) || again.getOpcode() != ALOAD
                || files.var != again.var || again.getNext().getOpcode() != ARRAYLENGTH
                || !(again.getNext().getNext() instanceof JumpInsnNode nonEmpty)
                || nonEmpty.getOpcode() != IFNE || nonEmpty.getNext() != missing.label) {
            throw new IllegalStateException("Unexpected Infinity Nexus structure directory check");
        }
        // Route all non-null results through the existing loop and loaded-count summary.
        code.set(missing, new JumpInsnNode(IFNONNULL, nonEmpty.label));
        code.remove(again.getNext());
        code.remove(again);
        code.remove(nonEmpty);
        context.audit("Allow successful directory listings with zero Creativity Orb templates");
        return ComputeFlags.COMPUTE_MAXS;
    }
}
