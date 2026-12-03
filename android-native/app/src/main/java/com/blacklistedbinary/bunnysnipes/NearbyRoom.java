package com.blacklistedbinary.bunnysnipes;

import android.content.Context;
import android.os.Build;

import com.google.android.gms.nearby.Nearby;
import com.google.android.gms.nearby.connection.AdvertisingOptions;
import com.google.android.gms.nearby.connection.ConnectionInfo;
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback;
import com.google.android.gms.nearby.connection.ConnectionResolution;
import com.google.android.gms.nearby.connection.ConnectionsClient;
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo;
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback;
import com.google.android.gms.nearby.connection.Payload;
import com.google.android.gms.nearby.connection.PayloadCallback;
import com.google.android.gms.nearby.connection.PayloadTransferUpdate;
import com.google.android.gms.nearby.connection.Strategy;

final class NearbyRoom {
    interface Listener {
        void onStatus(String message);
        void onEndpointFound(String endpointId, String name);
        void onIncomingRequest(String endpointId, String name, String verificationCode, boolean hosting);
        void onConnected(String endpointId);
        void onDisconnected();
        void onPayload(byte[] bytes);
    }

    private final ConnectionsClient client;
    private final String serviceId;
    private final String localName;
    private final Listener listener;
    private String connectedEndpoint;
    private boolean hosting;
    private String pendingEndpoint;

    NearbyRoom(Context context, Listener listener) {
        client = Nearby.getConnectionsClient(context);
        serviceId = context.getPackageName() + ".bunnysnipes.v1";
        String device = Build.MODEL == null ? "Player" : Build.MODEL.trim();
        localName = (device + " • BunnySnipes").substring(0,
                Math.min(32, (device + " • BunnySnipes").length()));
        this.listener = listener;
    }

    void startHost() {
        hosting = true;
        listener.onStatus("Making a nearby room…");
        client.startAdvertising(localName, serviceId, lifecycle,
                new AdvertisingOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build())
                .addOnSuccessListener(unused -> listener.onStatus("Room open. Waiting for a nearby player…"))
                .addOnFailureListener(error -> listener.onStatus("Could not open nearby play: " + error.getMessage()));
    }

    void findPlayer() {
        hosting = false;
        listener.onStatus("Looking for nearby BunnySnipes players…");
        client.startDiscovery(serviceId, discovery,
                new com.google.android.gms.nearby.connection.DiscoveryOptions.Builder()
                        .setStrategy(Strategy.P2P_POINT_TO_POINT).build())
                .addOnFailureListener(error -> listener.onStatus("Nearby discovery failed: " + error.getMessage()));
    }

    void accept(String endpointId, boolean accept) {
        if (accept) {
            client.acceptConnection(endpointId, payloadCallback)
                    .addOnFailureListener(error -> listener.onStatus("Could not accept player: " + error.getMessage()));
        } else {
            client.rejectConnection(endpointId);
            if (endpointId.equals(pendingEndpoint)) pendingEndpoint = null;
        }
    }

    void connectToEndpoint(String endpointId) {
        if (hosting || !endpointId.equals(pendingEndpoint)) return;
        client.requestConnection(localName, endpointId, lifecycle)
                .addOnFailureListener(error -> {
                    pendingEndpoint = null;
                    listener.onStatus("Could not request connection: " + error.getMessage());
                });
    }

    void dismissEndpoint(String endpointId) {
        if (endpointId.equals(pendingEndpoint)) pendingEndpoint = null;
    }

    void send(byte[] data) {
        if (connectedEndpoint == null || data == null || data.length > 16_384) return;
        client.sendPayload(connectedEndpoint, Payload.fromBytes(data))
                .addOnFailureListener(error -> listener.onStatus("Nearby message failed: " + error.getMessage()));
    }

    boolean connected() {
        return connectedEndpoint != null;
    }

    void stop() {
        client.stopAdvertising();
        client.stopDiscovery();
        client.stopAllEndpoints();
        connectedEndpoint = null;
        pendingEndpoint = null;
    }

    private final EndpointDiscoveryCallback discovery = new EndpointDiscoveryCallback() {
        @Override public void onEndpointFound(String endpointId, DiscoveredEndpointInfo info) {
            if (connectedEndpoint != null || pendingEndpoint != null) return;
            pendingEndpoint = endpointId;
            listener.onEndpointFound(endpointId, info.getEndpointName());
        }

        @Override public void onEndpointLost(String endpointId) {
            if (endpointId.equals(pendingEndpoint)) pendingEndpoint = null;
            if (connectedEndpoint == null) listener.onStatus("Player moved out of range.");
        }
    };

    private final ConnectionLifecycleCallback lifecycle = new ConnectionLifecycleCallback() {
        @Override public void onConnectionInitiated(String endpointId, ConnectionInfo info) {
            listener.onIncomingRequest(endpointId, info.getEndpointName(),
                    info.getAuthenticationToken(), hosting);
        }

        @Override public void onConnectionResult(String endpointId, ConnectionResolution result) {
            if (result.getStatus().isSuccess()) {
                connectedEndpoint = endpointId;
                pendingEndpoint = null;
                client.stopAdvertising();
                client.stopDiscovery();
                listener.onConnected(endpointId);
            } else {
                pendingEndpoint = null;
                listener.onStatus("Nearby connection failed. Try again when both devices are nearby.");
            }
        }

        @Override public void onDisconnected(String endpointId) {
            if (endpointId.equals(connectedEndpoint)) {
                connectedEndpoint = null;
                pendingEndpoint = null;
                listener.onDisconnected();
            }
        }
    };

    private final PayloadCallback payloadCallback = new PayloadCallback() {
        @Override public void onPayloadReceived(String endpointId, Payload payload) {
            byte[] data = payload.asBytes();
            if (data != null && data.length <= 16_384) listener.onPayload(data);
        }

        @Override public void onPayloadTransferUpdate(String endpointId, PayloadTransferUpdate update) {}
    };
}
