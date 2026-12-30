package io.quarkus.it.hibernate.processor.data.puother;

import java.util.List;

import jakarta.data.repository.CrudRepository;
import jakarta.data.repository.Query;
import jakarta.data.repository.Repository;

import io.quarkus.security.Authenticated;

@Authenticated
@Repository(dataStore = "other")
public interface AuthenticatedMyOtherRepository extends CrudRepository<MyOtherEntity, Integer> {

    @Query("select e from MyOtherEntity e where e.name like :name")
    List<MyOtherEntity> findByName(String name);

    // only calls a method inherited from CrudRepository, which the class-level annotation does not secure
    default List<MyOtherEntity> findByNameWithDefaultMethod(String name) {
        return findAll().filter(e -> name.equals(e.name)).toList();
    }

}
