package io.quarkus.it.data.hibernate;

/**
 * A plain, non-repository interface used as a parent for an inner interface
 * on a Quarkus Data entity.
 * <p>
 * Historically this shape triggered hibernate/hibernate-orm#13090 (HHH-20707):
 * the generated CDI accessor in the metamodel class used the unqualified inner
 * interface name without importing it. It now exercises the Quarkus Data
 * processor, which must emit a fully qualified reference for the nested type.
 *
 * @see EntityWithBareInnerInterface
 */
public interface CustomQueries {
}
