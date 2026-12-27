package com.edwinkarolczyk.edhome;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Only thermometer fields leave native code for the local Sterownia page. */
final class SuplaHeatingSnapshot {
    private SuplaHeatingSnapshot() {}

    static JSONObject fromCache(String server, JSONObject cache) throws JSONException {
        JSONObject result = new JSONObject();
        JSONArray sanitized = new JSONArray();
        result.put("scope", server);
        boolean matches = !server.isEmpty() && server.equals(cache.optString("baseUrl", ""));
        result.put("at", matches ? cache.optLong("fetchedAt", 0L) : 0L);
        result.put("channels", sanitized);
        JSONArray channels = matches ? cache.optJSONArray("channels") : null;
        if (channels == null) return result;
        for (int i = 0; i < channels.length(); i++) {
            JSONObject channel = channels.optJSONObject(i);
            if (channel == null || channel.optLong("id", 0L) <= 0L) continue;
            JSONObject state = channel.optJSONObject("state");
            String fn = channel.optString("function", "").toUpperCase(java.util.Locale.ROOT);
            if ((state == null || !state.has("temperature"))
                    && !fn.contains("THERMOMETER")
                    && !fn.contains("TEMPERATURE")) continue;
            long id = channel.optLong("id", 0L);
            String name = channel.optString("caption", "").trim();
            if (name.isEmpty()) name = channel.optString("name", "").trim();
            if (name.isEmpty()) name = "Kanał " + id;
            if (name.length() > 120) name = name.substring(0, 120);
            JSONObject item = new JSONObject();
            item.put("id", id);
            item.put("name", name);
            item.put("online", state != null && state.optBoolean("connected", true));
            double temp = state != null ? state.optDouble("temperature", Double.NaN) : Double.NaN;
            item.put("temp", Double.isNaN(temp) || Double.isInfinite(temp) ? JSONObject.NULL : temp);
            sanitized.put(item);
        }
        return result;
    }
}
