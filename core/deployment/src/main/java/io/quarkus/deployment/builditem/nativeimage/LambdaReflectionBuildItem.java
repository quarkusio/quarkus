package io.quarkus.deployment.builditem.nativeimage;

import java.util.Arrays;
import java.util.Objects;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * Lambda that needs reflection metadata for serialization.
 * This generates the lambda specific entries in reachability-metadata.json.
 * See:
 * <p>
 * @formatter:off
 * <a href="https://github.com/oracle/graal/issues/13665">Lambda deserialization ergonomics</a>
 * <a href="https://www.graalvm.org/latest/reference-manual/native-image/metadata/#specifying-metadata-with-json">JSON metadata</a>
 * <a href="https://github.com/graalvm/graalvm-community-jdk25u/blob/master/docs/reference-manual/native-image/assets/reachability-metadata-schema-v1.2.0.json">reachability-metadata.json schema</a>
 * @formatter:on
 */
public final class LambdaReflectionBuildItem extends MultiBuildItem {

    private final String declaringClass;
    private final String declaringMethod;
    private final String[] parameterTypes;
    private final String[] interfaces;

    private LambdaReflectionBuildItem(Builder builder) {
        this.declaringClass = Objects.requireNonNull(builder.declaringClass, "declaringClass must not be null");
        if (this.declaringClass.isBlank()) {
            throw new IllegalArgumentException("declaringClass must not be blank");
        }
        this.declaringMethod = builder.declaringMethod;
        if (this.declaringMethod != null && this.declaringMethod.isBlank()) {
            throw new IllegalArgumentException(
                    "declaringMethod must not be blank when provided. "
                            + "Got blank declaringMethod for declaringClass: " + this.declaringClass);
        }
        this.parameterTypes = builder.parameterTypes != null ? builder.parameterTypes : new String[0];
        if (this.declaringMethod == null && this.parameterTypes.length > 0) {
            throw new IllegalArgumentException("parameterTypes cannot be specified without declaringMethod.");
        }
        this.interfaces = Objects.requireNonNull(builder.interfaces, "interfaces must not be null");
        if (this.interfaces.length == 0) {
            throw new IllegalArgumentException(
                    "interfaces must not be empty, every lambda must implement at least one interface. "
                            + "Got empty interfaces for " + this.declaringClass);
        }
    }

    /**
     * Creates a builder for lambdas declared in a specific method of {@code declaringClass}.
     * <p>
     * This is the preferred way to register a lambda, as it is the most precise and covers cases not supported by
     * {@link #builder(String)}.
     *
     * @param declaringClass the fully qualified name of the class declaring the lambda
     * @param declaringMethod the name of the method declaring the lambda, must not be {@code null}
     * @return a new builder
     */
    public static Builder builder(String declaringClass, String declaringMethod) {
        Objects.requireNonNull(declaringMethod, "declaringMethod must not be null");
        return new Builder(declaringClass, declaringMethod);
    }

    /**
     * Creates a builder for class-scoped lambda registration. The generated
     * {@code reachability-metadata.json} omits {@code declaringMethod}.
     * <p>
     * On GraalVM and Mandrel 25.0, class-scoped discovery scans only methods
     * declared directly by the class. It does not scan constructors, static
     * initializers, or inherited methods. An abstract method declared alongside
     * a concrete method can also prevent discovery of lambdas in the concrete method.
     * <p>
     * Prefer {@link #builder(String, String)} when the declaring method is known.
     *
     * @param declaringClass the fully qualified name of the class declaring the lambda
     * @return a new builder
     */
    public static Builder builder(String declaringClass) {
        return new Builder(declaringClass);
    }

    public String getDeclaringClass() {
        return declaringClass;
    }

    /**
     * @return the declaring method name, or {@code null} for class-scoped registration
     */
    public String getDeclaringMethod() {
        return declaringMethod;
    }

    public String[] getParameterTypes() {
        return parameterTypes;
    }

    public String[] getInterfaces() {
        return interfaces;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        // LambdaReflectionBuildItem class is final...
        if (!(o instanceof LambdaReflectionBuildItem that)) {
            return false;
        }
        return declaringClass.equals(that.declaringClass) &&
                Objects.equals(declaringMethod, that.declaringMethod) &&
                Arrays.equals(parameterTypes, that.parameterTypes) &&
                Arrays.equals(interfaces, that.interfaces);
    }

    @Override
    public int hashCode() {
        int result = declaringClass.hashCode();
        result = 31 * result + Objects.hashCode(declaringMethod);
        result = 31 * result + Arrays.hashCode(parameterTypes);
        result = 31 * result + Arrays.hashCode(interfaces);
        return result;
    }

    public static final class Builder {
        private final String declaringClass;
        private final String declaringMethod;
        private String[] parameterTypes = new String[0];
        private String[] interfaces;

        /**
         * Creates a builder for lambda reflection metadata with a specific declaring method.
         *
         * @param declaringClass the fully qualified name of the class declaring the lambda
         * @param declaringMethod the name of the method declaring the lambda
         */
        private Builder(String declaringClass, String declaringMethod) {
            this.declaringClass = declaringClass;
            this.declaringMethod = declaringMethod;
        }

        /**
         * Creates a builder for lambda reflection metadata without a specific declaring method.
         *
         * @param declaringClass the fully qualified name of the class declaring the lambda
         */
        private Builder(String declaringClass) {
            this(declaringClass, null);
        }

        public Builder parameterTypes(String... parameterTypes) {
            this.parameterTypes = parameterTypes;
            return this;
        }

        public Builder interfaces(String... interfaces) {
            this.interfaces = interfaces;
            return this;
        }

        public LambdaReflectionBuildItem build() {
            return new LambdaReflectionBuildItem(this);
        }
    }
}
