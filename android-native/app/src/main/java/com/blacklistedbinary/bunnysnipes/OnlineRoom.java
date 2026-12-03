package com.blacklistedbinary.bunnysnipes;

import org.json.JSONObject;

import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

final class OnlineRoom {
    interface Listener {
        void onStatus(String message);
        void onOpen();
        void onMessage(JSONObject message);
        void onClosed();
    }

    private static final Pattern ROOM_CODE = Pattern.compile("[A-Za-z0-9_-]{24,48}");
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .pingInterval(java.time.Duration.ofSeconds(20))
            .build();
    private final Listener listener;
    private WebSocket socket;

    OnlineRoom(Listener listener) {
        this.listener = listener;
    }

    boolean connect(String endpoint, String roomCode) {
        if (endpoint == null || !endpoint.startsWith("wss://")) {
            listener.onStatus("Online play is not configured. Set the secure room endpoint in OnlineRoom.java.");
            return false;
        }
        if (roomCode == null || !ROOM_CODE.matcher(roomCode).matches()) {
            listener.onStatus("Room codes must be 24–48 letters, numbers, dashes, or underscores.");
            return false;
        }
        Request request;
        try {
            request = new Request.Builder()
                    .url(endpoint.replaceAll("/+$", "") + "/room/" + roomCode)
                    .build();
        } catch (IllegalArgumentException error) {
            listener.onStatus("The secure room endpoint is invalid.");
            return false;
        }
        listener.onStatus("Connecting to the online room…");
        socket = CLIENT.newWebSocket(request, new WebSocketListener() {
            @Override public void onOpen(WebSocket webSocket, Response response) {
                listener.onOpen();
            }

            @Override public void onMessage(WebSocket webSocket, String text) {
                if (text.length() > 16_384) return;
                try {
                    listener.onMessage(new JSONObject(text));
                } catch (org.json.JSONException error) {
                    listener.onStatus("The room sent an unreadable message.");
                }
            }

            @Override public void onFailure(WebSocket webSocket, Throwable error, Response response) {
                listener.onStatus("Online room unavailable: " + error.getMessage());
                listener.onClosed();
            }

            @Override public void onClosed(WebSocket webSocket, int code, String reason) {
                listener.onClosed();
            }
        });
        return true;
    }

    void send(JSONObject message) {
        if (socket == null || message == null) return;
        String text = message.toString();
        if (text.length() <= 16_384 && !socket.send(text)) {
            listener.onStatus("The online room connection is closing.");
        }
    }

    void close() {
        if (socket != null) {
            socket.close(1000, "Leaving BunnySnipes");
            socket = null;
        }
    }
}
