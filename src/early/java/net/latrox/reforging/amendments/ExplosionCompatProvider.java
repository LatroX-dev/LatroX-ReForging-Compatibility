package net.latrox.reforging.amendments;

import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

/** Resolves the NeoForge-added hurtEntities overload before Mixin reads Amendments. */
public final class ExplosionCompatProvider implements ClassProcessorProvider {
    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new ExplosionSelectorProcessor());
        collector.add(new CanvasSignCompatProcessor());
    }

    public static final class ExplosionSelectorProcessor implements ClassProcessor {
        public static final String TARGET = "net/mehvahdjukaar/amendments/mixins/ExplosionMixin";
        public static final String EXPECTED_SHA256 = "f889991a1de5939eeaeda9a5074a4286704f6e75a511e04601994dd8670e0d5b";
        public static final String REVIEWED_302_SHA256 = "831823eb66acc90b93dbfb44e12b1637642edf337071f68c80d3f344172d94fd";
        public static final String QUALIFIED_METHOD = "hurtEntities(Ljava/util/List;)V";
        private static final Map<String,String> HOOKS = Map.of(
            "amendments$HurtWithContext", "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;",
            "amendments$cancelKnockback", "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;"
        );

        @Override public ProcessorName name() { return new ProcessorName("reforging", "amendments_explosion_selectors"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            String hash = HexFormat.of().formatHex(context.initialSha256());
            if (!Set.of(EXPECTED_SHA256, REVIEWED_302_SHA256).contains(hash)) {
                throw new IllegalStateException("ReForging Amendments explosion fix was built for a different ExplosionMixin. "
                    + "Review/remove this version-specific compatibility library after updating Amendments; received SHA256 " + hash);
            }
            rewrite(context.node());
            context.audit("Qualified two Amendments explosion selectors for NeoForge's List overload");
            org.slf4j.LoggerFactory.getLogger("ReForgingAmendmentsCompat").info(
                "[REFORGING] Corrected Amendments explosion damage/knockback selectors to hurtEntities(List); original JAR unchanged.");
            return ComputeFlags.SIMPLE_REWRITE;
        }

        public static void rewrite(ClassNode node) {
            if (!TARGET.equals(node.name)) throw new IllegalArgumentException("Unexpected mixin target " + node.name);
            int changed = 0;
            for (var method : node.methods) {
                String annotationType = HOOKS.get(method.name);
                if (annotationType == null) continue;
                AnnotationNode injection = null;
                if (method.visibleAnnotations != null) {
                    for (var annotation : method.visibleAnnotations) {
                        if (annotationType.equals(annotation.desc)) {
                            if (injection != null) throw new IllegalStateException("Duplicate injector annotation on " + method.name);
                            injection = annotation;
                        }
                    }
                }
                if (injection == null) throw new IllegalStateException("Missing expected injector annotation on " + method.name);
                boolean found = false;
                for (int i=0; i<injection.values.size(); i+=2) {
                    if (!"method".equals(injection.values.get(i))) continue;
                    // 3.0.2 changes only these two selector strings to wildcard overload
                    // matching; the reviewed handler bodies and invoke targets are identical.
                    if (found || !(List.of("hurtEntities").equals(injection.values.get(i+1))
                            || List.of("hurtEntities*").equals(injection.values.get(i+1)))) {
                        throw new IllegalStateException("Unexpected selector on " + method.name);
                    }
                    injection.values.set(i+1, List.of(QUALIFIED_METHOD));
                    found = true;
                }
                if (!found) throw new IllegalStateException("Missing method selector on " + method.name);
                changed++;
            }
            if (changed != 2) throw new IllegalStateException("Expected exactly two corrected explosion selectors, found " + changed);
        }
    }
}
