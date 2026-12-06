package com.o3.server;

import com.sun.net.httpserver.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public class CollectionsHandler implements HttpHandler {
    private final MessageDatabase db = MessageDatabase.getInstance();

    public CollectionsHandler(UserAuthenticator auth) {
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();

        try {
            if ("GET".equalsIgnoreCase(method)) {
                if (path.equals("/collections") || path.equals("/collections/")) {
                    handleListIds(exchange);
                } else {
                    handleGetCollection(exchange, path);
                }
            } else if ("POST".equalsIgnoreCase(method)) {
                if (path.equals("/collections/create")) {
                    handleCreate(exchange);
                } else if (path.equals("/collections/add")) {
                    handleAdd(exchange);
                } else {
                    exchange.sendResponseHeaders(404, -1);
                }
            } else {
                exchange.sendResponseHeaders(405, -1);
            }
        } catch (Exception e) {
            e.printStackTrace(); // Log for debugging
            exchange.sendResponseHeaders(400, -1);
        }
    }

    private void handleListIds(HttpExchange exchange) throws IOException, java.sql.SQLException {
        List<Integer> ids = db.getCollectionIds();
        sendJsonResponse(exchange, new JSONArray(ids).toString(), 200);
    }

    private void handleCreate(HttpExchange exchange) throws IOException, java.sql.SQLException {
        InputStream is = exchange.getRequestBody();
        String body = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))
                .lines().collect(Collectors.joining());

        List<Integer> msgIds = new ArrayList<>();
        // FEATURE 6 FIX: Body can be empty or missing for empty collections
        if (body != null && !body.trim().isEmpty()) {
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) {
                msgIds.add(arr.getInt(i));
            }
        }

        String username = exchange.getPrincipal().getUsername();
        int newId = db.createCollection(username, msgIds);

        JSONObject resp = new JSONObject();
        resp.put("created_collection_id", newId);
        sendJsonResponse(exchange, resp.toString(), 200);
    }

    private void handleAdd(HttpExchange exchange) throws IOException, java.sql.SQLException {
        String body = new BufferedReader(new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8))
                .lines().collect(Collectors.joining());
        JSONObject json = new JSONObject(body);
        int collId = json.getInt("collection_id");
        JSONArray msgs = json.getJSONArray("message_ids");

        List<Integer> msgIds = new ArrayList<>();
        for (int i = 0; i < msgs.length(); i++) {
            msgIds.add(msgs.getInt(i));
        }

        db.addMessagesToCollection(collId, msgIds);
        exchange.sendResponseHeaders(200, -1);
    }

    private void handleGetCollection(HttpExchange exchange, String path) throws IOException, java.sql.SQLException {
        // Correctly parse ID from /collections/{id}
        String[] parts = path.split("/");
        if (parts.length < 3) {
            exchange.sendResponseHeaders(400, -1);
            return;
        }

        try {
            int collId = Integer.parseInt(parts[parts.length - 1]);
            List<ObservationRecord> messages = db.getCollectionMessages(collId);

            JSONArray respArray = new JSONArray();
            for (ObservationRecord r : messages) {
                respArray.put(convertRecordToJson(r));
            }
            sendJsonResponse(exchange, respArray.toString(), 200);
        } catch (NumberFormatException e) {
            exchange.sendResponseHeaders(400, -1);
        }
    }

    private void sendJsonResponse(HttpExchange exchange, String json, int code) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private JSONObject convertRecordToJson(ObservationRecord r) {
        JSONObject obj = new JSONObject();
        obj.put("target_body_name", r.getTargetBodyName());
        obj.put("center_body_name", r.getCenterBodyName());
        obj.put("epoch", r.getEpoch());
        if (r.getOrbitalElements() != null)
            obj.put("orbital_elements", r.getOrbitalElements());
        if (r.getStateVector() != null)
            obj.put("state_vector", r.getStateVector());

        JSONObject meta = new JSONObject();
        meta.put("id", r.getId());
        meta.put("record_owner", r.getRecordOwner());
        meta.put("record_payload", r.getRecordPayload());
        if (r.getRecordTimeReceived() != null) {
            meta.put("record_time_received",
                    r.getRecordTimeReceived().format(java.time.format.DateTimeFormatter.ISO_INSTANT));
        }
        if (r.getObservatory() != null)
            meta.put("observatory", r.getObservatory());
        if (r.getUpdateReason() != null)
            meta.put("update_reason", r.getUpdateReason());
        if (r.getEditedTimestamp() != null)
            meta.put("edited", r.getEditedTimestamp());

        obj.put("metadata", meta);
        return obj;
    }
}