package com.edwinkarolczyk.edhome;

import org.json.JSONArray;
import org.json.JSONObject;

/** Explicit two-state control of registered circulation relays, independent of simulation. */
final class SuplaPumpControl {

    enum Circuit {
        FIRST("Pompa rozdzielacza 1"),
        SECOND("Pompa rozdzielacza 2"),
        COOLING("Pompa obiegu klimakonwektorów");

        final String label;
        Circuit(String label) { this.label = label; }
    }

    interface Transport {
        JSONObject read(long id) throws Exception;
        void send(long id, boolean on) throws Exception;
    }

    interface StillAuthorized {
        boolean check();
    }

    static final class Result {
        final Boolean observed;
        final boolean sent;
        Result(Boolean observed, boolean sent) {
            this.observed = observed;
            this.sent = sent;
        }
    }

    private SuplaPumpControl() {}

    static boolean officialServer(String url) {
        return url != null && url.matches("https://svr[0-9]+\\.supla\\.org");
    }

    static String label(JSONObject channel) {
        for (String key : new String[]{"caption", "name"}) {
            Object value = channel.opt(key);
            if (!(value instanceof String)) continue;
            String name = ((String) value).trim();
            if (!name.isEmpty() && !"null".equalsIgnoreCase(name))
                return name.length() > 80 ? name.substring(0, 80) : name;
        }
        return "Kanał #" + channel.optLong("id", 0);
    }

    static String identity(JSONObject channel) {
        if (channel == null || channel.optInt("typeId", -1) != 2900
                || channel.optInt("functionId", -1) != 130 || channel.optBoolean("hidden", false)
                || !hasAction(channel, "TURN_ON") || !hasAction(channel, "TURN_OFF")) return "";
        long id = channel.optLong("id", 0);
        long deviceId = channel.optLong("iodeviceId", 0);
        int number = channel.optInt("channelNumber", -1);
        if (id <= 0 || deviceId <= 0 || number < 0) return "";
        return id + ":" + deviceId + ":" + number + ":" + label(channel);
    }

    private static boolean hasAction(JSONObject channel, String expected) {
        JSONArray actions = channel.optJSONArray("possibleActions");
        if (actions == null) return false;
        for (int i = 0; i < actions.length(); i++) {
            JSONObject action = actions.optJSONObject(i);
            if (action != null && expected.equals(action.optString("name", ""))) return true;
        }
        return false;
    }

    static Boolean liveState(JSONObject channel) {
        if (channel == null || Boolean.FALSE.equals(channel.opt("connected"))) return null;
        JSONObject state = channel.optJSONObject("state");
        if (state == null || Boolean.FALSE.equals(state.opt("connected"))) return null;
        if (!Boolean.TRUE.equals(state.opt("connected"))
                && !Boolean.TRUE.equals(channel.opt("connected"))) return null;
        Object on = state.opt("on");
        return on instanceof Boolean ? (Boolean) on : null;
    }

    static Result request(Transport transport, StillAuthorized authorization, long id,
                          String expectedIdentity, boolean expectedState, boolean desired) throws Exception {
        if (id <= 0 || expectedIdentity == null || expectedIdentity.isEmpty() || !authorization.check())
            throw new IllegalStateException("Zmieniono konfigurację. Nie wysłano polecenia.");
        JSONObject before = transport.read(id);
        Boolean actual = liveState(before);
        if (!expectedIdentity.equals(identity(before)) || actual == null)
            throw new IllegalStateException("Przekaźnik jest offline, zmienił się albo nie potwierdził stanu. Nie wysłano polecenia.");
        if (actual == desired) return new Result(actual, false);
        if (actual != expectedState || !authorization.check())
            throw new IllegalStateException("Zmieniono konfigurację lub stan. Nie wysłano polecenia.");

        // One explicit command only. Do not retry, queue or turn a request into TOGGLE.
        transport.send(id, desired);

        // HTTP 202 is acceptance, not proof of change or of water flow.
        try {
            JSONObject after = transport.read(id);
            if (expectedIdentity.equals(identity(after))) return new Result(liveState(after), true);
        } catch (Exception ignored) {
            // The request may still have reached the device; never send it again here.
        }
        return new Result(null, true);
    }
}
