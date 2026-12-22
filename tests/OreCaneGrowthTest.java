import java.lang.reflect.Proxy;
import net.latrox.reforging.resourcecompat.OreCaneGrowth;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/** Exercise the compiled age calculation without starting a Minecraft world. */
public final class OreCaneGrowthTest {
    private static RandomSource fixedRoll(int roll) {
        return (RandomSource) Proxy.newProxyInstance(RandomSource.class.getClassLoader(),
                new Class<?>[]{RandomSource.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("nextInt") || !Integer.valueOf(3).equals(args[0])) {
                        throw new AssertionError("Unexpected random call " + method);
                    }
                    return roll;
                });
    }

    private static void checkAges(BlockPos pos) {
        int[] steps = new int[3];
        for (int roll = 0; roll < steps.length; roll++) {
            RandomSource random = fixedRoll(roll);
            for (int age = 0; age <= 15; age++) {
                int input = OreCaneGrowth.inputAge(age, null, null, pos, random);
                int expected = switch (age) {
                    case 11 -> roll == 0 ? 15 : 14;
                    case 12 -> roll < 2 ? 15 : 14;
                    case 13, 14, 15 -> 15;
                    default -> age + 2;
                };
                assert input == expected : "age " + age + ", roll " + roll;
                assert OreCaneGrowth.inputAge(age, null, null, pos.above(), null) == age;
            }
            int age = 0;
            do {
                if (++steps[roll] > 6) throw new AssertionError("Growth stalled");
                age = OreCaneGrowth.inputAge(age, null, null, pos, random) + 1;
            } while (age < 16);
        }
        assert steps[0] == 5 && steps[1] == 5 && steps[2] == 6;
    }

    public static void main(String[] args) throws Exception {
        // Bind a single selection without constructing a live ServerLevel or an ore block.
        var type = OreCaneGrowth.class;
        var selection = Class.forName(type.getName() + "$Selection")
                .getDeclaredConstructor(BlockState.class, ServerLevel.class, BlockPos.class);
        selection.setAccessible(true);
        var field = type.getDeclaredField("NATURAL");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        var key = (ScopedValue<Object>) field.get(null);
        BlockPos pos = new BlockPos(5, 64, 3);
        Object value = selection.newInstance(null, null, pos);
        ScopedValue.where(key, value).run(() -> checkAges(pos));
        for (int age = 0; age <= 15; age++) {
            assert OreCaneGrowth.inputAge(age, null, null, pos, null) == age;
        }
        System.out.println("Verified 16 ages, three rolls each, unrelated positions and unbound calls.");
    }
}
