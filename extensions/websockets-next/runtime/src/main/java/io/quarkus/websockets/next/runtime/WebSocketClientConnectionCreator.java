package io.quarkus.websockets.next.runtime;

import io.quarkus.arc.BeanCreator;
import io.quarkus.arc.SyntheticCreationalContext;
import io.quarkus.websockets.next.WebSocketClientConnection;
import io.quarkus.websockets.next.WebSocketClientException;
import io.smallrye.common.vertx.VertxContext;
import io.vertx.core.Context;
import io.vertx.core.Vertx;

/**
 * Creates the {@link WebSocketClientConnection} bean from the connection of the current Vert.x duplicated context.
 */
public class WebSocketClientConnectionCreator implements BeanCreator<Object> {

    @Override
    public Object create(SyntheticCreationalContext<Object> context) {
        Context vertxContext = Vertx.currentContext();
        if (vertxContext != null && VertxContext.isDuplicatedContext(vertxContext)) {
            Object connection = ContextSupport.WebSocketContextLocalsProvider.WEB_SOCKET_CONN_LOCAL.get(vertxContext);
            if (connection != null) {
                return connection;
            }
        }
        throw new WebSocketClientException("Unable to obtain the connection from the Vert.x duplicated context");
    }
}
