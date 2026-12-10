package redegs.engine.engine.system.component;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Finds every {@link ComponentMeta} class under the given packages and loads it, so its static block
 * registers it with {@link ComponentRegistry}. Works for class folders and jars, across all classpath
 * entries (core, game and editor modules each have their own).
 */
public final class ComponentBootstrapper {
    private ComponentBootstrapper() {}

    public static void scanAndRegister() {
        scanAndRegister("redegs");
    }

    public static void scanAndRegister(String... packages) {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        for (String packageName : packages) {
            String path = packageName.replace('.', '/');
            try {
                Enumeration<URL> roots = classLoader.getResources(path);
                while (roots.hasMoreElements()) {
                    URL root = roots.nextElement();
                    if ("file".equals(root.getProtocol())) {
                        scanDirectory(new File(root.toURI()), packageName, classLoader);
                    } else if ("jar".equals(root.getProtocol())) {
                        scanJar(root, path, classLoader);
                    }
                }
            } catch (Exception e) {
                System.err.println("ComponentBootstrapper: scan of " + packageName + " failed: " + e);
            }
        }
    }

    private static void scanDirectory(File directory, String packageName, ClassLoader classLoader) {
        File[] files = directory.listFiles();
        if (files == null) return;

        for (File file : files) {
            if (file.isDirectory()) {
                scanDirectory(file, packageName + "." + file.getName(), classLoader);
            } else if (file.getName().endsWith(".class")) {
                String className = packageName + "." + file.getName().substring(0, file.getName().length() - 6);
                try (InputStream in = new java.io.FileInputStream(file)) {
                    consider(className, in, classLoader);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static void scanJar(URL root, String path, ClassLoader classLoader) throws IOException {
        JarURLConnection connection = (JarURLConnection) root.openConnection();
        connection.setUseCaches(false);
        try (JarFile jar = connection.getJarFile()) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith(path + "/") || !name.endsWith(".class")) continue;
                String className = name.substring(0, name.length() - 6).replace('/', '.');
                try (InputStream in = jar.getInputStream(entry)) {
                    consider(className, in, classLoader);
                }
            }
        }
    }

    /** Loads the class only if its bytecode mentions ComponentMeta (avoids initialising unrelated classes). */
    private static void consider(String className, InputStream bytecode, ClassLoader classLoader) throws IOException {
        if (!new String(bytecode.readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1).contains("ComponentMeta")) return;
        try {
            Class<?> c = Class.forName(className, true, classLoader);
            if (c.isAnnotationPresent(ComponentMeta.class)) {
                System.out.println("ComponentBootstrapper: registered " + className);
            }
        } catch (Exception | LinkageError e) {
            // skip anything that fails to load; other classes may have unsatisfied dependencies
        }
    }
}
