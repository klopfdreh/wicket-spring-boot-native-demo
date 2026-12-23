package wicket.tests.aot;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportRuntimeHints;

import java.util.List;

@Configuration
@ImportRuntimeHints(WicketAotRuntimeHints.class)
public class WicketAotRuntimeHints implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(@NonNull RuntimeHints hints, @Nullable ClassLoader classLoader) {
        JarScanningRuntimeHintsRegistrarHelper jarScanningRuntimeHintsRegistrarHelper = new JarScanningRuntimeHintsRegistrarHelper(hints,classLoader);
        jarScanningRuntimeHintsRegistrarHelper.registerJarClasspathResourcesAndClasses(
                List.of("org/apache/wicket"),
                List.of(JarScanningRuntimeHintsRegistrarHelper.NOOP_EXTENSION)
        );
        jarScanningRuntimeHintsRegistrarHelper.registerCompileClasspathDirectoryResourcesAndClasses(
                "target/classes",
                List.of(".html")
        );
    }
}
