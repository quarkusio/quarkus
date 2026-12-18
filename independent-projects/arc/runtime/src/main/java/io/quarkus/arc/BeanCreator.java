package io.quarkus.arc;

import jakarta.enterprise.context.spi.Contextual;
import jakarta.enterprise.context.spi.CreationalContext;

/**
 * This interface is used by synthetic beans to produce a contextual instance.
 *
 * @param <T>
 * @see InjectableBean
 * @see Contextual#create(CreationalContext)
 */
public interface BeanCreator<T> {

    /**
     *
     * @param context
     * @return the contextual instance
     */
    T create(SyntheticCreationalContext<T> context);

}
