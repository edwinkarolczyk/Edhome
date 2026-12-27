package com.edwinkarolczyk.edhome;

import org.json.JSONArray;
import org.json.JSONObject;

public final class SuplaHeatingSnapshotSmoke {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Invalid sensor snapshot");
    }

    public static void main(String[] args) throws Exception {
        JSONObject cache = new JSONObject("{\"baseUrl\":\"https://a.example\","
                + "\"fetchedAt\":1700000000000,\"secret\":\"never copy\",\"channels\":["
                + "{\"id\":6,\"caption\":\"Pompa\",\"state\":{\"temperature\":38.2,\"connected\":true}},"
                + "{\"id\":7,\"function\":\"THERMOMETER\",\"state\":{\"connected\":false}},"
                + "{\"id\":8,\"state\":{\"temperature\":0}},"
                + "{\"id\":9,\"state\":{\"on\":true}}]}");
        JSONObject same = SuplaHeatingSnapshot.fromCache("https://a.example", cache);
        JSONArray rows = same.getJSONArray("channels");
        check(rows.length() == 3 && !same.has("secret"));
        check(rows.getJSONObject(0).getDouble("temp") == 38.2);
        check(!rows.getJSONObject(1).getBoolean("online") && rows.getJSONObject(1).isNull("temp"));
        check(rows.getJSONObject(2).getDouble("temp") == 0);
        JSONObject other = SuplaHeatingSnapshot.fromCache("https://other.example", cache);
        check(other.getJSONArray("channels").length() == 0 && other.getLong("at") == 0L);
        System.out.println("Sterownia Java: temperatury, 0°C, offline, minimalizacja i izolacja: PASS");
    }
}
