package io.quarkus.arc.deployment;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.jboss.jandex.IndexView;
import org.junit.jupiter.api.Test;

class AutoAddScopeMissingSuperclassTest {

    static class Parent {
    }

    static class Child extends Parent {
    }

    @Test
    void missingSuperclassFailsFastWhenMatchingInterface() throws IOException {
        ClassInfo child = Index.of(Child.class).getClassByName(Child.class);
        IndexView index = missingSuperclassIndex(child.superName());

        AutoAddScopeBuildItem item = AutoAddScopeBuildItem.builder()
                .implementsInterface(DotName.createSimple(Runnable.class.getName()))
                .build();

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> item.test(child, List.of(), index));

        assertTrue(failure.getMessage().contains(child.superName().toString()));
        assertTrue(failure.getMessage().contains("Jandex index"));
        assertTrue(failure.getMessage().contains("application setup error"));
        verify(index).getClassByName(child.superName());
    }

    @Test
    void missingSuperclassFailsFastWhenCheckingContainerServices() throws IOException {
        ClassInfo child = Index.of(Child.class).getClassByName(Child.class);
        IndexView index = missingSuperclassIndex(child.superName());

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new AutoAddScopeProcessor().requiresContainerServices(child, Set.of(), index));

        assertTrue(failure.getMessage().contains(child.superName().toString()));
        assertTrue(failure.getMessage().contains("Jandex index"));
        assertTrue(failure.getMessage().contains("application setup error"));
        verify(index).getClassByName(child.superName());
    }

    @Test
    void completeHierarchyCanBeTraversedWithoutContainerServices() throws IOException {
        Index index = Index.of(Child.class, Parent.class);
        ClassInfo child = index.getClassByName(Child.class);

        assertFalse(new AutoAddScopeProcessor().requiresContainerServices(child, Set.of(), index));
    }

    private static IndexView missingSuperclassIndex(DotName superName) {
        IndexView index = mock(IndexView.class);
        when(index.getClassByName(superName))
                .thenReturn(null)
                .thenThrow(new AssertionError("Missing superclass queried repeatedly"));
        return index;
    }
}
