package io.quarkus.hibernate.orm.discoverable.multipu.users;

import jakarta.persistence.NamedQuery;

/**
 * A non-entity class bearing a discoverable annotation, in a package assigned to the "users" persistence unit.
 */
@NamedQuery(name = UsersQueries.COUNT_USERS, query = "select count(u) from UsersPuUser u")
public class UsersQueries {
    public static final String COUNT_USERS = "UsersQueries.countUsers";
}
