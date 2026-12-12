package io.quarkus.test.vertx;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Method;

import org.junit.jupiter.api.Test;

public class RunOnVertxContextTestMethodInvokerTest {

    @RunOnVertxContext(timeoutSeconds = 20)
    static class ClassLevelAnnotation {
        public void method() {
        }
    }

    static class MethodLevelAnnotation {
        @RunOnVertxContext(timeoutSeconds = 10)
        public void method() {
        }
    }

    @RunOnVertxContext(timeoutSeconds = 20)
    static class MethodOverridesClass {
        @RunOnVertxContext(timeoutSeconds = 5)
        public void method() {
        }
    }

    static class NoAnnotation {
        public void method() {
        }
    }

    @Test
    public void testTimeoutFromMethodAnnotation() throws Exception {
        Method method = MethodLevelAnnotation.class.getMethod("method");
        assertEquals(10, RunOnVertxContextTestMethodInvoker.timeoutSeconds(MethodLevelAnnotation.class, method));
    }

    @Test
    public void testTimeoutFromClassAnnotation() throws Exception {
        Method method = ClassLevelAnnotation.class.getMethod("method");
        assertEquals(20, RunOnVertxContextTestMethodInvoker.timeoutSeconds(ClassLevelAnnotation.class, method));
    }

    @Test
    public void testMethodAnnotationOverridesClassAnnotation() throws Exception {
        Method method = MethodOverridesClass.class.getMethod("method");
        assertEquals(5, RunOnVertxContextTestMethodInvoker.timeoutSeconds(MethodOverridesClass.class, method));
    }

    @Test
    public void testDefaultTimeoutWithoutAnnotation() throws Exception {
        Method method = NoAnnotation.class.getMethod("method");
        assertEquals(30, RunOnVertxContextTestMethodInvoker.timeoutSeconds(NoAnnotation.class, method));
    }
}
