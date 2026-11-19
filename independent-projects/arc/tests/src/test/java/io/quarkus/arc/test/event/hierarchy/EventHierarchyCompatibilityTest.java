package io.quarkus.arc.test.event.hierarchy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.enterprise.event.Event;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.Arc;
import io.quarkus.arc.test.ArcTestContainer;

public class EventHierarchyCompatibilityTest {

    @RegisterExtension
    public ArcTestContainer container = new ArcTestContainer(Emitter.class, ListObserver.class);

    @Test
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public void missingGenericDependencyFailsWhenFired() throws Exception {
        Class<?> broken = new MissingTypeLoader().loadClass("io.quarkus.arc.test.event.hierarchy.fixture.Broken");
        Object payload = broken.getConstructor().newInstance();
        Event selected = Arc.container().beanManager().getEvent().select(broken);
        assertThatThrownBy(() -> selected.fire(payload)).isInstanceOf(TypeNotPresentException.class);
    }

    @Test
    public void infersMultipleRuntimeSubtypesConcurrently() throws Exception {
        Emitter emitter = Arc.container().instance(Emitter.class).get();
        ListObserver observer = Arc.container().instance(ListObserver.class).get();
        int threads = 8;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final int index = i;
                tasks.add(executor.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(30, TimeUnit.SECONDS)).isTrue();
                    for (int j = 0; j < 50; j++) {
                        List<String> list = index % 2 == 0 ? new ArrayList<>() : new LinkedList<>();
                        list.add("value");
                        emitter.lists.fire(list);
                    }
                    return null;
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> task : tasks) {
                task.get(30, TimeUnit.SECONDS);
            }
        }
        assertThat(observer.count.get()).isEqualTo(threads * 50);
    }

    static class MissingTypeLoader extends ClassLoader {
        private static final String PREFIX = "io.quarkus.arc.test.event.hierarchy.fixture.";

        MissingTypeLoader() {
            super(EventHierarchyCompatibilityTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.equals(PREFIX + "Missing")) {
                throw new ClassNotFoundException(name);
            }
            if (name.equals(PREFIX + "Broken") || name.equals(PREFIX + "Parent")) {
                Class<?> result = findLoadedClass(name);
                if (result == null) {
                    try (InputStream stream = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                        byte[] bytes = stream.readAllBytes();
                        result = defineClass(name, bytes, 0, bytes.length);
                    } catch (Exception e) {
                        throw new ClassNotFoundException(name, e);
                    }
                }
                if (resolve) {
                    resolveClass(result);
                }
                return result;
            }
            return super.loadClass(name, resolve);
        }
    }

    @Singleton
    static class Emitter {
        @Inject
        Event<List<String>> lists;
    }

    @Singleton
    static class ListObserver {
        final AtomicInteger count = new AtomicInteger();

        void observe(@Observes List<String> payload) {
            count.incrementAndGet();
        }
    }
}
