package com.edhome.desktop;

import com.google.gson.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

final class DesktopSuplaCloud {
    private static final int LIMIT = 2 * 1024 * 1024;
    record Channel(long id, String label, Double temperature, Boolean connected, Boolean on) {
        Double visibleTemperature() { return Boolean.FALSE.equals(connected) ? null : temperature; }
        @Override public String toString() { return label + " · #" + id; }
    }
    record Snapshot(List<Channel> channels, Instant receivedAt) {
        Snapshot { channels = List.copyOf(channels); }
    }

    static String server(String input) {
        URI uri;
        try { uri = URI.create(input == null ? "" : input.trim()); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException("Nieprawidłowy adres HTTPS SUPLA."); }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !(uri.getPath().isEmpty() || "/".equals(uri.getPath()))
                || uri.getPort() == 0 || uri.getPort() > 65535)
            throw new IllegalArgumentException("Podaj tylko adres HTTPS serwera SUPLA, bez ścieżki.");
        return "https://" + uri.getHost().toLowerCase(Locale.ROOT)
            + (uri.getPort() < 0 || uri.getPort() == 443 ? "" : ":" + uri.getPort());
    }

    static Snapshot fetch(String server, char[] credential) throws IOException {
        if (credential.length < 16) throw new IllegalArgumentException("Wpisz token SUPLA do odczytu kanałów (channels_r).");
        for (char c : credential) if (c <= 32 || c >= 127)
            throw new IllegalArgumentException("Token zawiera niedozwolone znaki lub spacje.");
        var con = (HttpURLConnection) URI.create(server(server) + "/api/channels?include=state").toURL().openConnection();
        con.setInstanceFollowRedirects(false);
        con.setConnectTimeout(8000);
        con.setReadTimeout(10000);
        con.setRequestMethod("GET");
        con.setRequestProperty("Accept", "application/json");
        con.setRequestProperty("X-Accept-Version", "3");
        con.setRequestProperty("Authorization", "Bearer " + new String(credential));
        try {
            int code = con.getResponseCode();
            if (code == 401 || code == 403) throw new IOException("SUPLA odrzuciła token lub uprawnienie channels_r.");
            if (code >= 300 && code < 400) throw new IOException("Serwer przekierowuje. Wpisz właściwy adres SUPLA.");
            if (code != 200) throw new IOException("Serwer SUPLA zwrócił HTTP " + code + ".");
            try (InputStream in = con.getInputStream()) {
                byte[] bytes = in.readNBytes(LIMIT + 1);
                if (bytes.length > LIMIT) throw new IOException("Odpowiedź SUPLA jest za duża.");
                return parse(new String(bytes, StandardCharsets.UTF_8), Instant.now());
            }
        } finally { con.disconnect(); }
    }

    static Snapshot parse(String json, Instant at) throws IOException {
        try {
            JsonElement root = JsonParser.parseString(json);
            JsonElement rows = root.isJsonObject() ? root.getAsJsonObject().get("channels") : root;
            if (rows == null || !rows.isJsonArray()) throw new IOException("Nieprawidłowa lista kanałów SUPLA.");
            List<Channel> channels = new ArrayList<>();
            Set<Long> ids = new HashSet<>();
            for (JsonElement row : rows.getAsJsonArray()) {
                if (!row.isJsonObject()) continue;
                JsonObject item = row.getAsJsonObject();
                long id;
                try { id = Long.parseLong(str(item, "id")); }
                catch (NumberFormatException ignored) { continue; }
                if (id <= 0 || !ids.add(id)) continue;
                JsonObject state = item.has("state") && item.get("state").isJsonObject()
                    ? item.getAsJsonObject("state") : new JsonObject();
                String name = str(item, "caption").strip();
                if (name.isEmpty()) name = str(item, "name").strip();
                if (name.isEmpty()) name = "Kanał " + id;
                name = name.replaceAll("[\\p{Cntrl}]", " ");
                channels.add(new Channel(id, name.substring(0, Math.min(120, name.length())),
                    temperature(state), bool(state, "connected"), bool(state, "on")));
            }
            return new Snapshot(channels, at);
        } catch (JsonParseException ignored) { throw new IOException("SUPLA zwróciła nieprawidłowe dane."); }
    }

    private static Double temperature(JsonObject state) {
        try {
            double n = Double.parseDouble(str(state, "temperature"));
            return Double.isFinite(n) ? n : null;
        } catch (NumberFormatException ignored) { return null; }
    }

    private static String str(JsonObject o, String k) {
        JsonElement v = o.get(k);
        return v != null && v.isJsonPrimitive() ? v.getAsString() : "";
    }

    private static Boolean bool(JsonObject o, String k) {
        return switch (str(o, k).toLowerCase(Locale.ROOT)) {
            case "true", "1" -> true;
            case "false", "0" -> false;
            default -> null;
        };
    }
}
