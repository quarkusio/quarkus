package io.quarkus.arc.deployment.devui;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.jboss.jandex.MethodInfo;

import io.quarkus.deployment.IsLocalDevelopment;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.execannotations.ExecutionModelAnnotationsAllowedBuildItem;
import io.quarkus.devjsonrpc.spi.JsonRPCProvidersBuildItem;

// this class is present in the `arc/deployment` module, because it has to be present always
// and cannot be in the `core/deployment` module, as it depends on `quarkus-devui-deployment-spi`
public class JsonRpcMethodsProcessor {
    // Guarded so that no demand for JsonRPCProvidersBuildItem exists outside local dev mode.
    // Without the guard, the always-executed ExecutionModelAnnotationsProcessor#check consumes
    // ExecutionModelAnnotationsAllowedBuildItem, which pulls this step in, which in turn executes
    // any unguarded Dev UI JSON-RPC producer during production augmentation and loads classes
    // from `-dev` artifacts (preventing them from being excluded or omitted in production).
    // JSON-RPC services are only registered in local dev mode, so this predicate is empty anywhere else.
    @BuildStep(onlyIf = IsLocalDevelopment.class)
    ExecutionModelAnnotationsAllowedBuildItem jsonRpcMethods(List<JsonRPCProvidersBuildItem> rpcProviders) {
        Set<String> classes = new HashSet<>();
        for (JsonRPCProvidersBuildItem rpcProvider : rpcProviders) {
            classes.add(rpcProvider.getJsonRPCMethodProviderClass().getName());
        }

        return new ExecutionModelAnnotationsAllowedBuildItem(new Predicate<MethodInfo>() {
            @Override
            public boolean test(MethodInfo method) {
                return classes.contains(method.declaringClass().name().toString());
            }
        });
    }
}
