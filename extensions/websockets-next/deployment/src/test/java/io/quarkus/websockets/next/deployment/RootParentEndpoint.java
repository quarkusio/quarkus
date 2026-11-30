package io.quarkus.websockets.next.deployment;

import io.quarkus.websockets.next.WebSocket;

@WebSocket(path = "/")
class RootParentEndpoint {

    @WebSocket(path = "/room")
    static class Room {

    }
}
