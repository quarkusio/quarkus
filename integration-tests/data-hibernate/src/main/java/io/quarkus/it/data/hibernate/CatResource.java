package io.quarkus.it.data.hibernate;

import java.util.List;

import jakarta.data.restrict.Restrict;
import jakarta.data.restrict.Restriction;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@Path("/cats")
public class CatResource {

    @Inject
    Cat.Repository catRepository;

    @GET
    @Path("/test-restriction")
    @Produces(MediaType.TEXT_PLAIN)
    @Transactional
    public String testRestrictionAPI() {
        // Test null restriction handling - this is the main validation
        try {
            catRepository.find((Restriction<Cat>) null);
            return "FAIL: find(null) should throw IllegalArgumentException";
        } catch (IllegalArgumentException e) {
            if (!"restriction cannot be null".equals(e.getMessage())) {
                return "FAIL: Unexpected exception message: " + e.getMessage();
            }
        }

        try {
            catRepository.list((Restriction<Cat>) null);
            return "FAIL: list(null) should throw IllegalArgumentException";
        } catch (IllegalArgumentException e) {
            if (!"restriction cannot be null".equals(e.getMessage())) {
                return "FAIL: Unexpected exception message: " + e.getMessage();
            }
        }

        try {
            catRepository.count((Restriction<Cat>) null);
            return "FAIL: count(null) should throw IllegalArgumentException";
        } catch (IllegalArgumentException e) {
            if (!"restriction cannot be null".equals(e.getMessage())) {
                return "FAIL: Unexpected exception message: " + e.getMessage();
            }
        }

        try {
            catRepository.delete((Restriction<Cat>) null);
            return "FAIL: delete(null) should throw IllegalArgumentException";
        } catch (IllegalArgumentException e) {
            if (!"restriction cannot be null".equals(e.getMessage())) {
                return "FAIL: Unexpected exception message: " + e.getMessage();
            }
        }

        return "OK";
    }

    @GET
    @Path("/test-restriction-functionality")
    @Produces(MediaType.TEXT_PLAIN)
    @Transactional
    public String testRestrictionFunctionality() {
        // Clean up any existing cats
        catRepository.deleteAll();

        // Create test data
        Cat cat1 = new Cat();
        cat1.name = "Fluffy";
        cat1.age = 3;
        cat1.color = "white";
        catRepository.persist(cat1);

        Cat cat2 = new Cat();
        cat2.name = "Shadow";
        cat2.age = 5;
        cat2.color = "black";
        catRepository.persist(cat2);

        Cat cat3 = new Cat();
        cat3.name = "Whiskers";
        cat3.age = 2;
        cat3.color = "white";
        catRepository.persist(cat3);

        catRepository.flush();

        // Test 1: Find with restriction (single result)
        List<Cat> blackCats = catRepository.find(_Cat.color.equalTo("black")).list();
        if (blackCats.size() != 1) {
            return "FAIL: Expected 1 black cat, found " + blackCats.size();
        }
        if (!"Shadow".equals(blackCats.get(0).name)) {
            return "FAIL: Expected Shadow, found " + blackCats.get(0).name;
        }

        // Test 2: List with restriction (multiple results)
        List<Cat> whiteCats = catRepository.list(_Cat.color.equalTo("white"));
        if (whiteCats.size() != 2) {
            return "FAIL: Expected 2 white cats, found " + whiteCats.size();
        }

        // Test 3: Count with restriction
        long youngCats = catRepository.count(_Cat.age.lessThan(4));
        if (youngCats != 2) {
            return "FAIL: Expected 2 young cats (age < 4), found " + youngCats;
        }

        // Test 4: Complex restriction with multiple conditions
        Restriction<Cat> complexRestriction = Restrict.all(
                _Cat.color.equalTo("white"),
                _Cat.age.greaterThan(2));
        List<Cat> filteredCats = catRepository.list(complexRestriction);
        if (filteredCats.size() != 1) {
            return "FAIL: Expected 1 white cat with age > 2, found " + filteredCats.size();
        }
        if (!"Fluffy".equals(filteredCats.get(0).name)) {
            return "FAIL: Expected Fluffy, found " + filteredCats.get(0).name;
        }

        // Test 5: Delete with restriction
        long deletedCount = catRepository.delete(_Cat.color.equalTo("black"));
        if (deletedCount != 1) {
            return "FAIL: Expected to delete 1 black cat, deleted " + deletedCount;
        }

        // Verify deletion
        long remainingCount = catRepository.count();
        if (remainingCount != 2) {
            return "FAIL: Expected 2 remaining cats, found " + remainingCount;
        }

        return "OK";
    }
}
