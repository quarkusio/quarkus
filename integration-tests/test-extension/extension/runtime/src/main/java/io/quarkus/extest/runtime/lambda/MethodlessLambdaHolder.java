package io.quarkus.extest.runtime.lambda;

import java.io.Serializable;
import java.util.function.Function;

public class MethodlessLambdaHolder {

    public static Function<String, String> getLambda() {
        return (Function<String, String> & Serializable) s -> s + "_METHODLESS";
    }
}
