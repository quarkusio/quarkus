package io.quarkus.spring.security.deployment.springapp;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

@Service
public class BeanWithBeanMethodChecks {

    @PreAuthorize("@personChecker.isTrue()")
    public String noParamsAlwaysPasses() {
        return "noParamsAlwaysPasses";
    }

    @PreAuthorize("@personChecker.isFalse()")
    public String noParamsNeverPasses() {
        return "noParamsNeverPasses";
    }

    @PreAuthorize("@personChecker.check(#person, #input)")
    public String withParams(String input, Person person) {
        return "withParams";
    }

    @PreAuthorize("@personChecker.check(#person, 'geo')")
    public String withParamAndConstant(Person person) {
        return "withParamAndConstant";
    }

    @PreAuthorize("@personChecker.check(#person, #input)")
    public String anotherWithParams(String input, Person person) {
        return "anotherWithParams";
    }

    @PreAuthorize("@principalChecker.isSame(#input, authentication.principal.username)")
    public String principalChecker(String input) {
        return "principalChecker";
    }

    @PreAuthorize("@principalChecker.isSame(#first, 'geo')")
    public String firstThenSecond(String first, String second) {
        return "firstThenSecond";
    }

    // same expression and same parameter types as the previous method, but the parameters are in another order
    @PreAuthorize("@principalChecker.isSame(#first, 'geo')")
    public String secondThenFirst(String second, String first) {
        return "secondThenFirst";
    }
}
