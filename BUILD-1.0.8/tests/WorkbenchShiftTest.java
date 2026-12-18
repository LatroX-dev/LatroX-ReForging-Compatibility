import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.ZipFile;
import com.google.gson.GsonBuilder;
import net.latrox.reforging.workbench.WorkbenchShiftProvider;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Runs the actual native transfer methods with small item/slot data fixtures.
 * The fixture replaces inventory data and recipe consumption, not transfer logic.
 * Full crafting and world integration are checked separately in the game.
 */
public final class WorkbenchShiftTest implements Opcodes {
    static final String TARGET = WorkbenchShiftProvider.TARGET;
    static final String MENU = "net/minecraft/world/inventory/AbstractContainerMenu";
    static final String STACK = "net/minecraft/world/item/ItemStack";
    static final String SLOT = "net/minecraft/world/inventory/Slot";
    static final String PLAYER = "net/minecraft/world/entity/player/Player";
    static final String QUICK = "(L" + PLAYER + ";I)L" + STACK + ";";
    static final String MOVE = "(L" + STACK + ";IIZ)Z";
    static int checks;
    static final List<String> evidence = new ArrayList<>();
    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++; evidence.add(label);
    }
    static byte[] read(String jar, String name) throws Exception {
        try (var z = new ZipFile(jar)) { return z.getInputStream(z.getEntry(name + ".class")).readAllBytes(); }
    }
    static byte[] digest(byte[] raw) throws Exception { return MessageDigest.getInstance("SHA-256").digest(raw); }
    static String sha(byte[] raw) throws Exception { return HexFormat.of().formatHex(digest(raw)); }
    static ClassNode node(byte[] raw) { var n = new ClassNode(); new ClassReader(raw).accept(n, 0); return n; }
    static byte[] bytes(ClassNode n) { var w = new ClassWriter(ClassWriter.COMPUTE_MAXS); n.accept(w); return w.toByteArray(); }
    static MethodNode method(ClassNode n, String name, String descriptor) {
        return n.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)).findFirst().orElseThrow();
    }
    static MethodNode quick(ClassNode n) { return method(n, "quickMoveStack", QUICK); }
    static List<MethodInsnNode> calls(ClassNode n, String name) {
        var result = new ArrayList<MethodInsnNode>();
        for (var i : quick(n).instructions) if (i instanceof MethodInsnNode m && m.name.equals(name)) result.add(m);
        return result;
    }
    static AbstractInsnNode next(AbstractInsnNode n) { do { n = n.getNext(); } while(n != null && n.getOpcode() < 0); return n; }
    static ClassProcessor.ComputeFlags apply(ClassNode n, byte[] hash, List<String> audit) {
        return new WorkbenchShiftProvider.Processor().processClass(new ClassProcessor.TransformationContext(
            Type.getObjectType(n.name), n, false, (message, args) -> audit.add(message), () -> hash));
    }
    static void rejects(byte[] raw, byte[] hash, Consumer<ClassNode> mutate, String label) {
        var n = node(raw); mutate.accept(n); byte[] before = bytes(n); var audit = new ArrayList<String>();
        try { apply(n, hash, audit); }
        catch (IllegalStateException expected) {
            check(Arrays.equals(before, bytes(n)) && audit.isEmpty(), label + "; no mutation or success audit"); return;
        }
        throw new AssertionError("Accepted " + label);
    }

    public static final class Actor {}
    public interface Container { int getContainerSize(); }
    public static final class Item {
        final String name;
        Item(String name) { this.name = name; }
        public void onCraftedBy(Stack stack, Actor actor) {}
    }
    static final Item LEAVES = new Item("leaves"), HEDGE = new Item("hedge"), FILLER = new Item("filler");
    public static final class Stack {
        public static final Stack EMPTY = new Stack(null, 0);
        final Item item;
        int count;
        Stack(Item item, int count) { this.item = item; this.count = count; }
        public boolean isEmpty() { return item == null || count <= 0; }
        public boolean isStackable() { return !isEmpty(); }
        public Item getItem() { return item; }
        public int getCount() { return isEmpty() ? 0 : count; }
        public void setCount(int value) { if (this == EMPTY) throw new AssertionError("Mutating EMPTY"); count = value; }
        public void shrink(int value) { setCount(count - value); }
        public Stack copy() { return isEmpty() ? EMPTY : new Stack(item, count); }
        public Stack split(int requested) { int amount = Math.min(requested, getCount()); shrink(amount); return new Stack(item, amount); }
        public static boolean isSameItemSameComponents(Stack a, Stack b) { return a.item == b.item; }
    }
    public static final class Slot {
        public final int index;
        final Base menu;
        Stack stack = Stack.EMPTY;
        Slot(int index, Base menu) { this.index = index; this.menu = menu; }
        public boolean hasItem() { return !stack.isEmpty(); }
        public Stack getItem() { return stack; }
        public int getMaxStackSize(Stack s) { return 64; }
        public boolean mayPlace(Stack s) { return index != 12; }
        public void setByPlayer(Stack s) { stack = s; }
        public void setChanged() {}
        public void onQuickCraft(Stack remaining, Stack original) {}
        public void onTake(Actor actor, Stack remaining) {
            if (index != 12) return;
            int required = 6;
            for (int i = 0; i < 12 && required > 0; i++) {
                Stack s = menu.slots.get(i).stack;
                if (s.item != LEAVES || s.isEmpty()) continue;
                int amount = Math.min(required, s.getCount()); s.shrink(amount); required -= amount;
            }
            if (required != 0) throw new AssertionError("Craft without sufficient ingredients");
            menu.crafts++; menu.refresh();
        }
    }
    public static class Base {
        public final ArrayList<Slot> slots = new ArrayList<>();
        public final Container container = () -> 12;
        public final Slot resultSlot;
        int crafts;
        public Base() { for (int i = 0; i < 49; i++) slots.add(new Slot(i, this)); resultSlot = slots.get(12); }
        int count(Item item, int start, int end) { int n = 0; for(int i = start; i < end; i++) { var s = slots.get(i).stack; if(s.item == item) n += s.getCount(); } return n; }
        int ingredients() { return count(LEAVES, 0, 12); }
        int output() { return count(HEDGE, 13, 49); }
        void refresh() { resultSlot.stack = ingredients() >= 6 ? new Stack(HEDGE, 1) : Stack.EMPTY; }
        public void broadcastChanges() { refresh(); }
        void input(int count) { slots.get(0).stack = new Stack(LEAVES, count); refresh(); }
        void fillPlayer() { for (int i = 13; i < 49; i++) slots.get(i).stack = new Stack(FILLER, 64); }
    }
    static final class Loader extends ClassLoader {
        Loader() { super(WorkbenchShiftTest.class.getClassLoader()); }
        Class<?> define(byte[] raw) { return defineClass(null, raw, 0, raw.length); }
    }
    record Fixture(Class<?> type, Method shift) {
        Base menu() throws Exception { return (Base) type.getConstructor().newInstance(); }
        Stack shift(Base menu, int slot) throws Exception { return (Stack) shift.invoke(menu, new Actor(), slot); }
    }
    static Fixture fixture(ClassNode workbench, ClassNode nativeMenu, String fixtureName) throws Exception {
        var selected = new ClassNode(); selected.version = V25; selected.access = ACC_PUBLIC;
        selected.name = TARGET; selected.superName = "WorkbenchShiftTest$Base";
        selected.methods.add(quick(workbench));
        selected.methods.add(method(nativeMenu, "moveItemStackTo", MOVE));
        var ctor = new MethodNode(ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.instructions.add(new VarInsnNode(ALOAD, 0));
        ctor.instructions.add(new MethodInsnNode(INVOKESPECIAL, selected.superName, "<init>", "()V", false));
        ctor.instructions.add(new InsnNode(RETURN)); selected.methods.add(ctor);
        var mapping = Map.of(TARGET, fixtureName, MENU, fixtureName, STACK, "WorkbenchShiftTest$Stack",
            SLOT, "WorkbenchShiftTest$Slot", PLAYER, "WorkbenchShiftTest$Actor",
            "net/minecraft/world/item/Item", "WorkbenchShiftTest$Item",
            "net/minecraft/world/Container", "WorkbenchShiftTest$Container",
            "net/minecraft/core/NonNullList", "java/util/ArrayList");
        var remapped = new ClassNode(); selected.accept(new ClassRemapper(remapped, new SimpleRemapper(mapping)));
        // Recompute frames after remapping; both methods retain their original instruction sequences.
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        remapped.accept(writer); byte[] raw = writer.toByteArray();
        var verified = node(raw);
        for (var m : verified.methods) new Analyzer<>(new BasicVerifier()).analyze(verified.name, m);
        Class<?> type = new Loader().define(raw);
        return new Fixture(type, type.getMethod("quickMoveStack", Actor.class, int.class));
    }
    static void execution(Fixture original, Fixture fixed) throws Exception {
        Base broken = original.menu(); broken.input(18);
        for (int i = 0; i < 3; i++) original.shift(broken, 12);
        check(broken.ingredients() == 0 && broken.output() == 4 && broken.crafts == 3,
            "Original native transfer reproduces 18 ingredients to 4 outputs for a 6-to-1 recipe");
        Base clean = fixed.menu(); clean.input(18);
        for (int i = 0; i < 3; i++) {
            check(!fixed.shift(clean, 12).isEmpty(), "Corrected native result transfer succeeds " + (i + 1));
            check(clean.ingredients() + 6 * clean.output() == 18 && clean.output() == i + 1,
                "Each result transfer conserves ingredients and outputs " + (i + 1));
        }
        check(fixed.shift(clean, 12).isEmpty() && clean.crafts == 3 && clean.resultSlot.stack.isEmpty(),
            "Exhausted result cannot craft or duplicate more output");
        Base full = fixed.menu(); full.input(18); full.fillPlayer();
        check(fixed.shift(full, 12).isEmpty() && full.ingredients() == 18 && full.crafts == 0 && full.resultSlot.stack.getCount() == 1,
            "Full player inventory leaves ingredients and result preview unchanged");
        Base partial = fixed.menu(); partial.input(18); partial.fillPlayer(); partial.slots.get(48).stack = new Stack(HEDGE, 63);
        fixed.shift(partial, 12);
        check(partial.output() == 64 && partial.ingredients() == 12 && partial.crafts == 1,
            "One free stack space accepts exactly one output and consumes one recipe");
        check(fixed.shift(partial, 12).isEmpty() && partial.output() == 64 && partial.ingredients() == 12 && partial.crafts == 1,
            "Exhausted partial capacity does not consume or duplicate further output");
        Base ordinaryInput = fixed.menu(); ordinaryInput.input(7);
        fixed.shift(ordinaryInput, 0);
        check(ordinaryInput.ingredients() == 0 && ordinaryInput.count(LEAVES, 13, 49) == 7 && ordinaryInput.crafts == 0,
            "Input-to-player shift transfers exactly the input stack without crafting");
        Base protectResult = fixed.menu(); protectResult.input(7); protectResult.fillPlayer();
        protectResult.resultSlot.stack = new Stack(LEAVES, 1);
        check(fixed.shift(protectResult, 0).isEmpty() && protectResult.ingredients() == 7 && protectResult.resultSlot.stack.getCount() == 1,
            "Input-to-player shift excludes result slot even when its preview matches the input");
        Base inward = fixed.menu(); inward.slots.get(48).stack = new Stack(LEAVES, 9);
        fixed.shift(inward, 48);
        check(inward.ingredients() == 9 && inward.count(LEAVES, 13, 49) == 0 && inward.crafts == 0 && inward.resultSlot.stack.getCount() == 1,
            "Player-to-input shift still ends before result slot and refreshes the recipe preview");
        Base blockedInput = fixed.menu();
        for (int i = 0; i < 12; i++) blockedInput.slots.get(i).stack = new Stack(FILLER, 64);
        blockedInput.slots.get(48).stack = new Stack(LEAVES, 9);
        check(fixed.shift(blockedInput, 48).isEmpty() && blockedInput.slots.get(48).stack.getCount() == 9 && blockedInput.resultSlot.stack.isEmpty(),
            "Full input inventory cannot receive player items through the result slot");
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("original furniture archive and output JSON required");
        byte[] raw = read(args[0], TARGET), hash = digest(raw);
        var processor = new WorkbenchShiftProvider.Processor();
        check(sha(raw).equals(WorkbenchShiftProvider.HASH), "Original native WorkbenchMenu matches reviewed hash");
        check(processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), false)), "Provider selects original WorkbenchMenu");
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), true)), "Provider ignores empty target");
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType("unrelated/Menu"), false)), "Provider ignores unrelated classes");
        check(processor.runsBefore().contains(ClassProcessorIds.MIXIN), "Provider runs before mixin processing");
        ClassNode original = node(raw), transformed = node(raw); var audit = new ArrayList<String>();
        check(apply(transformed, hash, audit) == ClassProcessor.ComputeFlags.COMPUTE_FRAMES && audit.size() == 1,
            "Successful rewrite requests fresh frames and emits one audit");
        var sizes = calls(transformed, "getContainerSize");
        check(sizes.size() == 4 && calls(transformed, "moveItemStackTo").size() == 3, "Native transfer and boundary call counts preserved");
        for (int i : new int[]{0, 2}) check(next(sizes.get(i)).getOpcode() == ICONST_1 && next(next(sizes.get(i))).getOpcode() == IADD,
            "Outbound destination starts after all inputs plus result slot: 13, call " + i);
        check(next(sizes.get(1)).getOpcode() == IF_ICMPGE, "Input-versus-player slot comparison remains native container size 12");
        check(next(sizes.get(3)).getOpcode() == ICONST_0 && next(next(sizes.get(3))) == calls(transformed, "moveItemStackTo").get(2),
            "Inbound destination end remains native container size 12 with forward iteration");
        // Recompute max stack before ASM verification, as requested by the production processor.
        ClassNode verified = node(bytes(transformed));
        for (var m : verified.methods) if ((m.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0) new Analyzer<>(new BasicVerifier()).analyze(verified.name, m);
        check(true, "ASM BasicVerifier accepts every actual transformed native method");
        byte[] baseRaw;
        try (var stream = WorkbenchShiftTest.class.getClassLoader().getResourceAsStream(MENU + ".class")) {
            if (stream == null) throw new IllegalStateException("Native menu class missing from runtime classpath");
            baseRaw = stream.readAllBytes();
        }
        check(sha(baseRaw).equals("04f5bf088c302ee29e778294c9dc16e9fe3d9991bf1d5307638e7ea6b5e9f348"),
            "Native AbstractContainerMenu transfer implementation matches reviewed hash");
        execution(fixture(original, node(baseRaw), "OriginalWorkbenchFixture"), fixture(transformed, node(baseRaw), "CorrectedWorkbenchFixture"));
        ClassNode unchanged = node(bytes(transformed));
        unchanged.methods.set(unchanged.methods.indexOf(quick(unchanged)), quick(node(raw)));
        check(Arrays.equals(bytes(original), bytes(unchanged)), "Every field and method outside quickMoveStack remains byte-identical, including ordinary crafting");
        byte[] wrongHash = hash.clone(); wrongHash[0] ^= 1;
        rejects(raw, wrongHash, n -> {}, "Changed native class hash rejected");
        rejects(raw, hash, n -> n.superName = "unrelated/Menu", "Changed superclass rejected");
        rejects(raw, hash, n -> n.methods.remove(quick(n)), "Missing transfer method rejected");
        rejects(raw, hash, n -> n.methods.add(quick(n)), "Duplicate transfer method rejected");
        rejects(raw, hash, n -> quick(n).access |= ACC_STATIC, "Static transfer method rejected");
        rejects(raw, hash, n -> calls(n, "moveItemStackTo").getFirst().owner = "unrelated/Menu", "Changed native transfer owner rejected");
        rejects(raw, hash, n -> calls(n, "getContainerSize").get(2).owner = "unrelated/Container", "Changed second outbound container owner rejected");
        rejects(raw, hash, n -> quick(n).instructions.insert(calls(n, "getContainerSize").getFirst(), new InsnNode(NOP)), "Changed outbound argument shape rejected");
        rejects(raw, hash, n -> WorkbenchShiftProvider.rewrite(n), "Repeated transformation rejected");
        var report = new LinkedHashMap<String, Object>(); report.put("status", "PASS"); report.put("checks", checks);
        report.put("workbenchClassSha256", sha(raw)); report.put("nativeMenuClassSha256", sha(baseRaw)); report.put("evidence", evidence);
        report.put("scope", "Actual native WorkbenchMenu.quickMoveStack and AbstractContainerMenu.moveItemStackTo bytecode, with item/slot data and recipe consumption supplied by isolated fixtures. Reproduces original duplication, tests both corrected outgoing boundaries, unchanged incoming boundary, empty/full/partial inventories and exact conservation. Ordinary methods are byte-identical. Full native menu, recipe and world integration is separate.");
        Path output = Path.of(args[1]); Files.createDirectories(output.toAbsolutePath().getParent());
        Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(report));
        System.out.println("PASS " + checks + " native Workbench transfer checks");
    }
}
