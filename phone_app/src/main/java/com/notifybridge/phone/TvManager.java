package com.notifybridge.phone;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class TvManager {

    private static final String PREF_NAME = "notifybridge_prefs";
    private static final String KEY_TVS_JSON = "paired_tvs_json";
    private static final String KEY_LEGACY_IP = "tv_ip";

    public static synchronized List<TvDevice> getTvs(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        List<TvDevice> tvs = new ArrayList<>();
        String jsonStr = prefs.getString(KEY_TVS_JSON, null);

        if (jsonStr != null && !jsonStr.trim().isEmpty()) {
            try {
                JSONArray arr = new JSONArray(jsonStr);
                for (int i = 0; i < arr.length(); i++) {
                    TvDevice dev = TvDevice.fromJson(arr.getJSONObject(i));
                    if (dev != null) tvs.add(dev);
                }
            } catch (Exception ignored) {}
        }

        // Migrate legacy single TV IP if present and list is empty
        if (tvs.isEmpty()) {
            String legacyIp = prefs.getString(KEY_LEGACY_IP, "192.168.31.184");
            if (legacyIp != null && !legacyIp.trim().isEmpty()) {
                legacyIp = legacyIp.replaceAll("[^0-9.]", "").trim();
                if (!legacyIp.isEmpty()) {
                    TvDevice defaultTv = new TvDevice("Living Room TV", legacyIp, 8899);
                    tvs.add(defaultTv);
                    saveTvs(context, tvs);
                }
            }
        }

        return tvs;
    }

    public static synchronized void saveTvs(Context context, List<TvDevice> tvs) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        JSONArray arr = new JSONArray();
        for (TvDevice d : tvs) {
            arr.put(d.toJson());
        }
        prefs.edit().putString(KEY_TVS_JSON, arr.toString()).apply();
    }

    public static synchronized void addOrUpdateTv(Context context, TvDevice tv) {
        if (tv == null || tv.getIp() == null || tv.getIp().isEmpty()) return;
        List<TvDevice> list = getTvs(context);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            TvDevice existing = list.get(i);
            if (existing.getId().equalsIgnoreCase(tv.getId()) || existing.getIp().equalsIgnoreCase(tv.getIp())) {
                existing.setName(tv.getName());
                existing.setIp(tv.getIp());
                existing.setLastSeen(System.currentTimeMillis());
                found = true;
                break;
            }
        }
        if (!found) {
            list.add(tv);
        }
        saveTvs(context, list);
    }

    public static synchronized void removeTv(Context context, String id) {
        List<TvDevice> list = getTvs(context);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).getId().equalsIgnoreCase(id)) {
                list.remove(i);
                break;
            }
        }
        saveTvs(context, list);
    }

    public static synchronized void setTvEnabled(Context context, String id, boolean enabled) {
        List<TvDevice> list = getTvs(context);
        for (TvDevice d : list) {
            if (d.getId().equalsIgnoreCase(id)) {
                d.setEnabled(enabled);
                break;
            }
        }
        saveTvs(context, list);
    }

    public static synchronized List<TvDevice> getEnabledTvs(Context context) {
        List<TvDevice> all = getTvs(context);
        List<TvDevice> enabled = new ArrayList<>();
        for (TvDevice d : all) {
            if (d.isEnabled()) enabled.add(d);
        }
        return enabled;
    }
}
