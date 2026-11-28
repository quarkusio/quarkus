package io.quarkus.hibernate.validator.test.kotlin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

import jakarta.ws.rs.GET;

import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.jboss.jandex.IndexView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import io.quarkus.hibernate.validator.deployment.kotlin.KotlinRestNotNullParameterDiscovery;
import kotlin.Metadata;
import kotlin.coroutines.Continuation;

public class KotlinRestNotNullParameterDiscoveryTest {

    @Nested
    class Kotlin {
        @Test
        void selectsNonNullParametersOfKotlinRestMethod() throws IOException {
            assertThat(discover(KotlinResource.class))
                    .contains(entry("KotlinResource#required", Set.of(0, 2)));
        }

        @Test
        void ignoresParameterWithExplicitJakartaNotNull() throws IOException {
            assertThat(discover(KotlinResource.class)).doesNotContainKey("KotlinResource#explicit");
        }

        @Test
        void ignoresMethodWithoutRestAnnotation() throws IOException {
            assertThat(discover(KotlinResource.class)).doesNotContainKey("KotlinResource#notRest");
        }

        @Test
        void ignoresContinuationParameterOfSuspendFunction() throws IOException {
            assertThat(discover(KotlinResource.class))
                    .contains(entry("KotlinResource#suspended", Set.of(0)));
        }

        @Test
        void selectsOnlyTheBaseMethodOfOverridingMethods() throws IOException {
            assertThat(discover(KotlinRestInterface.class, KotlinRestInterfaceResource.class,
                    KotlinRestInterfaceSubResource.class))
                    .containsExactly(entry("KotlinRestInterface#inherited", Set.of(0)));
        }

        @Test
        void ignoresMethodDeclaredInParallelToMethodOfTypeResolvedOutsideOfTheIndex() throws IOException {
            var index = Index.of(ParallelToJdkInterface.class, ParallelToJdkResource.class);
            var hierarchyIndex = Index.of(ParallelToJdkInterface.class, ParallelToJdkResource.class, Function.class);

            assertThat(discover(index, hierarchyIndex)).isEmpty();
        }

        @Test
        void selectMethodWhenSupertypeOfSubtypeDeclaresAnotherMethod() throws IOException {
            assertThat(discover(KotlinRestInterface.class, UnrelatedInterface.class, UnrelatedInterfaceResource.class))
                    .containsExactly(entry("KotlinRestInterface#inherited", Set.of(0)));
        }

        @Metadata
        static class KotlinResource {
            @GET
            public String required(@NotNull String first, String nullable, @NotNull String third) {
                return first;
            }

            @GET
            public String explicit(@NotNull @jakarta.validation.constraints.NotNull String name) {
                return name;
            }

            public String notRest(@NotNull String name) {
                return name;
            }

            @GET
            public Object suspended(@NotNull String name, @NotNull Continuation<? super String> continuation) {
                return name;
            }
        }

        @Metadata
        interface KotlinRestInterface {

            @GET
            String inherited(@NotNull String name);
        }

        @Metadata
        static class KotlinRestInterfaceResource implements KotlinRestInterface {

            @Override
            public String inherited(@NotNull String name) {
                return name;
            }
        }

        @Metadata
        static class KotlinRestInterfaceSubResource extends KotlinRestInterfaceResource {

            @GET
            @Override
            public String inherited(@NotNull String name) {
                return name;
            }
        }

        @Metadata
        interface ParallelToJdkInterface {
            @GET
            String apply(@NotNull String name);
        }

        static class ParallelToJdkResource implements ParallelToJdkInterface, Function<String, String> {

            @Override
            public String apply(@NotNull String name) {
                return name;
            }
        }

        interface UnrelatedInterface {
            String inherited(int count);
        }

        @Metadata
        static class UnrelatedInterfaceResource implements KotlinRestInterface, UnrelatedInterface {

            @Override
            public String inherited(@NotNull String name) {
                return name;
            }

            @Override
            public String inherited(int count) {
                return String.valueOf(count);
            }
        }
    }

    @Nested
    class ParallelClasses {

        @Test
        void ignoresMethodsDeclaredInParallelTypesHavingCommonSubtype() throws IOException {
            assertThat(discover(FirstParallelInterface.class, SecondParallelInterface.class, ParallelInterfacesResource.class))
                    .isEmpty();
        }

        @Test
        void selectsMethodsDeclaredInUnrelatedTypesWithoutCommonSubtype() throws IOException {
            assertThat(discover(FirstParallelInterface.class, SecondParallelInterface.class))
                    .containsExactly(
                            entry("FirstParallelInterface#parallel", Set.of(0)),
                            entry("SecondParallelInterface#parallel", Set.of(0)));
        }

        @Test
        void ignoresMethodDeclaredInParallelToGenericMethod() throws IOException {
            assertThat(
                    discover(ParallelToGenericInterface.class, GenericParallelInterface.class, ParallelToGenericResource.class))
                    .isEmpty();
        }

        @Metadata
        interface FirstParallelInterface {

            @GET
            String parallel(@NotNull String name);
        }

        @Metadata
        interface SecondParallelInterface {

            @GET
            String parallel(@NotNull String name);
        }

        @Metadata
        static class ParallelInterfacesResource implements FirstParallelInterface, SecondParallelInterface {

            @GET
            @Override
            public String parallel(@NotNull String name) {
                return name;
            }
        }

        @Metadata
        interface ParallelToGenericInterface {
            @GET
            String parallelToGeneric(@NotNull String name);
        }

        interface GenericParallelInterface<T> {
            String parallelToGeneric(T value);
        }

        @Metadata
        static class ParallelToGenericResource implements ParallelToGenericInterface, GenericParallelInterface<String> {

            @Override
            public String parallelToGeneric(@NotNull String name) {
                return name;
            }
        }
    }

    @Nested
    class JavaClasses {
        @Test
        void ignoresJavaClass() throws IOException {
            assertThat(discover(JavaResource.class)).isEmpty();
        }

        @Test
        void ignoresOverrideOfJavaMethod() throws IOException {
            assertThat(discover(JavaInterface.class, JavaInterfaceResource.class)).isEmpty();
        }

        @Test
        void ignoresOverrideOfGenericMethod() throws IOException {
            assertThat(discover(GenericInterface.class, GenericInterfaceResource.class)).isEmpty();
        }

        @Test
        void ignoresOverrideOfMethodDeclaredByTypeResolvedOutsideOfTheIndex() throws IOException {
            Index index = Index.of(JdkInterfaceResource.class);
            Index hierarchyIndex = Index.of(JdkInterfaceResource.class, Function.class);

            assertThat(discover(index, hierarchyIndex)).isEmpty();
        }

        @Test
        void ignoresMethodWhenSupertypeCannotBeResolved() throws IOException {
            // java.util.function.Function is unknown: we cannot tell whether apply() is an override
            assertThat(discover(JdkInterfaceResource.class)).isEmpty();
        }

        static class JavaResource {
            @GET
            public String get(@NotNull String name) {
                return name;
            }
        }

        interface JavaInterface {
            String inheritedFromJava(String name);
        }

        @Metadata
        static class JavaInterfaceResource implements JavaInterface {

            @GET
            @Override
            public String inheritedFromJava(@NotNull String name) {
                return name;
            }
        }

        @Metadata
        interface GenericInterface<T> {

            String generic(T value);
        }

        @Metadata
        static class GenericInterfaceResource implements GenericInterface<String> {

            @GET
            @Override
            public String generic(@NotNull String value) {
                return value;
            }
        }

        @Metadata
        static class JdkInterfaceResource implements Function<String, String> {

            @GET
            @Override
            public String apply(@NotNull String name) {
                return name;
            }
        }
    }

    private static Map<String, Set<Integer>> discover(Class<?>... classes) throws IOException {
        var index = Index.of(classes);
        return discover(index, index);
    }

    private static Map<String, Set<Integer>> discover(IndexView index, IndexView hierarchyIndex) {
        var result = new TreeMap<String, Set<Integer>>();
        var discovery = new KotlinRestNotNullParameterDiscovery(index, hierarchyIndex, Set.of(DotName.createSimple(GET.class)));
        for (var parameters : discovery.discover()) {
            result.put(parameters.method().declaringClass().name().local() + "#" + parameters.method().name(),
                    parameters.positions());
        }
        return result;
    }
}
