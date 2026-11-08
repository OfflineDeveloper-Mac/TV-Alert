package com.notifybridge.phone;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class PhoneCommandServer {

    private static final String TAG = "PhoneCommandServer";
    public static final int PORT = 8898;

    private final Context context;
    private ServerSocket serverSocket;
    private boolean isRunning = false;
    private Thread serverThread;

    public PhoneCommandServer(Context context) {
        this.context = context.getApplicationContext();
    }

    public synchronized void start() {
        if (isRunning) return;
        isRunning = true;

        serverThread = new Thread(() -> {
            try {
                serverSocket = new ServerSocket(PORT);
                Log.i(TAG, "PhoneCommandServer listening on port " + PORT);

                while (isRunning && !serverSocket.isClosed()) {
                    try {
                        Socket clientSocket = serverSocket.accept();
                        handleClient(clientSocket);
                    } catch (Exception e) {
                        if (!isRunning) break;
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "ServerSocket error: " + e.getMessage());
            }
        });
        serverThread.start();
    }

    private void handleClient(Socket socket) {
        new Thread(() -> {
            try {
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                OutputStream out = socket.getOutputStream();

                String line = reader.readLine();
                if (line == null) {
                    socket.close();
                    return;
                }

                String method = "";
                String path = "";
                String[] parts = line.split(" ");
                if (parts.length >= 2) {
                    method = parts[0];
                    path = parts[1];
                }

                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                    // Consume headers
                }

                if (path.startsWith("/ring")) {
                    Log.i(TAG, "Received /ring command from TV!");
                    PhoneRinger.startRinging(context);
                    sendResponse(out, 200, "{\"status\":\"ringing\"}");
                } else if (path.startsWith("/stop")) {
                    Log.i(TAG, "Received /stop command from TV!");
                    PhoneRinger.stopRinging(context);
                    sendResponse(out, 200, "{\"status\":\"stopped\"}");
                } else if (path.startsWith("/ping")) {
                    sendResponse(out, 200, "{\"status\":\"online\",\"ringing\":" + PhoneRinger.isRinging() + "}");
                } else {
                    sendResponse(out, 404, "{\"error\":\"Not Found\"}");
                }

                out.flush();
                socket.close();
            } catch (Exception e) {
                Log.e(TAG, "Client error: " + e.getMessage());
            }
        }).start();
    }

    private void sendResponse(OutputStream out, int statusCode, String jsonBody) throws Exception {
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        String header = "HTTP/1.1 " + statusCode + " OK\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: " + bytes.length + "\r\n" +
                "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
    }

    public synchronized void stop() {
        isRunning = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {}
    }
}
