package com.o3.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.stream.Collectors;

public class RegistrationHandler implements HttpHandler {

    private final UserAuthenticator authenticator;
    private final MessageDatabase db;

    public RegistrationHandler(UserAuthenticator authenticator) {
        this.authenticator = authenticator;
        this.db = MessageDatabase.getInstance();
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {

        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(405, -1);
            return;
        }

        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.equalsIgnoreCase("application/json")) {
            exchange.sendResponseHeaders(415, -1);
            return;
        }

        try {
            String body;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8))) {
                body = reader.lines().collect(Collectors.joining());
            }

            JSONObject json = new JSONObject(body);

            // ===== Validate required fields =====
            if (!json.has("username") || !json.has("password") ||
                    !json.has("email") || !json.has("nickname")) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }

            String username = json.getString("username").trim();
            String password = json.getString("password").trim();
            String email = json.getString("email").trim();
            String nickname = json.getString("nickname").trim();

            if (username.isEmpty() || password.isEmpty() || email.isEmpty() || nickname.isEmpty()) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }

            boolean added = authenticator.addUser(username, password, email, nickname);
            if (!added) {
                exchange.sendResponseHeaders(409, -1); // user exists
                return;
            }

            // Save user to database
            User user = authenticator.getUser(username);
            db.addUser(user);

            exchange.sendResponseHeaders(201, -1);

        } catch (SQLException e) {
            e.printStackTrace();
            exchange.sendResponseHeaders(500, -1);
        } catch (Exception e) {
            byte[] msg = "Invalid JSON or missing fields".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, msg.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(msg);
            }
        }
    }
}