package com.o3.server;

import com.sun.net.httpserver.*;
import org.json.JSONArray;
import org.json.JSONObject;

import javax.net.ssl.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;
import java.util.concurrent.Executors;

public class Server implements HttpHandler {

	private final UserAuthenticator authenticator;
	private final MessageDatabase db;

	public Server(UserAuthenticator auth) {
		this.authenticator = auth;
		this.db = MessageDatabase.getInstance();
	}

	@Override
	public void handle(HttpExchange exchange) throws IOException {
		String method = exchange.getRequestMethod();
		// Get the path from the request URI
		String path = exchange.getRequestURI().getPath();

		if (!"GET".equalsIgnoreCase(method) && !"POST".equalsIgnoreCase(method) && !"PUT".equalsIgnoreCase(method)) {
			exchange.sendResponseHeaders(405, -1);
			return;
		}

		if ("GET".equalsIgnoreCase(method)) {
			handleGet(exchange);
		} else if ("PUT".equalsIgnoreCase(method)) {
			handlePut(exchange);
		} else if ("POST".equalsIgnoreCase(method)) {
			if ("/datarecord/partial".equals(path)) {
				handlePartial(exchange);
			} else {
				handlePost(exchange);
			}
		}
	}

	private void handleGet(HttpExchange exchange) throws IOException {
		try {
			List<ObservationRecord> messages = db.loadMessages();
			if (messages.isEmpty()) {
				exchange.sendResponseHeaders(204, -1);
				return;
			}

			JSONArray responseArray = new JSONArray();

			for (ObservationRecord r : messages) {
				JSONObject obj = new JSONObject();
				obj.put("target_body_name", r.getTargetBodyName());
				obj.put("center_body_name", r.getCenterBodyName());
				obj.put("epoch", r.getEpoch());

				if (r.getOrbitalElements() != null)
					obj.put("orbital_elements", r.getOrbitalElements());

				if (r.getStateVector() != null)
					obj.put("state_vector", r.getStateVector());

				JSONObject metadata = new JSONObject();
				metadata.put("record_owner", r.getRecordOwner());
				metadata.put("record_payload", r.getRecordPayload());
				metadata.put("id", r.getId());

				if (r.getRecordTimeReceived() != null)
					metadata.put("record_time_received",
							r.getRecordTimeReceived().format(DateTimeFormatter.ISO_INSTANT));

				if (r.getObservatory() != null)
					metadata.put("observatory", r.getObservatory());

				if (r.getUpdateReason() != null) {
					metadata.put("update_reason", r.getUpdateReason());
				}
				if (r.getEditedTimestamp() != null) {
					metadata.put("edited", r.getEditedTimestamp());
				}

				obj.put("metadata", metadata);
				responseArray.put(obj);
			}

			byte[] bytes = responseArray.toString().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, bytes.length);

			try (OutputStream os = exchange.getResponseBody()) {
				os.write(bytes);
			}

		} catch (Exception e) {
			exchange.sendResponseHeaders(500, -1);
		}
	}

	private void handlePost(HttpExchange exchange) throws IOException {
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

			// Validate required fields
			if (!json.has("target_body_name") || !json.has("center_body_name") || !json.has("epoch")) {
				exchange.sendResponseHeaders(400, -1);
				return;
			}

			String target = json.getString("target_body_name").trim();
			String center = json.getString("center_body_name").trim();
			String epoch = json.getString("epoch").trim();

			if (target.isEmpty() || center.isEmpty() || epoch.isEmpty()) {
				exchange.sendResponseHeaders(400, -1);
				return;
			}

			JSONObject orbital = json.optJSONObject("orbital_elements");
			JSONObject state = json.optJSONObject("state_vector");

			if (orbital == null && state == null) {
				exchange.sendResponseHeaders(400, -1);
				return;
			}

			// Validate orbital elements
			if (orbital != null) {
				String[] orbFields = {
						"semi_major_axis_au",
						"eccentricity",
						"inclination_deg",
						"longitude_ascending_node_deg",
						"argument_of_periapsis_deg",
						"mean_anomaly_deg"
				};
				for (String f : orbFields) {
					if (!orbital.has(f) || !(orbital.get(f) instanceof Number)) {
						exchange.sendResponseHeaders(400, -1);
						return;
					}
				}
			}

			// Validate state vector
			if (state != null) {
				String[] stateFields = { "position_au", "velocity_au_per_day" };
				for (String f : stateFields) {
					if (!state.has(f) || !(state.get(f) instanceof JSONArray)) {
						exchange.sendResponseHeaders(400, -1);
						return;
					}
					JSONArray arr = state.getJSONArray(f);
					for (int i = 0; i < arr.length(); i++) {
						if (!(arr.get(i) instanceof Number)) {
							exchange.sendResponseHeaders(400, -1);
							return;
						}
					}
				}
			}

			// Get username from Authorization header
			String authHeader = exchange.getRequestHeaders().getFirst("Authorization");
			String username = "unknown";
			if (authHeader != null) {
				String decoded = new String(
						java.util.Base64.getDecoder().decode(authHeader.split(" ")[1]));
				username = decoded.split(":")[0];
			}

			String nickname = authenticator.getUser(username) != null
					? authenticator.getUser(username).getNickname()
					: "unknown";

			// Build record
			ObservationRecord record = new ObservationRecord();
			record.setTargetBodyName(target);
			record.setCenterBodyName(center);
			record.setEpoch(epoch);
			record.setOrbitalElements(orbital);
			record.setStateVector(state);
			record.setRecordOwner(nickname);

			JSONObject metadata = json.optJSONObject("metadata");
			String payload = (metadata != null && metadata.has("record_payload"))
					? metadata.getString("record_payload")
					: "";
			record.setRecordPayload(payload);

			// ===== Validate observatory if provided =====
			if (metadata != null && metadata.has("observatory")) {
				JSONArray observatories = metadata.getJSONArray("observatory");
				for (int i = 0; i < observatories.length(); i++) {
					JSONObject obs = observatories.getJSONObject(i);
					if (!obs.has("latitude") || !obs.has("longitude") || !obs.has("observatory_name") ||
							!(obs.get("latitude") instanceof Number) ||
							!(obs.get("longitude") instanceof Number) ||
							!(obs.get("observatory_name") instanceof String)) {
						exchange.sendResponseHeaders(400, -1);
						return;
					}

					if (obs.has("weather")) {
						Object weather = obs.get("weather");
					}
				}
				record.setObservatory(observatories);
			}

			record.setRecordTimeReceived(java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC));
			db.saveMessage(record);
			exchange.sendResponseHeaders(200, -1);

		} catch (Exception e) {
			exchange.sendResponseHeaders(400, -1);
		}
	}

	private void handlePut(HttpExchange exchange) throws IOException {
		try {
			// 1. STRICT QUERY CHECK: Test expects error if there are multiple params or
			// wrong keys
			String query = exchange.getRequestURI().getQuery();
			if (query == null || !query.matches("^id=\\d+$")) {
				exchange.sendResponseHeaders(400, -1);
				return;
			}
			int id = Integer.parseInt(query.split("=")[1]);

			// 2. Auth & Ownership
			String authHeader = exchange.getRequestHeaders().getFirst("Authorization");
			String username = new String(java.util.Base64.getDecoder().decode(authHeader.split(" ")[1])).split(":")[0];
			String userNickname = authenticator.getUser(username).getNickname();

			String originalOwner = db.getMessageOwner(id);
			if (originalOwner == null) {
				exchange.sendResponseHeaders(404, -1);
				return;
			}
			if (!originalOwner.equals(userNickname)) {
				exchange.sendResponseHeaders(403, -1);
				return;
			}

			// 3. Body Parsing
			String body = new BufferedReader(new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8))
					.lines().collect(Collectors.joining());
			JSONObject json = new JSONObject(body);

			// 4. Update Metadata Logic
			JSONObject metadata = json.optJSONObject("metadata");
			String updateReason = (metadata != null && metadata.has("update_reason"))
					? metadata.getString("update_reason")
					: "N/A";

			// ISO_INSTANT matches the test's "Constants.FORMATTER"
			DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSX")
					.withZone(java.time.ZoneOffset.UTC);
			String editedTime = formatter.format(java.time.Instant.now());

			ObservationRecord record = new ObservationRecord();
			record.setTargetBodyName(json.getString("target_body_name"));
			record.setCenterBodyName(json.getString("center_body_name"));
			record.setEpoch(json.getString("epoch"));
			record.setOrbitalElements(json.optJSONObject("orbital_elements"));
			record.setStateVector(json.optJSONObject("state_vector"));
			record.setRecordPayload(metadata != null ? metadata.optString("record_payload", "") : "");
			record.setObservatory(metadata != null ? metadata.optJSONArray("observatory") : null);

			db.updateMessage(id, record, editedTime, updateReason);
			exchange.sendResponseHeaders(200, -1);

		} catch (Exception e) {
			exchange.sendResponseHeaders(400, -1);
		}
	}

	private void handlePartial(HttpExchange exchange) throws IOException {
		try {
			String body = new BufferedReader(new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8))
					.lines().collect(Collectors.joining());
			JSONObject json = new JSONObject(body);

			boolean hasOrbital = json.has("orbital_elements") && !json.isNull("orbital_elements");
			boolean hasState = json.has("state_vector") && !json.isNull("state_vector");

			// Logic check: Must have exactly one
			if (hasOrbital == hasState) {
				exchange.sendResponseHeaders(400, -1);
				return;
			}

			// Prepare variables for GraphQL
			String query;
			if (hasOrbital) {
				// Convert Orbital -> State Vector
				query = buildOrbitalToStateQuery(json.getJSONObject("orbital_elements"));
			} else {
				// Convert State -> Orbital Elements
				query = buildStateToOrbitalQuery(json.getJSONObject("state_vector"));
			}

			// Call External GraphQL Server
			JSONObject gqlResponse = fetchFromGraphQL(query);

			// Merge the new data into our JSON
			if (hasOrbital) {
				json.put("state_vector",
						gqlResponse.getJSONObject("data").getJSONObject("convert").getJSONObject("state_vector"));
			} else {
				json.put("orbital_elements",
						gqlResponse.getJSONObject("data").getJSONObject("convert").getJSONObject("orbital_elements"));
			}

			processAndSaveCompleteRecord(exchange, json);

		} catch (Exception e) {
			exchange.sendResponseHeaders(400, -1);
		}
	}

	private JSONObject fetchFromGraphQL(String query) throws IOException {
		java.net.URL url = new java.net.URL("http://localhost:4003/graphql");
		java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
		conn.setRequestMethod("POST");
		conn.setRequestProperty("Content-Type", "application/json");
		conn.setRequestProperty("Accept", "application/json");
		conn.setDoOutput(true);

		JSONObject gqlRequestBody = new JSONObject();
		gqlRequestBody.put("query", query);

		try (OutputStream os = conn.getOutputStream()) {
			os.write(gqlRequestBody.toString().getBytes(StandardCharsets.UTF_8));
		}

		int responseCode = conn.getResponseCode();
		InputStream is = (responseCode >= 200 && responseCode < 300)
				? conn.getInputStream()
				: conn.getErrorStream();

		if (is == null) {
			throw new IOException("GraphQL Server returned code: " + responseCode);
		}

		try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
			String response = reader.lines().collect(Collectors.joining());
			return new JSONObject(response);
		}
	}

	private String buildOrbitalToStateQuery(JSONObject oe) {

		return String.format(
				"query { convert(orbital_elements: { " +
						"semi_major_axis_au: %f, eccentricity: %f, inclination_deg: %f, " +
						"longitude_ascending_node_deg: %f, argument_of_periapsis_deg: %f, mean_anomaly_deg: %f " +
						"}) { state_vector { position_au velocity_au_per_day } } }",
				oe.getDouble("semi_major_axis_au"), oe.getDouble("eccentricity"), oe.getDouble("inclination_deg"),
				oe.getDouble("longitude_ascending_node_deg"), oe.getDouble("argument_of_periapsis_deg"),
				oe.getDouble("mean_anomaly_deg"));
	}

	private String buildStateToOrbitalQuery(JSONObject sv) {
		JSONArray pos = sv.getJSONArray("position_au");
		JSONArray vel = sv.getJSONArray("velocity_au_per_day");

		return String.format(
				"query { convert(state_vector: { " +
						"position_au: [%f, %f, %f], velocity_au_per_day: [%f, %f, %f] " +
						"}) { orbital_elements { semi_major_axis_au eccentricity inclination_deg " +
						"longitude_ascending_node_deg argument_of_periapsis_deg mean_anomaly_deg } } }",
				pos.getDouble(0), pos.getDouble(1), pos.getDouble(2),
				vel.getDouble(0), vel.getDouble(1), vel.getDouble(2));
	}

	private void processAndSaveCompleteRecord(HttpExchange exchange, JSONObject json)
			throws IOException, java.sql.SQLException {
		// 1. Extract metadata/nickname logic exactly like your handlePost
		String authHeader = exchange.getRequestHeaders().getFirst("Authorization");
		String username = new String(java.util.Base64.getDecoder().decode(authHeader.split(" ")[1])).split(":")[0];
		String nickname = authenticator.getUser(username).getNickname();

		// 2. Build ObservationRecord
		ObservationRecord record = new ObservationRecord();
		record.setTargetBodyName(json.getString("target_body_name"));
		record.setCenterBodyName(json.getString("center_body_name"));
		record.setEpoch(json.getString("epoch"));
		record.setOrbitalElements(json.getJSONObject("orbital_elements"));
		record.setStateVector(json.getJSONObject("state_vector"));
		record.setRecordOwner(nickname);

		JSONObject metadata = json.optJSONObject("metadata");
		record.setRecordPayload(metadata != null ? metadata.optString("record_payload", "") : "");
		record.setObservatory(metadata != null ? metadata.optJSONArray("observatory") : null);
		record.setRecordTimeReceived(java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC));

		// 3. Save to DB
		db.saveMessage(record);
		exchange.sendResponseHeaders(200, -1);
	}

	// ===== SSL Context =====
	private static SSLContext createSSLContext(String keystorePath, char[] password) throws Exception {
		KeyStore ks = KeyStore.getInstance("JKS");
		ks.load(new FileInputStream(keystorePath), password);

		KeyManagerFactory kmf = KeyManagerFactory.getInstance("SunX509");
		kmf.init(ks, password);

		TrustManagerFactory tmf = TrustManagerFactory.getInstance("SunX509");
		tmf.init(ks);

		SSLContext ssl = SSLContext.getInstance("TLS");
		ssl.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
		return ssl;
	}

	public static void main(String[] args) {
		if (args.length < 2) {
			System.err.println("Usage: java Server <keystore> <password>");
			System.exit(1);
		}

		String keystorePath = args[0];
		char[] password = args[1].toCharArray();

		String dbPath = System.getenv("DATABASE_PATH");
		if (dbPath == null) {
			System.err.println("DATABASE_PATH environment variable not set!");
			System.exit(1);
		}

		try {
			MessageDatabase.getInstance().open(dbPath);

			HttpsServer server = HttpsServer.create(new InetSocketAddress(8001), 0);
			SSLContext sslContext = createSSLContext(keystorePath, password);

			server.setHttpsConfigurator(new HttpsConfigurator(sslContext) {
				@Override
				public void configure(HttpsParameters params) {
					SSLParameters sslParams = getSSLContext().getDefaultSSLParameters();
					params.setSSLParameters(sslParams);
				}
			});

			UserAuthenticator auth = new UserAuthenticator();
			server.createContext("/datarecord", new Server(auth)).setAuthenticator(auth);
			server.createContext("/registration", new RegistrationHandler(auth));

			server.createContext("/collections", new CollectionsHandler(auth)).setAuthenticator(auth);

			// ===== Use multi-threading =====
			server.setExecutor(Executors.newCachedThreadPool());
			server.start();

			System.out.println("HTTPS server started on port 8001");

		} catch (Exception e) {
			e.printStackTrace();
		}
	}
}