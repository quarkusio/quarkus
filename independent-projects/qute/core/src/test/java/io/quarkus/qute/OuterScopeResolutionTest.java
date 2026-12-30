package io.quarkus.qute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import io.quarkus.qute.EngineBuilder.EngineListener;

public class OuterScopeResolutionTest {

    public static class Animal {
        public String getVal() {
            return "reflection-animal";
        }
    }

    public static class Dog extends Animal {
        @Override
        public String getVal() {
            return "reflection-dog";
        }
    }

    public static class OuterPojo {
        public String outer = "from-pojo";
    }

    public static class InnerPojo {
        public String inner = "inner-val";
    }

    public static class UnrelatedTarget {
    }

    static class ToggleMapper implements Mapper {

        private final String key;
        private final Object value;

        ToggleMapper(String key, Object value) {
            this.key = key;
            this.value = value;
        }

        @Override
        public boolean appliesTo(String name) {
            return key.equals(name);
        }

        @Override
        public Object get(String name) {
            return key.equals(name) ? value : null;
        }
    }

    @Test
    public void testResolverPriorityAcrossParentScopes() {
        ValueResolver animalResolver = ValueResolver.builder()
                .applyToBaseClass(Animal.class)
                .applyToName("val")
                .priority(5)
                .resolveWith("animal-low")
                .build();
        ValueResolver dogResolver = ValueResolver.builder()
                .applyToBaseClass(Dog.class)
                .applyToName("val")
                .priority(10)
                .resolveWith("dog-high")
                .build();

        Engine engine = Engine.builder()
                .addDefaults()
                .addValueResolver(animalResolver)
                .addValueResolver(dogResolver)
                .build();

        // Consecutive renders with Animal then Dog on outer scope: cached Animal resolver must not bypass Dog resolver
        Template letTemplate = engine.parse("{#let x=1}{val}{/let}");
        assertThat(letTemplate.render(new Animal())).isEqualTo("animal-low");
        assertThat(letTemplate.render(new Dog())).isEqualTo("dog-high");

        // Single-render loop toggling parent object between Animal and Dog
        Template loopTemplate = engine.parse("{#for obj in list}{#with obj}{#let x=1}{val}{/let}{/with}:{/for}");
        assertThat(loopTemplate.data("list", List.of(new Animal(), new Dog())).render())
                .isEqualTo("animal-low:dog-high:");

        // ReflectionValueResolver (priority -1) cached on Animal must not bypass higher-priority Dog resolver
        Engine reflectionEngine = Engine.builder()
                .addDefaults()
                .addValueResolver(new ReflectionValueResolver())
                .addValueResolver(dogResolver)
                .build();
        Template reflTemplate = reflectionEngine.parse("{#let x=1}{val}{/let}");
        assertThat(reflTemplate.render(new Animal())).isEqualTo("reflection-animal");
        assertThat(reflTemplate.render(new Dog())).isEqualTo("dog-high");

        // Higher-priority resolver returning NotFound must fall back to lower-priority resolver
        ValueResolver notFoundHigh = ValueResolver.builder()
                .applyToBaseClass(Animal.class)
                .applyToName("val")
                .priority(20)
                .resolveAsync(ec -> Results.notFound(ec))
                .build();
        Engine fallbackEngine = Engine.builder()
                .addDefaults()
                .addValueResolver(notFoundHigh)
                .addValueResolver(animalResolver)
                .build();
        assertThat(fallbackEngine.parse("{#let x=1}{val}{/let}").render(new Animal())).isEqualTo("animal-low");

        // Priority > 15 resolver still overrides DataMap (Mapper priority 15) from outer scope
        Engine overrideDataMapEngine = Engine.builder()
                .addDefaults()
                .addValueResolver(ValueResolver.builder()
                        .applyToName("ping")
                        .priority(20)
                        .resolveWith("pong")
                        .build())
                .build();
        assertThat(overrideDataMapEngine.parse("{#let a=1}{#for i in 1}{ping}{/for}{/let}").data("ping", "data").render())
                .isEqualTo("pong");
    }

    @Test
    public void testParentScopeShadowing() {
        Engine engine = Engine.builder()
                .addDefaults()
                .addValueResolver(new ReflectionValueResolver())
                .addSectionHelper(new UserTagSectionHelper.Factory("tag", "tag-id"))
                .build();
        engine.putTemplate("tag-id", engine.parse("{#let local='L'}{outer}:{mid}:{local}{/let}"));

        Template template = engine.parse(
                "{#for item in items}"
                        + "{#let mid=item}"
                        + "{#if item == 'shadow'}{#let outer='SHADOWED'}{outer}:{mid}{/let}"
                        + "{#else}{#with inner}{outer}:{mid}:{inner}{/with}{/if}"
                        + "|{#tag _isolated=false /};"
                        + "{/for}");

        String rendered = template
                .data("outer", "ROOT", "inner", new InnerPojo(), "items", List.of("a", "shadow", "b"))
                .render();
        assertThat(rendered)
                .isEqualTo("ROOT:a:inner-val|ROOT:a:L;SHADOWED:shadow|ROOT:shadow:L;ROOT:b:inner-val|ROOT:b:L;");
    }

    @Test
    public void testNotFoundBehavior() {
        Engine strictEngine = Engine.builder()
                .addDefaults()
                .addValueResolver(new ReflectionValueResolver())
                .strictRendering(true)
                .build();

        assertThatThrownBy(() -> strictEngine.parse("{#let a=1}{#for i in 1}{#with inner}{missing}{/with}{/for}{/let}")
                .data("inner", new InnerPojo(), "present", "ok")
                .render())
                .isInstanceOf(TemplateException.class)
                .hasMessageContaining("Key \"missing\" not found in the template data map with keys [");

        assertThatThrownBy(() -> strictEngine.parse("{#let a=1}{missing}{/let}")
                .render(new OuterPojo()))
                .isInstanceOf(TemplateException.class)
                .hasMessageContaining("Property \"missing\" not found on the base object")
                .hasMessageContaining(OuterPojo.class.getName());

        Engine lenientEngine = Engine.builder()
                .addDefaults()
                .strictRendering(false)
                .build();
        assertThat(lenientEngine.parse("{#let a=1}{missing ?: 'fallback'}:{missing.or('alt')}:{missing.orEmpty.size}{/let}")
                .data("present", "ok")
                .render())
                .isEqualTo("fallback:alt:0");

        // Null base object in child/root scope still matches OrResolver / OrEmptyResolver
        assertThat(lenientEngine.parse("{#with missingOrNull}{or('null-fallback')}:{orEmpty.size}{/with}")
                .data("missingOrNull", null)
                .render())
                .isEqualTo("null-fallback:0");
    }

    @Test
    public void testDynamicMapperKeys() {
        Engine engine = Engine.builder().addDefaults().build();

        // Same ToggleMapper class, same expression Part {val}, alternating presence of key "val"
        Template mapperTemplate = engine.parse("{#for m in mappers}{#with m}{val}{/with}:{/for}");
        List<Mapper> mappers = List.of(
                new ToggleMapper("other", "x"),
                new ToggleMapper("val", "inner-val"),
                new ToggleMapper("other2", "y"));
        assertThat(mapperTemplate.data("val", "outer-val", "mappers", mappers).render())
                .isEqualTo("outer-val:inner-val:outer-val:");

        // Same Map (HashMap) class across iterations
        Template mapTemplate = engine.parse("{#for m in maps}{#with m}{val}{/with}:{/for}");
        Map<String, Object> m1 = new HashMap<>();
        m1.put("other", 1);
        Map<String, Object> m2 = new HashMap<>();
        m2.put("val", "from-map");
        Map<String, Object> m3 = new HashMap<>();
        assertThat(mapTemplate.data("val", "outer-val", "maps", List.of(m1, m2, m3)).render())
                .isEqualTo("outer-val:from-map:outer-val:");
    }

    @Test
    public void testCustomValueResolverCompatibility() {
        AtomicInteger calls = new AtomicInteger();
        // Legacy/anonymous ValueResolver that does NOT override appliesToBaseClass (including null base handling)
        ValueResolver customResolver = new ValueResolver() {
            @Override
            public boolean appliesTo(EvalContext context) {
                calls.incrementAndGet();
                return "magic".equals(context.getName());
            }

            @Override
            public CompletionStage<Object> resolve(EvalContext context) {
                return CompletedStage.of(context.getBase() == null ? "from-null" : "from-custom");
            }
        };

        Engine engine = Engine.builder()
                .addDefaults()
                .addValueResolver(customResolver)
                .build();

        assertThat(engine.parse("{#let a=1}{magic}{/let}").render(new OuterPojo())).isEqualTo("from-custom");
        assertThat(calls.get()).isGreaterThan(0);

        assertThat(engine.parse("{#with nullVal}{magic}{/with}").data("nullVal", null).render()).isEqualTo("from-null");
    }

    @Test
    public void testValueResolverBuilderPredicateOverrides() {
        // .applyToBaseClass(...).appliesTo(predicate) must clear base-class shortcut
        ValueResolver overridden = ValueResolver.builder()
                .applyToBaseClass(OuterPojo.class)
                .appliesTo(ec -> "dyn".equals(ec.getName()))
                .resolveWith("matched-any")
                .build();
        assertThat(overridden.appliesToBaseClass(InnerPojo.class)).isTrue();
        assertThat(overridden.appliesToBaseClass(null)).isTrue();

        // .appliesTo(predicate).applyToBaseClass(...) retains the base-class constraint
        ValueResolver constrainedAfter = ValueResolver.builder()
                .appliesTo(ec -> "dyn".equals(ec.getName()))
                .applyToBaseClass(OuterPojo.class)
                .resolveWith("matched-outer")
                .build();
        assertThat(constrainedAfter.appliesToBaseClass(OuterPojo.class)).isTrue();
        assertThat(constrainedAfter.appliesToBaseClass(InnerPojo.class)).isFalse();
        assertThat(constrainedAfter.appliesToBaseClass(null)).isFalse();

        Engine engine = Engine.builder()
                .addDefaults()
                .addValueResolver(overridden)
                .addValueResolver(constrainedAfter)
                .build();
        assertThat(engine.parse("{#let a=1}{dyn}{/let}").render(new InnerPojo())).isEqualTo("matched-any");
    }

    @Test
    public void testUnrelatedClassScopedResolversAreSkipped() {
        AtomicInteger unrelatedAppliesToCalls = new AtomicInteger();
        AtomicInteger unrelatedBaseClassChecks = new AtomicInteger();

        EngineBuilder builder = Engine.builder()
                .addDefaults()
                .addValueResolver(new ReflectionValueResolver());

        for (int i = 0; i < 150; i++) {
            ValueResolver delegate = ValueResolver.builder()
                    .applyToBaseClass(UnrelatedTarget.class)
                    .priority(10)
                    .resolveWith("unused")
                    .build();
            builder.addValueResolver(new ValueResolver() {
                @Override
                public int getPriority() {
                    return delegate.getPriority();
                }

                @Override
                public boolean appliesTo(EvalContext context) {
                    unrelatedAppliesToCalls.incrementAndGet();
                    return delegate.appliesTo(context);
                }

                @Override
                public boolean appliesToBaseClass(Class<?> baseClass) {
                    unrelatedBaseClassChecks.incrementAndGet();
                    return delegate.appliesToBaseClass(baseClass);
                }

                @Override
                public CompletionStage<Object> resolve(EvalContext context) {
                    return delegate.resolve(context);
                }
            });
        }

        Engine engine = builder.build();
        Template template = engine.parse("{#let a=1}{#let b=2}{#let c=3}{outer}{/let}{/let}{/let}");
        for (int i = 0; i < 50; i++) {
            assertThat(template.data("outer", "ok").render()).isEqualTo("ok");
            assertThat(template.render(new OuterPojo())).isEqualTo("from-pojo");
        }

        // ClassValue filtering ensures appliesTo(EvalContext) is never called on unrelated class-scoped resolvers
        assertThat(unrelatedAppliesToCalls.get()).isZero();
        // appliesToBaseClass is checked once per distinct runtime base class (plus once for null in constructor)
        // Distinct classes: null, MapperMapWrapper, DataMap, OuterPojo -> 4 * 150 = 600 checks total across 100 renders
        assertThat(unrelatedBaseClassChecks.get()).isEqualTo(4 * 150);
    }

    private interface EngineRetainingResolver extends ValueResolver, EngineListener {
    }

    @Test
    public void testClassValueDoesNotRetainEngineOnJvmClasses() throws InterruptedException {
        WeakReference<Engine> engineRef = createAndExerciseEngineRetainingResolver();
        for (int i = 0; i < 50 && !engineRef.refersTo(null); i++) {
            System.gc();
            Thread.sleep(20);
        }
        assertThat(engineRef.refersTo(null)).isTrue();
    }

    private static WeakReference<Engine> createAndExerciseEngineRetainingResolver() {
        Engine engine = Engine.builder()
                .addDefaults()
                .addValueResolver(new EngineRetainingResolver() {
                    @SuppressWarnings("unused")
                    volatile Engine retainedEngine;

                    @Override
                    public void engineBuilt(Engine engine) {
                        this.retainedEngine = engine;
                    }

                    @Override
                    public boolean appliesTo(EvalContext context) {
                        return "val".equals(context.getName()) && context.getBase() instanceof String;
                    }

                    @Override
                    public CompletionStage<Object> resolve(EvalContext context) {
                        return CompletedStage.of(context.getBase() + "-ok");
                    }
                })
                .build();
        Template template = engine.parse("{#let a=1}{val}{/let}");
        assertThat(template.render("hello")).isEqualTo("hello-ok");
        assertThat(template.render(Map.of("val", "map-ok"))).isEqualTo("map-ok");
        return new WeakReference<>(engine);
    }

    @Test
    public void testEmptyAndAllMatchingResolverIndices() {
        Engine emptyEngine = Engine.builder()
                .addDefaultSectionHelpers()
                .strictRendering(false)
                .build();
        assertThat(emptyEngine.parse("{#let a=1}{missing}{/let}").render(new OuterPojo()))
                .contains("NOT_FOUND");

        Engine allMatchingEngine = Engine.builder()
                .addDefaultSectionHelpers()
                .addValueResolver(new ValueResolver() {
                    @Override
                    public CompletionStage<Object> resolve(EvalContext context) {
                        return "outer".equals(context.getName()) && context.getBase() instanceof OuterPojo pojo
                                ? CompletedStage.of(pojo.outer)
                                : Results.notFound(context);
                    }
                })
                .build();
        assertThat(allMatchingEngine.parse("{#with 'x'}{outer}{/with}")
                .render(new OuterPojo())).isEqualTo("from-pojo");
    }

}
