package net.latrox.reforging.platformlog;

import java.io.IOException;
import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;
import net.fabricmc.loader.impl.util.log.LogHandler;
import net.fabricmc.loader.impl.util.log.LogLevel;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;

/** Finish the original loader's logging handoff before FML closes its library loader. */
public final class FabricLogBridge {
    private static final String PREFIX = "net/fabricmc/loader/impl/util/log/";
    private static final Map<String, String> HASHES = Map.of(
        "Log", "0cf001160d99d426a2616ece4a316790d6e457fb729f22e6c9c2ee01158df848",
        "LogHandler", "1a96c4362fcfb2cb917c556eceece3c777f805c95ab60d714e532414e79cb272",
        "LogCategory", "6179eb4e701453ae919f82ee11dd5993d3bc5b77bbba61854c82186ab3c8fa27",
        "LogLevel", "9c74c2b04235cead4ca278894e7ece73133d9037ecc20de4de963af323c53206",
        "BuiltinLogHandler", "8ea4f791c5b03567b6641a1276d136ec52d0d0451a623c7ef7724c316940c39b",
        "BuiltinLogHandler$ShutdownHook", "b21c8d6a5954b2b876fe61cbe4299e39a5c467747e149797e2e5ec06704da0d5");

    private FabricLogBridge() {}

    public static boolean install() {
        return install(new ForwardingHandler());
    }

    static boolean install(LogHandler replacement) {
        verifyOriginals();
        try {
            Field field = Log.class.getDeclaredField("handler");
            field.setAccessible(true);
            synchronized (Log.class) {
                Object current = field.get(null);
                if (!current.getClass().getName().equals(PREFIX.replace('/', '.') + "BuiltinLogHandler")) {
                    return false; // Another real backend already owns the handoff.
                }
                // Native init replays every buffered entry and calls the old handler's close(),
                // which removes its own JVM shutdown hook. No message or exception is filtered.
                Log.init(replacement);
                return true;
            }
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Cannot inspect verified Fabric loader log backend", exception);
        }
    }

    private static void verifyOriginals() {
        ClassLoader loader = Log.class.getClassLoader();
        for (var entry : HASHES.entrySet()) {
            String resource = PREFIX + entry.getKey() + ".class";
            try (var input = loader.getResourceAsStream(resource)) {
                if (input == null) throw new IOException("Missing " + resource);
                String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes()));
                if (!actual.equals(entry.getValue())) throw new IllegalStateException("Unsupported original loader class: " + resource);
            } catch (IOException | java.security.NoSuchAlgorithmException exception) {
                throw new IllegalStateException("Cannot verify original loader class: " + resource, exception);
            }
        }
    }

    static final class ForwardingHandler implements LogHandler {
        static Level level(LogLevel level) {
            return switch (level) {
                case ERROR -> Level.ERROR;
                case WARN -> Level.WARN;
                case INFO -> Level.INFO;
                case DEBUG -> Level.DEBUG;
                case TRACE -> Level.TRACE;
            };
        }

        public void log(long time, LogLevel level, LogCategory category, String message,
                        Throwable exception, boolean fromReplay, boolean wasSuppressed) {
            // Replay is deliberately forwarded too, including previously buffered exceptions.
            LogManager.getLogger(category.toString()).log(level(level), message, exception);
        }

        public boolean shouldLog(LogLevel level, LogCategory category) {
            return LogManager.getLogger(category.toString()).isEnabled(level(level));
        }

        public void close() {
            // NeoForge owns the shared logging backend and its shutdown.
        }
    }
}
