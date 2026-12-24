@NamedQuery(name = "DiscoverableItem.countByTitle", query = "select count(i) from DiscoverableItem i where i.title = :title")
package io.quarkus.it.jpa.discoverable.queries;

import jakarta.persistence.NamedQuery;
