package io.quarkus.data.hibernate.runtime;

import org.hibernate.query.restriction.JakartaDataRestriction;
import org.hibernate.query.restriction.Restriction;

/**
 * Converts Jakarta Data restrictions to Hibernate restrictions, which is what the Panache layers understand,
 * so they do not need to depend on Jakarta Data.
 */
public final class RestrictionAdapter {

    private RestrictionAdapter() {
    }

    public static <T> Restriction<T> adapt(jakarta.data.restrict.Restriction<? super T> restriction) {
        if (restriction == null) {
            throw new IllegalArgumentException("restriction cannot be null");
        }
        return JakartaDataRestriction.adaptRestriction(restriction);
    }
}
