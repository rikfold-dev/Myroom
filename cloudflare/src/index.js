export class Room {
  constructor(state, env) {
    this.state = state;
    this.env = env;
  }

  async fetch(request) {
    const upgrade = request.headers.get("Upgrade");
    if (upgrade !== "websocket") {
      return new Response("Myroom relay is online. Connect with WebSocket.", { status: 200 });
    }

    const pair = new WebSocketPair();
    const client = pair[0];
    const server = pair[1];

    this.state.acceptWebSocket(server);
    const role = new URL(request.url).searchParams.get("role") === "pc" ? "pc" : "phone";
    server.serializeAttachment({ role, connectedAt: Date.now() });

    const peers = this.state.getWebSockets().filter((socket) => socket !== server);
    if (peers.length > 0) {
      server.send(JSON.stringify({ type: "peer_online" }));
      this.broadcast({ type: "peer_online" }, server);
    } else {
      server.send(JSON.stringify({ type: "waiting" }));
    }

    return new Response(null, { status: 101, webSocket: client });
  }

  webSocketMessage(ws, message) {
    let data;
    try {
      data = JSON.parse(message);
    } catch {
      ws.send(JSON.stringify({ type: "error", message: "Invalid message" }));
      return;
    }

    if (!data || typeof data.type !== "string") return;

    if (data.type === "unpair") {
      this.broadcast({ type: "unpair" });
      for (const socket of this.state.getWebSockets()) {
        try { socket.close(1000, "Unpaired"); } catch {}
      }
      return;
    }

    if (data.type === "shutdown") {
      // Only a peer holding the unguessable 128-bit room key can reach this room.
      this.broadcast({ type: "shutdown" }, ws);
      return;
    }

    if (data.type === "ping") {
      ws.send(JSON.stringify({ type: "pong" }));
    }
  }

  webSocketClose(ws) {
    this.broadcast({ type: "peer_offline" }, ws);
  }

  webSocketError(ws) {
    this.broadcast({ type: "peer_offline" }, ws);
  }

  broadcast(data, except = null) {
    const payload = JSON.stringify(data);
    for (const socket of this.state.getWebSockets()) {
      if (socket === except) continue;
      try { socket.send(payload); } catch {}
    }
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const match = url.pathname.match(/^\/ws\/([a-f0-9]{32})\/?$/i);

    if (match) {
      if (request.headers.get("Upgrade") !== "websocket") {
        return new Response("WebSocket upgrade required", { status: 426 });
      }
      const roomId = env.ROOMS.idFromName(match[1].toLowerCase());
      return env.ROOMS.get(roomId).fetch(request);
    }

    return new Response("Myroom relay is running. Use /ws/{32-character-key}", {
      headers: { "content-type": "text/plain; charset=utf-8" }
    });
  }
};
