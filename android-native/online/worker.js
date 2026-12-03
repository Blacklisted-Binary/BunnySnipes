const ROOM_CODE = /^[A-Za-z0-9_-]{24,48}$/;
const MAX_MESSAGE_BYTES = 16_384;
const BOARD_COLUMNS = 10;
const BOARD_ROWS = 18;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/health") {
      return Response.json({ service: "bunnysnipes-rooms", status: "ok" });
    }

    const roomCode = url.pathname.startsWith("/room/") ? url.pathname.slice(6) : "";
    if (!ROOM_CODE.test(roomCode)) return new Response("Not found", { status: 404 });
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
      return new Response("WebSocket upgrade required", { status: 426 });
    }

    const id = env.GAME_ROOMS.idFromName(roomCode);
    return env.GAME_ROOMS.get(id).fetch(request);
  },
};

export class GameRoom {
  constructor(state) {
    this.state = state;
    this.players = new Map();
  }

  async fetch(request) {
    if (this.players.size >= 2) return new Response("Room is full", { status: 429 });
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    const player = { socket: server, number: 0, lastInputAt: 0, lastSnapshotAt: 0 };
    server.accept();
    this.players.set(server, player);
    server.addEventListener("message", (event) => this.onMessage(player, event.data));
    server.addEventListener("close", () => this.onClose(player));
    server.addEventListener("error", () => this.onClose(player));
    return new Response(null, { status: 101, webSocket: client });
  }

  onMessage(player, raw) {
    if (typeof raw !== "string" ||
        new TextEncoder().encode(raw).byteLength > MAX_MESSAGE_BYTES) {
      return this.reject(player, "Message is too large.");
    }
    let message;
    try {
      message = JSON.parse(raw);
    } catch {
      return this.reject(player, "Invalid room message.");
    }

    if (!player.number) {
      if (message.type !== "hello" || typeof message.name !== "string" ||
          message.name.length > 24) {
        return this.reject(player, "Invalid room handshake.");
      }
      const occupied = [...this.players.values()].filter((entry) => entry.number);
      if (occupied.length >= 2) return this.reject(player, "This room is full.");
      player.number = occupied.length + 1;
      this.send(player, { type: "waiting", player: player.number });
      if (occupied.length === 1) {
        this.send(occupied[0], { type: "ready", player: occupied[0].number });
        this.send(player, { type: "ready", player: player.number });
      }
      return;
    }

    if (player.number === 2 && isValidInput(message)) {
      const now = Date.now();
      if (now - player.lastInputAt < 25) return;
      player.lastInputAt = now;
      this.sendPlayer(1, {
        type: "input",
        player: 2,
        x: message.x,
        y: message.y,
      });
      return;
    }

    if (player.number === 1 && isValidSnapshot(message)) {
      const now = Date.now();
      if (now - player.lastSnapshotAt < 50) return;
      player.lastSnapshotAt = now;
      this.sendPlayer(2, {
        type: "snapshot",
        player1: copyState(message.player1),
        player2: copyState(message.player2),
      });
      return;
    }

    this.reject(player, "Message is not allowed for this player.");
  }

  onClose(player) {
    if (!this.players.delete(player.socket)) return;
    for (const other of this.players.values()) {
      this.send(other, { type: "room_error", message: "The other player left the room." });
      try {
        other.socket.close(1000, "Room ended");
      } catch {
        this.players.delete(other.socket);
      }
    }
    this.players.clear();
  }

  sendPlayer(number, message) {
    for (const player of this.players.values()) {
      if (player.number === number) this.send(player, message);
    }
  }

  send(player, message) {
    if (player.socket.readyState !== 1) return;
    player.socket.send(JSON.stringify(message));
  }

  reject(player, message) {
    this.send(player, { type: "room_error", message });
    try {
      player.socket.close(1008, "Invalid room message");
    } catch {
      this.onClose(player);
    }
  }
}

export function isValidInput(message) {
  return message.type === "input" && message.player === 2 &&
    Number.isInteger(message.x) && Number.isInteger(message.y) &&
    Math.abs(message.x) + Math.abs(message.y) === 1;
}

export function isValidSnapshot(message) {
  if (message.type !== "snapshot" || !validState(message.player1) ||
      !validState(message.player2)) return false;
  return true;
}

function validState(state) {
  if (!state || state.columns !== BOARD_COLUMNS || state.rows !== BOARD_ROWS ||
      !Array.isArray(state.snake) || state.snake.length < 1 ||
      state.snake.length > BOARD_COLUMNS * BOARD_ROWS ||
      !Number.isInteger(state.score) || state.score < 0 ||
      !Number.isInteger(state.level) || state.level < 1 ||
      !Number.isInteger(state.lives) || state.lives < 0 || state.lives > 20 ||
      !Number.isInteger(state.levelScore) || state.levelScore < 0 ||
      !Number.isInteger(state.target) || state.target < 1 || state.target > 30 ||
      !Number.isInteger(state.remainingMs) || state.remainingMs < 0 ||
      state.remainingMs > 90_000 || typeof state.running !== "boolean" ||
      typeof state.gameOver !== "boolean" ||
      (state.gameOver && state.running) ||
      !Number.isInteger(state.directionX) || !Number.isInteger(state.directionY) ||
      Math.abs(state.directionX) + Math.abs(state.directionY) !== 1) return false;
  if (!isCell(state.foodX, state.foodY)) return false;
  const occupied = new Set();
  return state.snake.every((point) => {
    if (!Array.isArray(point) || point.length !== 2 ||
        !isCell(point[0], point[1]) ||
        (point[0] === state.foodX && point[1] === state.foodY)) return false;
    const cell = point[1] * BOARD_COLUMNS + point[0];
    if (occupied.has(cell)) return false;
    occupied.add(cell);
    return true;
  });
}

function copyState(state) {
  return {
    columns: state.columns,
    rows: state.rows,
    score: state.score,
    level: state.level,
    lives: state.lives,
    levelScore: state.levelScore,
    target: state.target,
    foodX: state.foodX,
    foodY: state.foodY,
    directionX: state.directionX,
    directionY: state.directionY,
    remainingMs: state.remainingMs,
    running: state.running,
    gameOver: state.gameOver,
    snake: state.snake.map((point) => [point[0], point[1]]),
  };
}

function isCell(x, y) {
  return Number.isInteger(x) && Number.isInteger(y) &&
    x >= 0 && x < BOARD_COLUMNS && y >= 0 && y < BOARD_ROWS;
}
