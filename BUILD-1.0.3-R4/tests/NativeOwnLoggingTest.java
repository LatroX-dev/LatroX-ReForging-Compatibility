import java.lang.module.*;
import java.nio.file.*;
import java.util.*;

public final class NativeOwnLoggingTest {
    public static void main(String[] args) throws Exception {
        if (args[0].equals("BASELINE")) {
            System.getLogger("ReForgingLoggingProbe").log(System.Logger.Level.INFO,"REFORGING_JDK_INFO_ROUTE_PROBE");
            return;
        }
        var finder = ModuleFinder.of(Path.of(args[0]));
        Set<String> names = new HashSet<>();
        for (var module : finder.findAll()) names.add(module.descriptor().name());
        var config = ModuleLayer.boot().configuration().resolve(finder, ModuleFinder.of(), names);
        var layer = ModuleLayer.boot().defineModulesWithOneLoader(config, NativeOwnLoggingTest.class.getClassLoader());
        var loader = layer.findLoader(names.iterator().next());
        Class.forName("net.latrox.reforging.loggingtest.OwnLoggerProbe",true,loader).getMethod("run").invoke(null);
        System.out.println("PASS native early JPMS module can log INFO/WARN/ERROR through SLF4J");
    }
}
