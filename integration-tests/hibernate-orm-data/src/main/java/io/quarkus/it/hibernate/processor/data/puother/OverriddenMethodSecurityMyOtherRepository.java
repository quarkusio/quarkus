package io.quarkus.it.hibernate.processor.data.puother;

import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.data.repository.Query;
import jakarta.data.repository.Repository;

@Repository(dataStore = "other")
public interface OverriddenMethodSecurityMyOtherRepository extends ParentMethodSecurityParentMyOtherRepository {

    // stricter than the @Authenticated of the parent interface
    @Override
    @RolesAllowed("admin")
    @Query("select e from MyOtherEntity e where e.name like :name")
    List<MyOtherEntity> findByName(String name);

}
