package io.quarkus.data.hibernate.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Collectors;

import jakarta.data.Order;
import jakarta.data.Sort;
import jakarta.data.page.PageRequest;
import jakarta.transaction.Transactional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.data.hibernate.blocking.BlockingDataQuery;
import io.quarkus.data.hibernate.deployment.QuarkusDataHibernateProcessor;
import io.quarkus.test.QuarkusExtensionTest;

public class SortOnPanacheQueryTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    // the marker written by quarkus-data-processor, checked at build time
                    .addAsResource(QuarkusDataHibernateProcessor.PROCESSOR_MARKER)
                    .addAsResource("application-test.properties", "application.properties")
                    .addClasses(MyEntity.class, MyEntity_.class, _MyEntity.class,
                            _MyEntity._ManagedBlockingQueries.class));

    @Transactional
    void createEntities() {
        MyEntity_.managed().deleteAll();
        for (int i = 0; i < 5; i++) {
            MyEntity entity = new MyEntity();
            entity.foo = "foo" + i;
            entity.bar = "bar" + (4 - i);
            entity.persist();
        }
    }

    @Transactional
    void findAllWithSort() {
        List<MyEntity> sorted = MyEntity_.managed().findAll()
                .sort(Sort.asc("foo"))
                .list();
        assertThat(sorted).hasSize(5);
        assertThat(sorted.get(0).foo).isEqualTo("foo0");
        assertThat(sorted.get(4).foo).isEqualTo("foo4");
    }

    @Transactional
    void findAllWithSortDesc() {
        List<MyEntity> sorted = MyEntity_.managed().findAll()
                .sort(Sort.desc("foo"))
                .list();
        assertThat(sorted.get(0).foo).isEqualTo("foo4");
        assertThat(sorted.get(4).foo).isEqualTo("foo0");
    }

    @Transactional
    void findWithSort() {
        List<MyEntity> sorted = MyEntity_.managed().find("foo", "foo2")
                .sort(Sort.asc("bar"))
                .list();
        assertThat(sorted).hasSize(1);
        assertThat(sorted.get(0).foo).isEqualTo("foo2");
    }

    @Transactional
    void findAllWithNoSort() {
        List<MyEntity> unsorted = MyEntity_.managed().findAll()
                .sort((Order<? super MyEntity>) null)
                .list();
        assertThat(unsorted).hasSize(5);

        unsorted = MyEntity_.managed().findAll()
                .sort((Sort<? super MyEntity>) null)
                .list();
        assertThat(unsorted).hasSize(5);

        unsorted = MyEntity_.managed().findAll()
                .sort(Order.by())
                .list();
        assertThat(unsorted).hasSize(5);
    }

    @Transactional
    void streamWithSort() {
        List<String> names = MyEntity_.managed().findAll()
                .sort(Sort.asc("foo"))
                .stream()
                .map(e -> e.foo)
                .collect(Collectors.toList());
        assertThat(names).containsExactly("foo0", "foo1", "foo2", "foo3", "foo4");
    }

    @Transactional
    void findAllWithPageRequestAndSort() {
        List<MyEntity> page = MyEntity_.managed().findAll()
                .pages().request(PageRequest.ofPage(1, 2, false))
                .sort(Sort.asc("foo"))
                .list();
        assertThat(page).hasSize(2);
        assertThat(page.get(0).foo).isEqualTo("foo0");
        assertThat(page.get(1).foo).isEqualTo("foo1");
    }

    @Transactional
    void findAllWithPageRequestAndEmptyOrder() {
        BlockingDataQuery<MyEntity> query = MyEntity_.managed().findAll()
                .pages().request(PageRequest.ofPage(2, 2, false));
        Order<? super MyEntity> order = Order.by();
        if (!order.sorts().isEmpty()) {
            query = query.sort(order);
        }
        List<MyEntity> page = query.list();
        assertThat(page).hasSize(2);
    }

    @Transactional
    void replaceSort() {
        BlockingDataQuery<MyEntity> query = MyEntity_.managed().findAll()
                .sort(Sort.asc("foo"));
        assertThat(query.list().get(0).foo).isEqualTo("foo0");

        List<MyEntity> resorted = query.sort(Sort.desc("foo")).list();
        assertThat(resorted.get(0).foo).isEqualTo("foo4");
    }

    @Transactional
    void clear() {
        MyEntity_.managed().deleteAll();
    }

    @Test
    void testSortOnPanacheQuery() {
        createEntities();
        findAllWithSort();
        findAllWithSortDesc();
        findWithSort();
        findAllWithNoSort();
        findAllWithPageRequestAndSort();
        findAllWithPageRequestAndEmptyOrder();
        streamWithSort();
        replaceSort();
        clear();
    }
}
