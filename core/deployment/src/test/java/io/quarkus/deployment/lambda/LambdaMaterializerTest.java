package io.quarkus.deployment.lambda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntBinaryOperator;
import java.util.function.IntFunction;
import java.util.function.IntToLongFunction;
import java.util.function.LongFunction;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;

import org.junit.jupiter.api.Test;

import io.quarkus.deployment.util.IoUtil;
import io.smallrye.classfile.ClassFile;
import io.smallrye.classfile.ClassHierarchyResolver;
import io.smallrye.classfile.CodeModel;
import io.smallrye.classfile.instruction.InvokeDynamicInstruction;

/**
 * Rewrites the fixtures, loads the rewritten classes in a class loader of their own and checks they behave like
 * the originals, lambda by lambda.
 */
public class LambdaMaterializerTest {

    /** A class with every kind of lambda and method reference the rewrite handles. */
    public static class Fixture {
        private int count;
        final int field = 100;

        public static Supplier<String> constant() {
            return () -> "constant";
        }

        public Function<Integer, Integer> addTo(int base) {
            return x -> x + base + field;
        }

        public static Function<String, Integer> parse() {
            return Integer::parseInt;
        }

        public static ToIntFunction<String> length() {
            return String::length;
        }

        public static Supplier<List<String>> list() {
            return ArrayList::new;
        }

        public static Runnable bound(StringBuilder sb) {
            return sb::reverse;
        }

        public static Comparator<String> comparing() {
            return (a, b) -> a.compareTo(b);
        }

        public static IntBinaryOperator sum() {
            return Integer::sum;
        }

        public static ToLongFunction<Integer> widen() {
            return Integer::intValue;
        }

        public Runnable priv() {
            return this::privateMethod;
        }

        /** Erases its parameter to Number, wider than the Integer receiver of the reference below. */
        public interface BoundedFunction<T extends Number> {
            int apply(T value);
        }

        public static BoundedFunction<Integer> narrowing() {
            return Integer::intValue;
        }

        public static Function<Integer, String> unboxing() {
            return Integer::toHexString;
        }

        public static Function<Integer, Long> unboxingThenWidening() {
            return Fixture::twice;
        }

        private static long twice(long value) {
            return value * 2;
        }

        public static LongFunction<Object> boxing() {
            return Long::valueOf;
        }

        public static BiFunction<String, Integer, Character> unboxingAnArgument() {
            return String::charAt;
        }

        public static ToIntFunction<String> unboxingTheResult() {
            return Integer::valueOf;
        }

        public static IntFunction<String> boxingAnArgument() {
            return Fixture::describe;
        }

        private static String describe(Object value) {
            return value.getClass().getSimpleName() + ":" + value;
        }

        public static IntToLongFunction wideningAnArgument() {
            return Fixture::twice;
        }

        public static IntToLongFunction wideningTheResult() {
            return Math::abs;
        }

        public static Supplier<CharSequence> covariant() {
            return Fixture::text;
        }

        private static String text() {
            return "text";
        }

        public interface Marker {
        }

        public static Runnable marked() {
            return (Runnable & Marker) () -> {
            };
        }

        /** Two call sites that ask for the same lambda, which the compiler may make a single constant of. */
        public static List<Supplier<String>> twice() {
            Supplier<String> first = Fixture::text;
            Supplier<String> second = Fixture::text;
            return List.of(first, second);
        }

        private void privateMethod() {
            count++;
        }

        public static List<Object> exercise() {
            Fixture fixture = new Fixture();
            List<Object> results = new ArrayList<>();
            results.add(constant().get());
            results.add(fixture.addTo(5).apply(7));
            results.add(parse().apply("42"));
            results.add(length().applyAsInt("hello"));
            results.add(list().get().getClass().getName());
            StringBuilder sb = new StringBuilder("abc");
            bound(sb).run();
            results.add(sb.toString());
            results.add(comparing().compare("a", "b"));
            results.add(sum().applyAsInt(2, 3));
            results.add(widen().applyAsLong(9));
            Runnable priv = fixture.priv();
            priv.run();
            priv.run();
            results.add(fixture.count);
            results.add(narrowing().apply(17));
            results.add(unboxing().apply(255));
            results.add(unboxingThenWidening().apply(21));
            results.add(boxing().apply(7L));
            results.add(unboxingAnArgument().apply("abc", 1));
            results.add(unboxingTheResult().applyAsInt("12"));
            results.add(boxingAnArgument().apply(34));
            results.add(wideningAnArgument().applyAsLong(-56));
            results.add(wideningTheResult().applyAsLong(-78));
            results.add(covariant().get());
            results.add(marked() instanceof Marker);
            results.add(twice().get(1).get());
            results.add(constant() == constant());
            results.add(FixtureInterface.STATIC.get());
            results.add(new FixtureImpl().name().get());
            return results;
        }
    }

    /** An interface host: a lambda in the static initializer and one capturing {@code this} in a default method. */
    public interface FixtureInterface {
        Supplier<String> STATIC = () -> "static";

        String value();

        default Supplier<String> name() {
            return () -> "name:" + value();
        }
    }

    public static class FixtureImpl implements FixtureInterface {
        @Override
        public String value() {
            return "impl";
        }
    }

    private static final ClassHierarchyResolver RESOLVER = ClassHierarchyResolver
            .ofResourceParsing(LambdaMaterializerTest.class.getClassLoader());

    @Test
    public void rewrittenLambdasBehaveLikeTheOriginals() throws Exception {
        List<Object> expected = Fixture.exercise();

        Map<String, byte[]> classes = new HashMap<>();
        for (Class<?> host : List.of(Fixture.class, FixtureInterface.class)) {
            byte[] original = IoUtil.readClassAsBytes(getClass().getClassLoader(), host.getName());
            assertThat(countMetafactorySites(original)).as("lambdas of " + host.getName()).isPositive();
            Map<String, byte[]> generated = new HashMap<>();
            LambdaMaterializer.Result result = LambdaMaterializer.materialize(original,
                    (name, bytes) -> generated.put(name.replace(".class", "").replace('/', '.'), bytes), RESOLVER);
            assertThat(generated).as("generated classes of " + host.getName()).hasSize(result.generatedClasses());
            assertThat(countMetafactorySites(result.hostClass())).as("call sites left in " + host.getName()).isZero();
            assertThat(LambdaMaterializer.rewrite(original, RESOLVER))
                    .as("the host rewritten on its own is the host rewritten along with the generation")
                    .isEqualTo(result.hostClass());
            classes.put(host.getName(), result.hostClass());
            classes.putAll(generated);
        }
        classes.put(FixtureImpl.class.getName(), IoUtil.readClassAsBytes(getClass().getClassLoader(),
                FixtureImpl.class.getName()));

        RewrittenClassLoader loader = new RewrittenClassLoader(getClass().getClassLoader(), classes);
        Class<?> rewritten = loader.loadClass(Fixture.class.getName());
        assertThat(rewritten).isNotSameAs(Fixture.class);
        Method exercise = rewritten.getMethod("exercise");
        @SuppressWarnings("unchecked")
        List<Object> actual = (List<Object>) exercise.invoke(null);

        assertThat(actual).isEqualTo(expected);
        for (String name : classes.keySet()) {
            if (name.contains("$QuarkusLambda$")) {
                Class<?> generated = loader.loadClass(name);
                assertThat(generated.isHidden()).isFalse();
                assertThat(generated.getInterfaces()).as("interfaces of " + name).isNotEmpty();
            }
        }
    }

    @Test
    public void classesWithoutLambdasAreLeftAlone() throws IOException {
        byte[] original = IoUtil.readClassAsBytes(getClass().getClassLoader(), FixtureImpl.class.getName());
        LambdaMaterializer.Result result = LambdaMaterializer.materialize(original,
                (name, bytes) -> fail("nothing should be generated for " + name), RESOLVER);
        assertThat(result.generatedClasses()).isZero();
        assertThat(result.hostClass()).isSameAs(original);
        assertThat(LambdaMaterializer.rewrite(original, RESOLVER)).isSameAs(original);
    }

    private static long countMetafactorySites(byte[] classBytes) {
        return ClassFile.of().parse(classBytes).methods().stream()
                .flatMap(method -> method.code().stream())
                .flatMap(CodeModel::elementStream)
                .filter(element -> element instanceof InvokeDynamicInstruction indy
                        && indy.bootstrapMethod().owner().descriptorString().equals("Ljava/lang/invoke/LambdaMetafactory;"))
                .count();
    }

    /** Loads the rewritten classes itself, child first, and everything else from the parent. */
    private static final class RewrittenClassLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        RewrittenClassLoader(ClassLoader parent, Map<String, byte[]> classes) {
            super(parent);
            this.classes = classes;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    byte[] bytes = classes.get(name);
                    loaded = bytes != null ? defineClass(name, bytes, 0, bytes.length) : super.loadClass(name, false);
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }
    }
}
