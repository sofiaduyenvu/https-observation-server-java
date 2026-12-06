package com.o3.server;

import org.json.JSONArray;
import org.json.JSONObject;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

public class ObservationRecord {

    private int id;
    private String targetBodyName;
    private String centerBodyName;
    private String epoch;
    private JSONObject orbitalElements;
    private JSONObject stateVector;
    private ZonedDateTime recordTimeReceived;
    private String recordOwner;
    private String recordPayload;
    private JSONArray observatory; // NEW FIELD

    private String updateReason;
    private String editedTimestamp;

    public String getUpdateReason() {
        return updateReason;
    }

    public void setUpdateReason(String updateReason) {
        this.updateReason = updateReason;
    }

    public String getEditedTimestamp() {
        return editedTimestamp;
    }

    public void setEditedTimestamp(String editedTimestamp) {
        this.editedTimestamp = editedTimestamp;
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getTargetBodyName() {
        return targetBodyName;
    }

    public void setTargetBodyName(String targetBodyName) {
        this.targetBodyName = targetBodyName;
    }

    public String getCenterBodyName() {
        return centerBodyName;
    }

    public void setCenterBodyName(String centerBodyName) {
        this.centerBodyName = centerBodyName;
    }

    public String getEpoch() {
        return epoch;
    }

    public void setEpoch(String epoch) {
        this.epoch = epoch;
    }

    public JSONObject getOrbitalElements() {
        return orbitalElements;
    }

    public void setOrbitalElements(JSONObject orbitalElements) {
        this.orbitalElements = orbitalElements;
    }

    public JSONObject getStateVector() {
        return stateVector;
    }

    public void setStateVector(JSONObject stateVector) {
        this.stateVector = stateVector;
    }

    public ZonedDateTime getRecordTimeReceived() {
        return recordTimeReceived;
    }

    public void setRecordTimeReceived(ZonedDateTime recordTimeReceived) {
        this.recordTimeReceived = recordTimeReceived;
    }

    public String getRecordOwner() {
        return recordOwner;
    }

    public void setRecordOwner(String recordOwner) {
        this.recordOwner = recordOwner;
    }

    public String getRecordPayload() {
        return recordPayload;
    }

    public void setRecordPayload(String recordPayload) {
        this.recordPayload = recordPayload;
    }

    public JSONArray getObservatory() {
        return observatory;
    }

    public void setObservatory(JSONArray observatory) {
        this.observatory = observatory;
    }

    public long dateAsInt() {
        return recordTimeReceived.toInstant().toEpochMilli();
    }

    public void setSent(long epochMilli) {
        recordTimeReceived = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMilli), ZoneOffset.UTC);
    }
}