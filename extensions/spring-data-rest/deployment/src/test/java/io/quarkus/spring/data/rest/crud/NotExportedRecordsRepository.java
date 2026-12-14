package io.quarkus.spring.data.rest.crud;

import java.util.Optional;

import org.springframework.data.repository.CrudRepository;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

@RepositoryRestResource(exported = false, path = "not-exported")
public interface NotExportedRecordsRepository extends CrudRepository<Record, Long> {

    // the methods are redeclared without being exported, e.g. to change their return type or to add a query
    @Override
    Iterable<Record> findAll();

    @Override
    Optional<Record> findById(Long id);

    @Override
    void deleteById(Long id);
}
