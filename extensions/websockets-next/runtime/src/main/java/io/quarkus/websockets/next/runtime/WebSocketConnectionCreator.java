package io.quarkus.websockets.next.runtime;

import io.quarkus.arc.BeanCreator;
import io.quarkus.arc.SyntheticCreationalContext;
import io.quarkus.websockets.next.WebSocketConnection;
import io.quarkus.websockets.next.WebSocketServerException;
import io.smallrye.common.vertx.VertxContext;
import io.vertx.core.Context;
import io.vertx.core.Vertx;

/**
 * Creates the {@link WebSocketConnection} bean from the connection of the current Vert.x duplicated context.
 */
public class WebSocketConnectionCreator implements BeanCreator<Object> {

    @Override
    public Object create(SyntheticCreationalContext<Object> context) {
        return currentConnection();
    }

    static Object currentConnection() {
        Context context = Vertx.currentContext();
        if (context != null && VertxContext.isDuplicatedContext(context)) {
            Object connection = ContextSupport.WebSocketContextLocalsProvider.WEB_SOCKET_CONN_LOCAL.get(context);
            if (connection != null) {
                return connection;
            }
        }
        throw new WebSocketServerException("Unable to obtain the connection from the Vert.x duplicated context");
    }
}
