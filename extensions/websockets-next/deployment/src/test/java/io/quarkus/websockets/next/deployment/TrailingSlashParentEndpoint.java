package io.quarkus.websockets.next.deployment;

import io.quarkus.websockets.next.WebSocket;

@WebSocket(path = "/chat/")
class TrailingSlashParentEndpoint {

    @WebSocket(path = "/room/{id}")
    static class Room {

    }
}
