package wicket.tests.aot;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.TypeReference;
import org.springframework.util.Assert;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Array;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.regex.Pattern;

/**
 * The JarScanningRuntimeHintsRegistrarHelper is used to scan all JAR files in the classpath and register relevant resources and classes for native image compilation.
 */
//noinspection unused
@SuppressWarnings({"unused", "UnusedReturnValue"})
public class JarScanningRuntimeHintsRegistrarHelper {

    private static final Logger log = LoggerFactory.getLogger(JarScanningRuntimeHintsRegistrarHelper.class);

    private final RuntimeHints hints;

    private final ClassLoader classLoader;

    public static final String NOOP_EXTENSION = "<NOOP>";

    public JarScanningRuntimeHintsRegistrarHelper(@NonNull RuntimeHints hints, ClassLoader classLoader) {
        this.hints = hints;
        this.classLoader = classLoader;
    }

    /**
     * Scans a targetPath directory recursively and registers all relevant resources and classes for native image compilation.
     *
     * @param targetPathString        the targetPath directory as String to scan recursively
     * @param resourceExtensionsRegex the list of resource file extension regex to register
     * @return the current instance of JarScanningRuntimeHintsRegistrarHelper for method chaining
     */
    public JarScanningRuntimeHintsRegistrarHelper registerCompileClasspathDirectoryResourcesAndClasses(String targetPathString, Collection<String> resourceExtensionsRegex) {
        Path targetPath = Path.of(targetPathString);

        if (!Files.isDirectory(targetPath)) {
            log.warn("Classpath directory does not exist or is not a directory: {}", targetPath);
            return this;
        }

        try (var pathToWalk = Files.walk(targetPath)) {
            pathToWalk.filter(Files::isRegularFile).forEach(path -> {
                String entryName = path
                        .toString()
                        .replace(File.separatorChar, '/')
                        .replaceFirst("target/(test-)?classes/", "");

                if (shouldRegisterAsResource(entryName, List.of(), resourceExtensionsRegex)) {
                    registerResource(entryName);
                }

                if (shouldRegisterAsClass(entryName, List.of())) {
                    registerClassForReflection(entryName, List.of());
                }
            });
        } catch (IOException e) {
            log.warn("Error while reading classpath directory: {}", targetPath, e);
        }

        return this;
    }

    /**
     * Scans all JAR files in the classpath and registers relevant resources and classes for native image compilation.
     *
     * @param packagesToScan          the list of packages to scan
     * @param resourceExtensionsRegex the list of resource file extensions to register
     * @return the current instance of JarScanningRuntimeHintsRegistrarHelper for method chaining
     *
     */
    public JarScanningRuntimeHintsRegistrarHelper registerJarClasspathResourcesAndClasses(Collection<String> packagesToScan, Collection<String> resourceExtensionsRegex) {
        Assert.state(!packagesToScan.isEmpty(), "packagesToScan must be not empty");

        String classPath = System.getProperty("java.class.path");
        String[] classpathEntries = classPath.split(File.pathSeparator);

        Arrays.stream(classpathEntries).filter(entry -> entry.endsWith(".jar")).forEach(jarPath -> processJarFile(jarPath, packagesToScan, resourceExtensionsRegex));
        return this;
    }

    /**
     * Processes a single JAR file and registers all relevant resources and classes.
     *
     * @param jarPath                 the path to the JAR file
     * @param packagesToScan          the list of packages to scan
     * @param resourceExtensionsRegex the list of resource file extension regex to register
     */
    private void processJarFile(String jarPath, Collection<String> packagesToScan, Collection<String> resourceExtensionsRegex) {
        try (JarInputStream jarInputStream = new JarInputStream(Files.newInputStream(Path.of(jarPath)))) {
            JarEntry entry;
            while ((entry = jarInputStream.getNextJarEntry()) != null) {
                String entryName = entry.getName();

                if (shouldRegisterAsResource(entryName, packagesToScan, resourceExtensionsRegex)) {
                    registerResource(entryName);
                }

                if (shouldRegisterAsClass(entryName, packagesToScan)) {
                    registerClassForReflection(entryName, packagesToScan);
                }
            }
        } catch (IOException e) {
            log.warn("Error while reading jar file: {}", jarPath, e);
        }
    }

    /**
     * Checks whether a JAR entry should be registered as a resource.
     *
     * @param entryName               the name of the JAR entry
     * @param packagesToScan          the list of packages to scan
     * @param resourceExtensionsRegex the list of resource file extension regex to register
     * @return true if the resource should be registered
     */
    private boolean shouldRegisterAsResource(String entryName, Collection<String> packagesToScan, Collection<String> resourceExtensionsRegex) {
        return !entryName.contains("package-info")
                && !resourceExtensionsRegex.isEmpty()
                && resourceExtensionsRegex.stream().anyMatch(regex -> Pattern.compile(regex + "$").matcher(entryName).find())
                && (packagesToScan.isEmpty() || packagesToScan.stream().anyMatch(entryName::startsWith));
    }

    /**
     * Registers a resource in the RuntimeHints.
     *
     * @param entryName the name of the resource to register
     * @return the current instance of JarScanningRuntimeHintsRegistrarHelper for method chaining
     */
    public JarScanningRuntimeHintsRegistrarHelper registerResource(String entryName) {
        log.info("Registered resource {}.", entryName);
        hints.resources().registerPattern(entryName);
        return this;
    }

    /**
     * Checks whether a JAR entry should be registered as a class for reflection and serialization.
     *
     * @param entryName      the name of the JAR entry
     * @param packagesToScan the list of packages to scan
     * @return true if the class should be registered
     */
    private boolean shouldRegisterAsClass(String entryName, Collection<String> packagesToScan) {
        return !entryName.contains("package-info") && entryName.endsWith(".class") && (packagesToScan.isEmpty() || packagesToScan.stream().anyMatch(entryName::startsWith));
    }

    /**
     * Registers a class for reflection and serialization.
     * For Hibernate classes (without inner classes), the array variants are additionally registered.
     *
     * @param entryName      the name of the class entry in the JAR
     * @param packagesToScan the list of packages to scan
     */
    private void registerClassForReflection(String entryName, Collection<String> packagesToScan) {
        String className = convertEntryNameToClassName(entryName);
        log.info("Registered class {} for reflections and serialization.", className);
        hints.reflection().registerType(TypeReference.of(className), MemberCategory.values());
        if (shouldRegisterArrayClass(entryName, packagesToScan)) {
            registerArrayClass(className);
        }
    }

    /**
     * Converts a JAR entry name into a fully qualified class name.
     *
     * @param entryName the JAR entry name (e.g., "org/hibernate/Foo.class")
     * @return the fully qualified class name (e.g., "org.hibernate.Foo")
     */
    private String convertEntryNameToClassName(String entryName) {
        String className = entryName.replace('/', '.');
        return className.substring(0, className.length() - 6); // remove ".class"
    }

    /**
     * Checks whether the array variant should be additionally registered for a class.
     *
     * @param entryName      the name of the JAR entry
     * @param packagesToScan the list of packages to scan
     * @return true if the array class should be registered
     */
    private boolean shouldRegisterArrayClass(String entryName, Collection<String> packagesToScan) {
        return !entryName.contains("$") && (packagesToScan.isEmpty() || packagesToScan.stream().anyMatch(entryName::startsWith));
    }

    /**
     * Registers the array variant of a class for reflection and serialization.
     *
     * @param className   the fully qualified class name
     */
    private void registerArrayClass(String className) {
        try {
            log.info("Registered array class {} for reflections and serialization.", className);
            Class<?> elementClass = Class.forName(className, false, classLoader);
            Class<?> arrayClass = Array.newInstance(elementClass, 0).getClass();
            hints.reflection().registerType(TypeReference.of(arrayClass), MemberCategory.values());
        } catch (NoClassDefFoundError | ClassNotFoundException e) {
            log.warn("Class not found for array class registration: {}", className, e);
        }
    }

    /**
     * Registers a model class for reflection and serialization.
     *
     * @param clazz the model class to register
     * @return the current instance of JarScanningRuntimeHintsRegistrarHelper for method chaining
     */
    public JarScanningRuntimeHintsRegistrarHelper registerSingleClassForReflection(Class<?> clazz) {
        hints.reflection().registerType(TypeReference.of(clazz), hint -> hint.withMembers(MemberCategory.values()));
        return this;
    }
}