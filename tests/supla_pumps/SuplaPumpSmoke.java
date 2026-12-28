package com.edwinkarolczyk.edhome;

import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;

public final class SuplaPumpSmoke {
    private static JSONObject relay(boolean on) throws Exception {
        return new JSONObject().put("id", 1).put("iodeviceId", 2).put("channelNumber", 0)
            .put("caption", JSONObject.NULL).put("typeId", 2900).put("functionId", 130)
            .put("state", new JSONObject().put("connected", true).put("on", on))
            .put("possibleActions", new JSONArray()
                .put(new JSONObject().put("name", "TURN_ON"))
                .put(new JSONObject().put("name", "TURN_OFF")));
    }

    private static final class Fake implements SuplaPumpControl.Transport {
        JSONObject before;
        JSONObject after;
        boolean failsSend;
        boolean failsReadback;
        int reads;
        int sends;
        Boolean requested;

        @Override public JSONObject read(long id) throws Exception {
            check(id == 1, "wrong target");
            if (++reads == 1) return before;
            if (failsReadback) throw new IOException("Timeout");
            return after;
        }

        @Override public void send(long id, boolean on) throws Exception {
            check(id == 1, "wrong command target");
            sends++;
            requested = on;
            if (failsSend) throw new IOException("Timeout");
        }
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void rejected(Fake f, String identity, SuplaPumpControl.StillAuthorized auth) throws Exception {
        try {
            SuplaPumpControl.request(f, auth, 1, identity, false, true);
            throw new AssertionError("should reject");
        } catch (IllegalStateException expected) {
            check(f.sends == 0, "sent while blocked");
        }
    }

    public static void main(String[] args) throws Exception {
        JSONObject relay = relay(false);
        String identity = SuplaPumpControl.identity(relay);
        check(!identity.isEmpty() && identity.endsWith("Kanał #1"), "valid relay/null label");
        check(SuplaPumpControl.officialServer("https://svr2.supla.org"), "valid server");
        check(!SuplaPumpControl.officialServer("https://svr2.supla.org.example.com"), "server spoof");
        for (int fn : new int[]{20, 140, 315, 400, 420, 700}) {
            check(SuplaPumpControl.identity(relay(false).put("functionId", fn)).isEmpty(), "unsafe fn " + fn);
        }
        check(SuplaPumpControl.identity(relay(false).put("typeId", 1000)).isEmpty(), "input allowed");
        check(SuplaPumpControl.identity(relay(false).put("possibleActions", new JSONArray())).isEmpty(),
              "unknown actions allowed");
        check(SuplaPumpControl.liveState(relay(false).put("connected", false)) == null, "offline treated as valid");

        Fake f = new Fake();
        f.before = relay;
        f.after = relay(true);
        var ok = SuplaPumpControl.request(f, () -> true, 1, identity, false, true);
        check(ok.sent && Boolean.TRUE.equals(ok.observed) && f.sends == 1 && f.reads == 2, "one command + live verification");

        Fake off = new Fake();
        off.before = relay(true);
        off.after = relay(false);
        var confirmedOff = SuplaPumpControl.request(off, () -> true, 1, identity, true, false);
        check(confirmedOff.sent && Boolean.FALSE.equals(confirmedOff.observed)
              && Boolean.FALSE.equals(off.requested), "explicit off");

        Fake already = new Fake();
        already.before = relay(true);
        var noOp = SuplaPumpControl.request(already, () -> true, 1, identity, false, true);
        check(!noOp.sent && already.sends == 0, "unnecessary command");

        Fake invalid = new Fake();
        invalid.before = relay(false).put("iodeviceId", 9);
        rejected(invalid, identity, () -> true);
        Fake disabled = new Fake();
        disabled.before = relay;
        int[] checks = {0};
        rejected(disabled, identity, () -> ++checks[0] == 1);
        Fake offline = new Fake();
        offline.before = relay(false).put("state", JSONObject.NULL);
        rejected(offline, identity, () -> true);

        Fake unconfirmed = new Fake();
        unconfirmed.before = relay;
        unconfirmed.failsReadback = true;
        var unknown = SuplaPumpControl.request(unconfirmed, () -> true, 1, identity, false, true);
        check(unknown.sent && unknown.observed == null && unconfirmed.sends == 1, "do not retry lost readback");

        Fake timedOut = new Fake();
        timedOut.before = relay;
        timedOut.failsSend = true;
        try {
            SuplaPumpControl.request(timedOut, () -> true, 1, identity, false, true);
            throw new AssertionError("timeout must not be reported as success");
        } catch (IOException expected) {
            check(timedOut.sends == 1 && timedOut.reads == 1, "do not retry unknown send");
        }
        System.out.println("SUPLA pump control: relay identity, permissions, online state and single command PASS");
    }
}
