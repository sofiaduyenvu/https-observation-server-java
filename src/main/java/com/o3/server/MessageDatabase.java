package com.o3.server;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class MessageDatabase {

    private static MessageDatabase instance;
    private Connection connection;

    private MessageDatabase() {
    }

    public static synchronized MessageDatabase getInstance() {
        if (instance == null) {
            instance = new MessageDatabase();
        }
        return instance;
    }

    public void open(String dbPath) throws SQLException {
        boolean create = !new File(dbPath).exists();
        String url = "jdbc:sqlite:" + dbPath;
        connection = DriverManager.getConnection(url);
        if (create)
            initializeDatabase();
    }

    private void initializeDatabase() throws SQLException {
        if (connection == null)
            return;

        String createUsers = "CREATE TABLE IF NOT EXISTS users (" +
                "username TEXT PRIMARY KEY, password TEXT NOT NULL, email TEXT NOT NULL, nickname TEXT NOT NULL)";

        // UPDATED: Added update_reason and edited_timestamp
        String createMessages = "CREATE TABLE IF NOT EXISTS messages (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "target_body_name TEXT NOT NULL, center_body_name TEXT NOT NULL, epoch TEXT NOT NULL," +
                "orbital_elements TEXT, state_vector TEXT," +
                "record_time_received INTEGER NOT NULL, record_owner TEXT NOT NULL, record_payload TEXT," +
                "observatory TEXT, update_reason TEXT, edited_timestamp TEXT)";

        String createCollections = "CREATE TABLE IF NOT EXISTS collections (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "owner TEXT NOT NULL)";

        String createCollectionMessages = "CREATE TABLE IF NOT EXISTS collection_items (" +
                "collection_id INTEGER, " +
                "message_id INTEGER, " +
                "FOREIGN KEY(collection_id) REFERENCES collections(id), " +
                "FOREIGN KEY(message_id) REFERENCES messages(id))";

        try (Statement stmt = connection.createStatement()) {
            stmt.executeUpdate(createUsers);
            stmt.executeUpdate(createMessages);
            stmt.executeUpdate(createCollections);
            stmt.executeUpdate(createCollectionMessages);
        }
    }

    public boolean addUser(User user) throws SQLException {
        String sql = "INSERT INTO users(username,password,email,nickname) VALUES(?,?,?,?)";
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, user.getUsername());
            stmt.setString(2, user.getPassword());
            stmt.setString(3, user.getEmail());
            stmt.setString(4, user.getNickname());
            stmt.executeUpdate();
            return true;
        } catch (SQLException e) {
            return false;
        }
    }

    public void saveMessage(ObservationRecord msg) throws SQLException {
        String sql = "INSERT INTO messages(" +
                "target_body_name, center_body_name, epoch, orbital_elements, state_vector, " +
                "record_time_received, record_owner, record_payload, observatory) " +
                "VALUES(?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, msg.getTargetBodyName());
            stmt.setString(2, msg.getCenterBodyName());
            stmt.setString(3, msg.getEpoch());
            stmt.setString(4, msg.getOrbitalElements() != null ? msg.getOrbitalElements().toString() : null);
            stmt.setString(5, msg.getStateVector() != null ? msg.getStateVector().toString() : null);
            stmt.setLong(6, msg.dateAsInt());
            stmt.setString(7, msg.getRecordOwner());
            stmt.setString(8, msg.getRecordPayload());
            stmt.setString(9, msg.getObservatory() != null ? msg.getObservatory().toString() : null);
            stmt.executeUpdate();
        }
    }

    public List<ObservationRecord> loadMessages() throws SQLException {
        List<ObservationRecord> list = new ArrayList<>();
        String sql = "SELECT * FROM messages";

        try (Statement stmt = connection.createStatement();
                ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                ObservationRecord r = new ObservationRecord();
                r.setId(rs.getInt("id"));
                r.setTargetBodyName(rs.getString("target_body_name"));
                r.setCenterBodyName(rs.getString("center_body_name"));
                r.setEpoch(rs.getString("epoch"));

                String orbital = rs.getString("orbital_elements");
                if (orbital != null)
                    r.setOrbitalElements(new JSONObject(orbital));

                String state = rs.getString("state_vector");
                if (state != null)
                    r.setStateVector(new JSONObject(state));

                r.setRecordOwner(rs.getString("record_owner"));
                r.setRecordPayload(rs.getString("record_payload"));
                r.setSent(rs.getLong("record_time_received"));

                String obs = rs.getString("observatory");
                if (obs != null)
                    r.setObservatory(new JSONArray(obs));

                r.setUpdateReason(rs.getString("update_reason"));
                r.setEditedTimestamp(rs.getString("edited_timestamp"));

                list.add(r);
            }
        }
        return list;
    }

    public void close() throws SQLException {
        if (connection != null && !connection.isClosed())
            connection.close();
    }

    public String getMessageOwner(int id) throws SQLException {
        String sql = "SELECT record_owner FROM messages WHERE id = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setInt(1, id);
            ResultSet rs = pstmt.executeQuery();
            if (rs.next()) {
                return rs.getString("record_owner");
            }
        }
        return null;
    }

    public void updateMessage(int id, ObservationRecord msg, String editedTimestamp, String updateReason)
            throws SQLException {
        String sql = "UPDATE messages SET target_body_name=?, center_body_name=?, epoch=?, " +
                "orbital_elements=?, state_vector=?, record_payload=?, observatory=?, " +
                "update_reason=?, edited_timestamp=? WHERE id=?";

        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, msg.getTargetBodyName());
            stmt.setString(2, msg.getCenterBodyName());
            stmt.setString(3, msg.getEpoch());
            stmt.setString(4, msg.getOrbitalElements() != null ? msg.getOrbitalElements().toString() : null);
            stmt.setString(5, msg.getStateVector() != null ? msg.getStateVector().toString() : null);
            stmt.setString(6, msg.getRecordPayload());
            stmt.setString(7, msg.getObservatory() != null ? msg.getObservatory().toString() : null);
            stmt.setString(8, updateReason);
            stmt.setString(9, editedTimestamp);
            stmt.setInt(10, id);
            stmt.executeUpdate();
        }
    }

    public List<Integer> getCollectionIds() throws SQLException {
        List<Integer> ids = new ArrayList<>();
        String sql = "SELECT id FROM collections";
        try (Statement stmt = connection.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next())
                ids.add(rs.getInt("id"));
        }
        return ids;
    }

    public int createCollection(String owner, List<Integer> messageIds) throws SQLException {
        connection.setAutoCommit(false); // Start transaction
        try {
            String sqlColl = "INSERT INTO collections(owner) VALUES(?)";
            try (PreparedStatement pstmt = connection.prepareStatement(sqlColl, Statement.RETURN_GENERATED_KEYS)) {
                pstmt.setString(1, owner);
                pstmt.executeUpdate();
                ResultSet rs = pstmt.getGeneratedKeys();
                if (rs.next()) {
                    int collId = rs.getInt(1);
                    if (messageIds != null)
                        addMessagesToCollection(collId, messageIds);
                    connection.commit();
                    return collId;
                }
            }
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(true);
        }
        return -1;
    }

    public void addMessagesToCollection(int collId, List<Integer> messageIds) throws SQLException {
        String sql = "INSERT INTO collection_items(collection_id, message_id) VALUES(?, ?)";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            for (int msgId : messageIds) {
                pstmt.setInt(1, collId);
                pstmt.setInt(2, msgId);
                pstmt.addBatch();
            }
            pstmt.executeBatch();
        }
    }

    public List<ObservationRecord> getCollectionMessages(int collId) throws SQLException {
        List<ObservationRecord> list = new ArrayList<>();
        // Use the specific columns from the 'messages' table
        String sql = "SELECT m.* FROM messages m " +
                "JOIN collection_items ci ON m.id = ci.message_id " +
                "WHERE ci.collection_id = ?";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setInt(1, collId);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    ObservationRecord r = new ObservationRecord();
                    r.setId(rs.getInt("id"));
                    r.setTargetBodyName(rs.getString("target_body_name"));
                    // MATCH YOUR DATABASE COLUMN NAME:
                    r.setCenterBodyName(rs.getString("center_body_name"));
                    r.setEpoch(rs.getString("epoch"));

                    String orbital = rs.getString("orbital_elements");
                    if (orbital != null)
                        r.setOrbitalElements(new JSONObject(orbital));

                    String state = rs.getString("state_vector");
                    if (state != null)
                        r.setStateVector(new JSONObject(state));

                    r.setRecordOwner(rs.getString("record_owner"));
                    r.setRecordPayload(rs.getString("record_payload"));
                    r.setSent(rs.getLong("record_time_received"));

                    String obs = rs.getString("observatory");
                    if (obs != null)
                        r.setObservatory(new JSONArray(obs));

                    r.setUpdateReason(rs.getString("update_reason"));
                    r.setEditedTimestamp(rs.getString("edited_timestamp"));
                    list.add(r);
                }
            }
            return list;
        }
    }
}