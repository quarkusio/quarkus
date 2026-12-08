package io.quarkus.jaxrs.client.reactive.runtime;

import java.io.Closeable;
import java.lang.annotation.Annotation;
import java.lang.invoke.MethodType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.ws.rs.ext.ParamConverter;
import jakarta.ws.rs.ext.ParamConverterProvider;

public abstract class RestClientBase implements Closeable {
    private static final ParamConverter<Byte> BYTE_CONVERTER = new ParamConverter<Byte>() {
        @Override
        public Byte fromString(String value) {
            return value == null ? null : Byte.valueOf(value);
        }

        @Override
        public String toString(Byte value) {
            return value == null ? null : value.toString();
        }
    };
    private static final ParamConverter<Short> SHORT_CONVERTER = new ParamConverter<Short>() {
        @Override
        public Short fromString(String value) {
            return value == null ? null : Short.valueOf(value);
        }

        @Override
        public String toString(Short value) {
            return value == null ? null : value.toString();
        }
    };
    private static final ParamConverter<Integer> INTEGER_CONVERTER = new ParamConverter<Integer>() {
        @Override
        public Integer fromString(String value) {
            return value == null ? null : Integer.valueOf(value);
        }

        @Override
        public String toString(Integer value) {
            return value == null ? null : value.toString();
        }
    };
    private static final ParamConverter<Long> LONG_CONVERTER = new ParamConverter<Long>() {
        @Override
        public Long fromString(String value) {
            return value == null ? null : Long.valueOf(value);
        }

        @Override
        public String toString(Long value) {
            return value == null ? null : value.toString();
        }
    };
    private static final ParamConverter<Float> FLOAT_CONVERTER = new ParamConverter<Float>() {
        @Override
        public Float fromString(String value) {
            return value == null ? null : Float.valueOf(value);
        }

        @Override
        public String toString(Float value) {
            return value == null ? null : value.toString();
        }
    };
    private static final ParamConverter<Double> DOUBLE_CONVERTER = new ParamConverter<Double>() {
        @Override
        public Double fromString(String value) {
            return value == null ? null : Double.valueOf(value);
        }

        @Override
        public String toString(Double value) {
            return value == null ? null : value.toString();
        }
    };
    private static final ParamConverter<Character> CHARACTER_CONVERTER = new ParamConverter<Character>() {
        @Override
        public Character fromString(String value) {
            // this will throw if not enough chars, but that's an error anyway
            return value == null ? null : value.charAt(0);
        }

        @Override
        public String toString(Character value) {
            return value == null ? null : value.toString();
        }
    };
    private static final ParamConverter<Boolean> BOOLEAN_CONVERTER = new ParamConverter<Boolean>() {
        @Override
        public Boolean fromString(String value) {
            return value == null ? null : Boolean.valueOf(value);
        }

        @Override
        public String toString(Boolean value) {
            return value == null ? null : value.toString();
        }
    };

    private static final ParamConverter<UUID> UUID_CONVERTER = new ParamConverter<>() {
        @Override
        public UUID fromString(String value) {
            return value == null ? null : UUID.fromString(value);
        }

        @Override
        public String toString(UUID value) {
            return value == null ? null : value.toString();
        }
    };

    private static final ParamConverter<OffsetDateTime> OFFSET_DATE_TIME_CONVERTER = new ParamConverter<>() {
        @Override
        public OffsetDateTime fromString(String value) {
            return value == null ? null : OffsetDateTime.parse(value);
        }

        @Override
        public String toString(OffsetDateTime value) {
            return value == null ? null : value.toString();
        }
    };

    private final List<ParamConverterProvider> paramConverterProviders;
    private final Map<Class<?>, ParamConverterProvider> providerForClass = new ConcurrentHashMap<>();

    public RestClientBase(List<ParamConverterProvider> providers) {
        this.paramConverterProviders = providers;
    }

    @SuppressWarnings("unused") // used by generated code
    public <T> Object[] convertParamArray(T[] values, Type genericType, Annotation[] annotations, String separator) {
        ParamConverter<T> converter = getConverter((Class<T>) elementType(genericType), genericType, annotations);

        Object[] resultArray;

        if (converter == null) {
            resultArray = values;
        } else {
            resultArray = new Object[values.length];
            for (int i = 0; i < values.length; i++) {
                resultArray[i] = converter.toString(values[i]);
            }
        }

        if (separator == null || separator.isEmpty() || resultArray.length < 2)
            return resultArray;

        StringJoiner sj = new StringJoiner(separator);

        for (Object result : resultArray) {
            sj.add(result.toString());
        }

        return new Object[] { sj.toString() };
    }

    @SuppressWarnings({ "unused", "unchecked" }) // used by generated code
    public <T> Object convertParam(T value, Type genericType, Annotation[] annotations) {
        return convertParam(value, (Class<T>) rawType(genericType), genericType, annotations);
    }

    /**
     * Converts a single value of a parameter that can hold multiple ones, i.e. an element of an array, a {@link Collection}
     * or the value of a {@link Map}.
     */
    @SuppressWarnings({ "unused", "unchecked" }) // used by generated code
    public <T> Object convertParamElement(T value, Type genericType, Annotation[] annotations) {
        return convertParam(value, (Class<T>) elementType(genericType), genericType, annotations);
    }

    private <T> Object convertParam(T value, Class<T> type, Type genericType, Annotation[] annotations) {
        ParamConverter<T> converter = getConverter(type, genericType, annotations);
        if (converter != null) {
            return converter.toString(value);
        } else {
            // FIXME: cheating, we should generate a converter for this enum
            if (value instanceof Enum) {
                return value.toString();
            }
            return value;
        }
    }

    /**
     * The type of the values that a parameter of the given type results in: the component type of array, the type argument
     * of a {@link Collection} or an {@link Optional}, the same for the values of a {@link Map}, or the type itself otherwise.
     * <p>
     * This is determined from the generic type instead of having the generated code look up the class by name, as that would
     * depend on the context ClassLoader of the calling thread.
     */
    private static Class<?> elementType(Type genericType) {
        if (genericType instanceof ParameterizedType parameterizedType) {
            Class<?> rawType = (Class<?>) parameterizedType.getRawType();
            Type[] typeArguments = parameterizedType.getActualTypeArguments();
            if (Map.class.isAssignableFrom(rawType) && typeArguments.length == 2) {
                // the values of a MultivaluedMap are lists of its second type argument
                return elementType(typeArguments[1]);
            }
            if (isContainer(rawType)) {
                return typeArguments.length == 1 ? rawType(typeArguments[0]) : Object.class;
            }
            return rawType;
        }
        Class<?> rawType = rawType(genericType);
        if (rawType.isArray()) {
            return MethodType.methodType(rawType.getComponentType()).wrap().returnType();
        }
        return isContainer(rawType) ? Object.class : rawType;
    }

    private static boolean isContainer(Class<?> type) {
        return Collection.class.isAssignableFrom(type) || Optional.class.isAssignableFrom(type);
    }

    private static Class<?> rawType(Type genericType) {
        if (genericType instanceof Class) {
            return (Class<?>) genericType;
        }
        if (genericType instanceof ParameterizedType) {
            return (Class<?>) ((ParameterizedType) genericType).getRawType();
        }
        return Object.class;
    }

    private <T> ParamConverter<T> getConverter(Class<T> type, Type genericType, Annotation[] annotations) {
        ParamConverterProvider converterProvider = providerForClass.get(type);

        if (converterProvider == null) {
            for (ParamConverterProvider provider : paramConverterProviders) {
                ParamConverter<T> converter = provider.getConverter(type, genericType, annotations);
                if (converter != null) {
                    providerForClass.put(type, provider);
                    return converter;
                }
            }
            // FIXME: this should go in favour of generating them, so we can generate them only if used for dead-code elimination
            ParamConverter<T> converter = DEFAULT_PROVIDER.getConverter(type, genericType, annotations);
            if (converter != null) {
                providerForClass.put(type, DEFAULT_PROVIDER);
                return converter;
            }
            providerForClass.put(type, NO_PROVIDER);
        } else if (converterProvider != NO_PROVIDER) {
            return converterProvider.getConverter(type, genericType, annotations);
        }
        return null;
    }

    private static final ParamConverterProvider DEFAULT_PROVIDER = new ParamConverterProvider() {

        @Override
        public <T> ParamConverter<T> getConverter(Class<T> rawType, Type genericType, Annotation[] annotations) {
            if (rawType == byte.class || rawType == Byte.class) {
                return (ParamConverter<T>) BYTE_CONVERTER;
            }
            if (rawType == short.class || rawType == Short.class) {
                return (ParamConverter<T>) SHORT_CONVERTER;
            }
            if (rawType == int.class || rawType == Integer.class) {
                return (ParamConverter<T>) INTEGER_CONVERTER;
            }
            if (rawType == long.class || rawType == Long.class) {
                return (ParamConverter<T>) LONG_CONVERTER;
            }
            if (rawType == float.class || rawType == Float.class) {
                return (ParamConverter<T>) FLOAT_CONVERTER;
            }
            if (rawType == double.class || rawType == Double.class) {
                return (ParamConverter<T>) DOUBLE_CONVERTER;
            }
            if (rawType == char.class || rawType == Character.class) {
                return (ParamConverter<T>) CHARACTER_CONVERTER;
            }
            if (rawType == boolean.class || rawType == Boolean.class) {
                return (ParamConverter<T>) BOOLEAN_CONVERTER;
            }
            if (rawType == UUID.class) {
                return (ParamConverter<T>) UUID_CONVERTER;
            }
            if (rawType == OffsetDateTime.class) {
                return (ParamConverter<T>) OFFSET_DATE_TIME_CONVERTER;
            }
            return null;
        }

    };

    private static final ParamConverterProvider NO_PROVIDER = new ParamConverterProvider() {
        @Override
        public <T> ParamConverter<T> getConverter(Class<T> rawType, Type genericType, Annotation[] annotations) {
            return null;
        }
    };
}
