package io.quarkus.vertx.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.classfile.ClassFile;
import io.smallrye.classfile.CodeModel;
import io.smallrye.classfile.instruction.InvokeDynamicInstruction;
import io.vertx.core.Vertx;

/**
 * The Vert.x classes that spin lambdas while Vert.x starts are rewritten: the application runs them without a
 * call site left for the lambda metafactory, with the classes generated in place of the lambdas.
 */
public class MaterializedLambdasTest {

    private static final List<String> REWRITTEN = List.of(
            "io.vertx.core.internal.ServiceResource$Start",
            "io.vertx.core.internal.threadchecker.BlockedThreadChecker$1",
            "io.vertx.core.spi.ExecutorServiceFactory",
            "io.vertx.core.http.impl.tcp.TcpHttpServer");

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication();

    @Inject
    Vertx vertx;

    @Test
    public void lambdasAreMaterialized() throws Exception {
        // Vert.x started, through the rewritten classes
        assertThat(vertx).isNotNull();

        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        for (String className : REWRITTEN) {
            Class<?> host = Class.forName(className, false, classLoader);
            assertThat(metafactoryCallSites(classLoader, className)).as("lambda call sites left in " + className).isZero();

            Class<?> generated = Class.forName(className + "$QuarkusLambda$0", false, classLoader);
            assertThat(generated.isHidden()).as(generated.getName() + " is hidden").isFalse();
            assertThat(generated.getPackage()).isEqualTo(host.getPackage());
            assertThat(generated.getInterfaces()).as("interfaces of " + generated.getName()).isNotEmpty();
        }
    }

    private static long metafactoryCallSites(ClassLoader classLoader, String className) throws IOException {
        try (InputStream in = classLoader.getResourceAsStream(className.replace('.', '/') + ".class")) {
            return ClassFile.of().parse(in.readAllBytes()).methods().stream()
                    .flatMap(method -> method.code().stream())
                    .flatMap(CodeModel::elementStream)
                    .filter(element -> element instanceof InvokeDynamicInstruction indy
                            && indy.bootstrapMethod().owner().descriptorString()
                                    .equals("Ljava/lang/invoke/LambdaMetafactory;"))
                    .count();
        }
    }
}
