package io.quarkus.arc.test.forkjoin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.ServiceLoader;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class CommonPoolClassLoaderTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root
                    .addClasses(CommonPoolClassLoaderTest.class, Greeter.class, AppGreeter.class)
                    .addAsResource(new StringAsset(AppGreeter.class.getName()),
                            "META-INF/services/" + Greeter.class.getName()))
            .setAllowTestClassOutsideDeployment(true);

    @Test
    void commonPoolTasksUseTheApplicationClassLoader() {
        ClassLoader applicationClassLoader = Thread.currentThread().getContextClassLoader();

        List<ClassLoader> seen = IntStream.range(0, 100)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> Thread.currentThread().getContextClassLoader()))
                .toList()
                .stream()
                .map(CompletableFuture::join)
                .toList();

        assertThat(seen).as("context class loader seen by common pool tasks").containsOnly(applicationClassLoader);
    }

    @Test
    void commonPoolTasksCanLoadServicesFromTheApplication() {
        String greeting = CompletableFuture
                .supplyAsync(() -> ServiceLoader.load(Greeter.class).findFirst().map(Greeter::greet).orElse("not found"))
                .join();

        assertThat(greeting).isEqualTo("hello");
    }

    public interface Greeter {
        String greet();
    }

    public static class AppGreeter implements Greeter {
        @Override
        public String greet() {
            return "hello";
        }
    }
}
