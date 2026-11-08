package com.notifybridge.phone;

import org.json.JSONObject;

public class TvDevice {
    private String id;
    private String name;
    private String ip;
    private int port;
    private boolean enabled;
    private long lastSeen;

    public TvDevice(String name, String ip, int port) {
        this.ip = ip;
        this.port = port > 0 ? port : 8899;
        this.id = this.ip + ":" + this.port;
        this.name = (name != null && !name.trim().isEmpty()) ? name.trim() : "Android TV (" + this.ip + ")";
        this.enabled = true;
        this.lastSeen = System.currentTimeMillis();
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; this.id = this.ip + ":" + this.port; }
    public int getPort() { return port; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public long getLastSeen() { return lastSeen; }
    public void setLastSeen(long lastSeen) { this.lastSeen = lastSeen; }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("id", id);
            obj.put("name", name);
            obj.put("ip", ip);
            obj.put("port", port);
            obj.put("enabled", enabled);
            obj.put("lastSeen", lastSeen);
        } catch (Exception ignored) {}
        return obj;
    }

    public static TvDevice fromJson(JSONObject obj) {
        if (obj == null) return null;
        String ip = obj.optString("ip", "");
        if (ip.isEmpty()) return null;
        int port = obj.optInt("port", 8899);
        String name = obj.optString("name", "Android TV");
        TvDevice dev = new TvDevice(name, ip, port);
        dev.setEnabled(obj.optBoolean("enabled", true));
        dev.setLastSeen(obj.optLong("lastSeen", System.currentTimeMillis()));
        return dev;
    }
}
