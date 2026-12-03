import assert from "node:assert/strict";
import test from "node:test";

import { GameRoom, isValidInput, isValidSnapshot } from "./worker.js";

function state(x = 4, y = 8) {
  return {
    columns: 10,
    rows: 18,
    score: 0,
    level: 1,
    lives: 3,
    levelScore: 0,
    target: 10,
    foodX: 2,
    foodY: 3,
    directionX: 1,
    directionY: 0,
    remainingMs: 90_000,
    running: true,
    gameOver: false,
    snake: [[x, y]],
  };
}

function fakeSocket() {
  return {
    readyState: 1,
    messages: [],
    send(message) {
      this.messages.push(JSON.parse(message));
    },
    close() {
      this.readyState = 3;
    },
  };
}

test("validates cardinal input from the remote player", () => {
  assert.equal(isValidInput({ type: "input", player: 2, x: -1, y: 0 }), true);
  assert.equal(isValidInput({ type: "input", player: 2, x: 1, y: 1 }), false);
  assert.equal(isValidInput({ type: "input", player: 1, x: 0, y: -1 }), false);
});

test("pairs two players and relays only allowed directions and host snapshots", () => {
  const room = new GameRoom({});
  const hostSocket = fakeSocket();
  const guestSocket = fakeSocket();
  const host = { socket: hostSocket, number: 0, lastInputAt: 0, lastSnapshotAt: 0 };
  const guest = { socket: guestSocket, number: 0, lastInputAt: 0, lastSnapshotAt: 0 };
  room.players.set(hostSocket, host);
  room.players.set(guestSocket, guest);

  room.onMessage(host, JSON.stringify({ type: "hello", name: "Host" }));
  room.onMessage(guest, JSON.stringify({ type: "hello", name: "Guest" }));
  assert.deepEqual(hostSocket.messages.map((message) => message.type), ["waiting", "ready"]);
  assert.deepEqual(guestSocket.messages.map((message) => message.type), ["waiting", "ready"]);
  assert.equal(hostSocket.messages[1].player, 1);
  assert.equal(guestSocket.messages[1].player, 2);

  room.onMessage(guest, JSON.stringify({ type: "input", player: 2, x: 0, y: -1 }));
  assert.equal(hostSocket.messages.at(-1).type, "input");
  room.onMessage(host, JSON.stringify({
    type: "snapshot",
    player1: state(),
    player2: state(5, 9),
  }));
  assert.equal(guestSocket.messages.at(-1).type, "snapshot");
  assert.equal(hostSocket.messages.at(-1).type, "input");
});

test("accepts snapshots only for the fixed, bounded room grid", () => {
  assert.equal(isValidSnapshot({
    type: "snapshot",
    player1: state(),
    player2: state(5, 9),
  }), true);

  assert.equal(isValidSnapshot({
    type: "snapshot",
    player1: state(10, 8),
    player2: state(),
  }), false);
  assert.equal(isValidSnapshot({
    type: "snapshot",
    player1: { ...state(), columns: 200 },
    player2: state(),
  }), false);
  assert.equal(isValidSnapshot({
    type: "snapshot",
    player1: { ...state(), snake: [[4, 8], [4, 8]] },
    player2: state(),
  }), false);
  assert.equal(isValidSnapshot({
    type: "snapshot",
    player1: { ...state(), foodX: 4, foodY: 8 },
    player2: state(),
  }), false);
});
