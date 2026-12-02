package io.quarkus.data.hibernate.runtime;

import java.util.Map;

import io.quarkus.hibernate.orm.panache.common.runtime.AbstractJpaOperations;
import io.quarkus.runtime.annotations.Recorder;

@Recorder
public class PanacheHibernateRecorder {
    public void setEntityToPersistenceUnit(Map<String, String> blockingPersistenceUnits,
            Map<String, String> reactivePersistenceUnits, boolean incomplete,
            boolean hibernateReactivePresent) {
        AbstractJpaOperations.addEntityTypesToPersistenceUnit(blockingPersistenceUnits, incomplete);
        if (hibernateReactivePresent) {
            io.quarkus.hibernate.reactive.panache.common.runtime.AbstractJpaOperations
                    .addEntityTypesToPersistenceUnit(reactivePersistenceUnits);
        }
    }

    public void setRepositoryClassesToEntityClasses(Map<String, String> repositoryClassesToEntityClasses) {
        AbstractJpaOperations.setRepositoryClassesToEntityClasses(repositoryClassesToEntityClasses);
    }
}
