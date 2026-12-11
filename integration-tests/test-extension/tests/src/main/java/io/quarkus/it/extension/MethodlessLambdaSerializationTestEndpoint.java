package io.quarkus.it.extension;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.function.Function;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import io.quarkus.extest.runtime.lambda.MethodlessLambdaHolder;

/**
 * Serializes, deserializes and invokes a lambda registered with a class-scoped {@code LambdaReflectionBuildItem}.
 */
@WebServlet(name = "MethodlessLambdaSerializationTestEndpoint", urlPatterns = "/core/lambda/methodless")
public class MethodlessLambdaSerializationTestEndpoint extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        try {
            final Function<String, String> deserialized = roundTrip(MethodlessLambdaHolder.getLambda());
            resp.getWriter().write(deserialized.apply("SUCCESS"));
        } catch (Exception e) {
            resp.getWriter().write("FAIL: " + e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Function<String, String> roundTrip(Function<String, String> func) throws Exception {
        final ByteArrayOutputStream stream = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(stream)) {
            oos.writeObject(func);
        }
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(stream.toByteArray()))) {
            return (Function<String, String>) ois.readObject();
        }
    }
}
