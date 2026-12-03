package io.quarkus.resteasy.reactive.data.hibernate.deployment;

import java.util.Map;

import jakarta.data.Direction;
import jakarta.data.Limit;
import jakarta.data.Order;
import jakarta.data.Sort;
import jakarta.data.page.PageRequest;
import jakarta.ws.rs.QueryParam;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Type;
import org.jboss.resteasy.reactive.RestQuery;
import org.jboss.resteasy.reactive.server.core.parameters.ParameterExtractor;
import org.jboss.resteasy.reactive.server.processor.scanning.MethodScanner;

import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.resteasy.reactive.data.hibernate.runtime.DirectionParamExtractor;
import io.quarkus.resteasy.reactive.data.hibernate.runtime.JakartaDataObjectMapperCustomizer;
import io.quarkus.resteasy.reactive.data.hibernate.runtime.LimitParamExtractor;
import io.quarkus.resteasy.reactive.data.hibernate.runtime.OrderParamExtractor;
import io.quarkus.resteasy.reactive.data.hibernate.runtime.PageRequestParamExtractor;
import io.quarkus.resteasy.reactive.data.hibernate.runtime.SortParamExtractor;
import io.quarkus.resteasy.reactive.server.spi.MethodScannerBuildItem;

public class RestDataHibernateProcessor {

    private static final DotName PAGE_REQUEST = DotName.createSimple(PageRequest.class);
    private static final DotName SORT = DotName.createSimple(Sort.class);
    private static final DotName ORDER = DotName.createSimple(Order.class);
    private static final DotName LIMIT = DotName.createSimple(Limit.class);
    private static final DotName DIRECTION = DotName.createSimple(Direction.class);
    private static final DotName REST_QUERY = DotName.createSimple(RestQuery.class);
    private static final DotName QUERY_PARAM = DotName.createSimple(QueryParam.class);

    @BuildStep
    AdditionalBeanBuildItem registerJacksonCustomizer() {
        return AdditionalBeanBuildItem.unremovableOf(JakartaDataObjectMapperCustomizer.class);
    }

    @BuildStep
    MethodScannerBuildItem jakartaDataParamScanner() {
        return new MethodScannerBuildItem(new MethodScanner() {
            public ParameterExtractor handleCustomParameter(Type paramType, Map<DotName, AnnotationInstance> annotations,
                    boolean field, String sourceName, Map<String, Object> methodContext) {
                DotName name = paramType.name();

                // Check if this is a supported Jakarta Data parameter type first
                if (!isSupportedJakartaDataType(name)) {
                    return null; // Not a Jakarta Data type we handle, let other processors handle it
                }

                String parameterName = extractParameterName(annotations, name, sourceName);
                // isDefault is true only when no @RestQuery or @QueryParam annotation is present
                boolean isDefault = !annotations.containsKey(REST_QUERY) && !annotations.containsKey(QUERY_PARAM);

                if (name.equals(PAGE_REQUEST)) {
                    return new PageRequestParamExtractor(parameterName, isDefault);
                }
                if (name.equals(SORT)) {
                    return new SortParamExtractor(parameterName);
                }
                if (name.equals(ORDER)) {
                    return new OrderParamExtractor(parameterName);
                }
                if (name.equals(LIMIT)) {
                    return new LimitParamExtractor(parameterName, isDefault);
                }
                if (name.equals(DIRECTION)) {
                    return new DirectionParamExtractor(parameterName);
                }
                throw new IllegalStateException(
                        "Unsupported Jakarta Data parameter type: " + name
                                + ". This indicates incomplete code - please add explicit handling for this type.");
            }

            private boolean isSupportedJakartaDataType(DotName paramType) {
                return paramType.equals(PAGE_REQUEST)
                        || paramType.equals(SORT)
                        || paramType.equals(ORDER)
                        || paramType.equals(LIMIT)
                        || paramType.equals(DIRECTION);
            }

            private String extractParameterName(Map<DotName, AnnotationInstance> annotations, DotName paramType,
                    String sourceName) {
                AnnotationInstance restQuery = annotations.get(REST_QUERY);
                if (restQuery != null) {
                    AnnotationValue value = restQuery.value();
                    if (value != null && !value.asString().isEmpty()) {
                        return value.asString();
                    }
                    // Bare @RestQuery or @RestQuery("") - use the Java parameter name if available
                    if (sourceName != null) {
                        return sourceName;
                    }
                    throw new IllegalStateException(
                            "Cannot infer parameter name for @RestQuery on " + paramType
                                    + ". Either provide an explicit name via @RestQuery(\"name\") or compile with -parameters to preserve parameter names.");
                }
                AnnotationInstance queryParam = annotations.get(QUERY_PARAM);
                if (queryParam != null) {
                    AnnotationValue value = queryParam.value();
                    if (value != null && !value.asString().isEmpty()) {
                        return value.asString();
                    }
                    // Bare @QueryParam or @QueryParam("") - use the Java parameter name if available
                    if (sourceName != null) {
                        return sourceName;
                    }
                    throw new IllegalStateException(
                            "Cannot infer parameter name for @QueryParam on " + paramType
                                    + ". Either provide an explicit name via @QueryParam(\"name\") or compile with -parameters to preserve parameter names.");
                }
                return getDefaultParameterName(paramType);
            }

            private String getDefaultParameterName(DotName paramType) {
                if (paramType.equals(PAGE_REQUEST)) {
                    return "page";
                }
                if (paramType.equals(SORT) || paramType.equals(ORDER)) {
                    return "sort";
                }
                if (paramType.equals(LIMIT)) {
                    return "limit";
                }
                if (paramType.equals(DIRECTION)) {
                    return "direction";
                }
                throw new IllegalArgumentException(
                        "Unsupported Jakarta Data parameter type: " + paramType
                                + ". Please add explicit handling for this type.");
            }
        });
    }
}
