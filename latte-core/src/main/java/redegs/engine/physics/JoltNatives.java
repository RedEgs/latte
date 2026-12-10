package redegs.engine.physics;

import com.github.stephengold.joltjni.Jolt;
import com.github.stephengold.joltjni.JoltPhysicsObject;
import com.github.stephengold.joltjni.NativeLibraryLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Loads the Jolt native library (shipped inside jolt-jni-Windows64-*-ReleaseSp.jar) and initialises Jolt once.
 * jolt-jni only accepts an absolute path, so the DLL is copied out of the jar to a per-version temp folder first.
 */
public final class JoltNatives {
    private static final String RESOURCE = "windows/x86-64/com/github/stephengold/joltjni.dll";
    private static boolean loaded = false;

    private JoltNatives() {}

    public static synchronized void load() {
        if (loaded) return;

        Path dll = extract();
        if (!NativeLibraryLoader.loadLibrary(dll.toAbsolutePath().toString())) {
            throw new IllegalStateException("Could not load Jolt native library from " + dll);
        }

        Jolt.registerDefaultAllocator();
        Jolt.installDefaultAssertCallback();
        Jolt.installDefaultTraceCallback();
        if (!Jolt.newFactory()) throw new IllegalStateException("Jolt factory already exists");
        Jolt.registerTypes();
        // Free native objects automatically once their Java wrappers are garbage collected.
        JoltPhysicsObject.startCleaner();

        loaded = true;
        System.out.println("(Physics) Jolt " + Jolt.versionString() + " loaded (" + Jolt.buildType() + ")");
    }

    private static Path extract() {
        try (InputStream in = JoltNatives.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Jolt native library not on the classpath (" + RESOURCE
                        + "). Is jolt-jni-Windows64-*-ReleaseSp.jar in jars/?");
            }
            Path dir = Path.of(System.getProperty("java.io.tmpdir"), "latte-natives", "jolt-" + versionTag());
            Files.createDirectories(dir);
            Path dll = dir.resolve("joltjni.dll");
            // A copy already loaded by another running instance is locked on Windows; reuse it if present.
            if (!Files.exists(dll)) {
                Path tmp = Files.createTempFile(dir, "joltjni", ".tmp");
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                try {
                    Files.move(tmp, dll, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException raced) {
                    Files.deleteIfExists(tmp); // another instance extracted it first
                }
            }
            return dll;
        } catch (IOException e) {
            throw new IllegalStateException("Could not extract the Jolt native library", e);
        }
    }

    /** Distinguishes jolt-jni versions so an upgrade never loads a stale DLL. */
    private static String versionTag() {
        String jar = JoltNatives.class.getClassLoader().getResource(RESOURCE).toString();
        int at = jar.indexOf("jolt-jni-Windows64-");
        if (at < 0) return "dev";
        int end = jar.indexOf(".jar", at);
        return jar.substring(at + "jolt-jni-Windows64-".length(), end < 0 ? jar.length() : end);
    }
}
