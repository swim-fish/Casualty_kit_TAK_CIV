package io.github.vipersq.casualtykit.atak;

import android.content.Context;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.runners.BlockJUnit4ClassRunner;
import org.junit.runners.model.InitializationError;

import dalvik.system.PathClassLoader;

/**
 * Runs a test class together with the classes of the installed plugin.
 *
 * <p>The test APK is loaded beside ATAK, which knows nothing of the plugin's classes. A copy of them
 * in the test APK would be found by ATAK before the plugin's own, so the plugin would run on the
 * copy. Instead this loader takes everything of the plugin's package from the plugin's APK and the
 * test APK, and all else from ATAK. The classes are those of the installed build, but apart from
 * the ones ATAK loaded: their static state is the test's own.
 */
public final class InPlugin extends BlockJUnit4ClassRunner {
    private static ClassLoader loader;

    public InPlugin(Class<?> test) throws InitializationError { super(beside(test)); }

    private static synchronized Class<?> beside(Class<?> test) throws InitializationError {
        try {
            if (loader == null) {
                Context atak = InstrumentationRegistry.getInstrumentation().getTargetContext();
                String plugin = atak.getPackageManager().getApplicationInfo(InAtak.PLUGIN, 0).sourceDir;
                String tests = InstrumentationRegistry.getInstrumentation().getContext().getApplicationInfo().sourceDir;
                loader = new Loader(plugin + ":" + tests, InPlugin.class.getClassLoader());
            }
            return loader.loadClass(test.getName());
        } catch (Exception e) {
            throw new InitializationError(e);
        }
    }

    private static final class Loader extends PathClassLoader {
        Loader(String path, ClassLoader parent) { super(path, parent); }

        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith("io.github.vipersq.casualtykit.")) return super.loadClass(name, resolve);
            synchronized (this) {
                Class<?> c = findLoadedClass(name);
                return c != null ? c : findClass(name);
            }
        }
    }
}
