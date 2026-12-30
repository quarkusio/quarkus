package io.quarkus.data.hibernate.deployment.test;

import jakarta.data.repository.Delete;
import jakarta.data.repository.Repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Repositories of other Jakarta Data providers (such as Eclipse JNoSQL), and the interfaces their libraries declare with
 * annotated methods, are not processed by {@code quarkus-data-processor}, so they must not be reported for lacking its
 * marker.
 */
public class ForeignProviderRepositoryTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    // note: the processor marker is deliberately missing
                    .addAsResource("application-test.properties", "application.properties")
                    .addClasses(LibraryRepository.class, ForeignRepository.class));

    @Test
    public void test() {
        // the deployment must succeed
    }

    /** Like Eclipse JNoSQL's {@code NoSQLRepository}: not annotated, only has an annotated method. */
    public interface LibraryRepository<T, K> {
        @Delete
        void delete(T entity);
    }

    @Repository(provider = "Eclipse_JNoSQL")
    public interface ForeignRepository extends LibraryRepository<Object, String> {
    }
}
