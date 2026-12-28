package com.edwinkarolczyk.edhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Native-only controls: no token or command bridge to the Sterownia WebView. */
final class SuplaPumpPanel {
    private static final String SETTINGS = "edhome_supla_pumps_local";
    private static final AtomicLong GENERATION = new AtomicLong();
    private static final AtomicBoolean BUSY = new AtomicBoolean();

    private SuplaPumpPanel() {}

    static void invalidate(Context context) {
        GENERATION.incrementAndGet();
        settings(context).edit().clear().apply();
    }

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE);
    }

    static void open(Activity activity, String server) {
        if (!SuplaPumpControl.officialServer(server)) {
            info(activity, "Najpierw zapisz połączenie z serwerem SUPLA (svrXX.supla.org).");
            return;
        }
        final long epoch = GENERATION.get();
        final String token;
        try {
            token = SuplaSecretStore.loadToken(activity);
            if (token.isEmpty()) throw new IllegalStateException();
        } catch (Exception error) {
            info(activity, "Najpierw zapisz osobisty token w SUPLA Cloud.");
            return;
        }
        if (!BUSY.compareAndSet(false, true)) {
            info(activity, "Operacja SUPLA nadal trwa.");
            return;
        }
        new Thread(() -> {
            try {
                JSONArray channels = SuplaCloudClient.fetchChannels(server, token).channels;
                activity.runOnUiThread(() -> {
                    if (usable(activity, epoch)) showCircuits(activity, server, token, channels, epoch);
                });
            } catch (Exception error) {
                activity.runOnUiThread(() -> {
                    if (usable(activity, epoch))
                        info(activity, "Nie pobrano przekaźników. Sprawdź połączenie i uprawnienie „Kanały → Odczyt”.");
                });
            } finally {
                BUSY.set(false);
            }
        }, "edhome-supla-pump-read").start();
    }

    private static void showCircuits(Activity activity, String server, String token,
                                     JSONArray channels, long epoch) {
        List<JSONObject> eligible = new ArrayList<>();
        for (int i = 0; i < channels.length(); i++) {
            JSONObject channel = channels.optJSONObject(i);
            if (!SuplaPumpControl.identity(channel).isEmpty()) eligible.add(channel);
        }
        SuplaPumpControl.Circuit[] circuits = SuplaPumpControl.Circuit.values();
        String[] rows = new String[circuits.length];
        for (int i = 0; i < circuits.length; i++) {
            JSONObject current = mapped(activity, circuits[i], eligible);
            Boolean on = SuplaPumpControl.liveState(current);
            rows[i] = circuits[i].label + " · "
                + (current == null ? "nie przypisano" : on == null ? "offline / brak stanu" : on ? "WŁ." : "WYŁ.");
        }
        new AlertDialog.Builder(activity)
            .setTitle("Ręczne sterowanie obiegami")
            .setItems(rows, (dialog, position) -> {
                if (!usable(activity, epoch)) return;
                SuplaPumpControl.Circuit circuit = circuits[position];
                JSONObject current = mapped(activity, circuit, eligible);
                if (current == null) chooseRelay(activity, circuit, eligible, epoch);
                else showRelay(activity, server, token, circuit, current, eligible, epoch);
            }).setNegativeButton("Zamknij", null).show();
    }

    private static JSONObject mapped(Context activity, SuplaPumpControl.Circuit circuit,
                                     List<JSONObject> eligible) {
        String saved = settings(activity).getString(circuit.name(), "");
        for (JSONObject candidate : eligible) {
            if (saved.equals(SuplaPumpControl.identity(candidate))) return candidate;
        }
        return null;
    }

    private static void chooseRelay(Activity activity, SuplaPumpControl.Circuit circuit,
                                     List<JSONObject> eligible, long epoch) {
        if (eligible.isEmpty()) {
            info(activity, "Nie ma rozpoznanego przekaźnika typu „Włącznik zasilania”. "
                + "Licznik KAISAI i termometr nie są wyjściami do sterowania.");
            return;
        }
        String[] names = new String[eligible.size()];
        for (int i = 0; i < eligible.size(); i++) names[i] = describe(eligible.get(i));
        new AlertDialog.Builder(activity).setTitle("Przypisz: " + circuit.label)
            .setItems(names, (dialog, index) -> {
                if (!usable(activity, epoch)) return;
                JSONObject chosen = eligible.get(index);
                String identity = SuplaPumpControl.identity(chosen);
                long id = chosen.optLong("id");
                for (SuplaPumpControl.Circuit other : SuplaPumpControl.Circuit.values()) {
                    if (other != circuit && settings(activity).getString(other.name(), "")
                            .startsWith(id + ":")) {
                        info(activity, "Ten kanał jest już przypisany do innego obiegu.");
                        return;
                    }
                }
                new AlertDialog.Builder(activity).setTitle("Potwierdź przypisanie przekaźnika")
                    .setMessage(circuit.label + "\n" + describe(chosen)
                        + "\n\nPotwierdź tylko, jeśli to przekaźnik pompy obiegowej, "
                        + "a instalacja pozwala go ręcznie załączać i wyłączać bez zatrzymania "
                        + "przepływu wymaganego przez pompę ciepła. Nie przypisuj zasilania KAISAI.")
                    .setNegativeButton("Anuluj", null)
                    .setPositiveButton("Potwierdzam przypisanie", (confirm, which) -> {
                        if (!usable(activity, epoch)) return;
                        settings(activity).edit().putString(circuit.name(), identity).apply();
                        info(activity, "Przypisano kanał. Nie wysłano polecenia. Otwórz ponownie sterowanie.");
                    }).show();
            }).setNegativeButton("Anuluj", null).show();
    }

    private static void showRelay(Activity activity, String server, String token, SuplaPumpControl.Circuit circuit,
                                  JSONObject relay, List<JSONObject> eligible, long epoch) {
        Boolean on = SuplaPumpControl.liveState(relay);
        AlertDialog.Builder details = new AlertDialog.Builder(activity).setTitle(circuit.label)
            .setMessage(describe(relay) + "\nStan przekaźnika: " + (on == null ? "nieznany" : on ? "WŁ." : "WYŁ.")
                + "\nStan przekaźnika nie jest pomiarem przepływu.")
            .setNegativeButton("Zamknij", null)
            .setNeutralButton("Przypisanie", (dialog, which) -> {
                if (!usable(activity, epoch)) return;
                new AlertDialog.Builder(activity).setTitle(circuit.label)
                    .setItems(new String[]{"Wybierz inny przekaźnik", "Usuń przypisanie"},
                        (actions, option) -> {
                            if (!usable(activity, epoch)) return;
                            if (option == 0) chooseRelay(activity, circuit, eligible, epoch);
                            else {
                                settings(activity).edit().remove(circuit.name()).apply();
                                info(activity, "Usunięto przypisanie. Stan fizycznego przekaźnika nie został zmieniony.");
                            }
                        }).setNegativeButton("Anuluj", null).show();
            });
        if (on != null) {
            boolean desired = !on;
            String action = desired ? "Włącz" : "Wyłącz";
            details.setPositiveButton(action, (dialog, which) ->
                new AlertDialog.Builder(activity).setTitle(action + ": " + circuit.label + "?")
                    .setMessage(describe(relay) + "\nTo polecenie do rzeczywistego przekaźnika, nie do symulacji.")
                    .setNegativeButton("Anuluj", null)
                    .setPositiveButton(action, (confirm, button) ->
                        execute(activity, server, token, circuit, relay, on, desired, epoch)).show());
        }
        details.show();
    }

    private static void execute(Activity activity, String server, String token, SuplaPumpControl.Circuit circuit,
                                JSONObject relay, boolean on, boolean desired, long epoch) {
        String identity = SuplaPumpControl.identity(relay);
        long id = relay.optLong("id");
        Context context = activity.getApplicationContext();
        SuplaPumpControl.StillAuthorized permitted = () ->
            GENERATION.get() == epoch && identity.equals(settings(context).getString(circuit.name(), ""));
        if (!usable(activity, epoch) || identity.isEmpty() || !permitted.check()) return;
        if (!BUSY.compareAndSet(false, true)) {
            info(activity, "Operacja SUPLA nadal trwa.");
            return;
        }
        new Thread(() -> {
            String result;
            try {
                SuplaPumpControl.Result state = SuplaPumpControl.request(
                    new SuplaPumpTransport(server, token), permitted, id, identity, on, desired);
                if (!state.sent) result = "Przekaźnik już ma wybrany stan. Nie wysłano polecenia.";
                else if (state.observed != null && state.observed == desired)
                    result = "SUPLA potwierdziła stan przekaźnika: " + (desired ? "WŁ." : "WYŁ.");
                else result = "SUPLA przyjęła polecenie, ale nie potwierdziła zmiany stanu. "
                    + "Odczytaj stan ponownie. Nie ponawiaj w ciemno.";
            } catch (Exception error) {
                String message = error.getMessage();
                result = message != null && (message.startsWith("SUPLA ") || message.startsWith("Zmieniono ")
                    || message.startsWith("Przekaźnik ") || message.startsWith("Nie potwierdzono "))
                    ? message : "Nie potwierdzono stanu. Sprawdź połączenie i stan przekaźnika w SUPLI.";
            } finally {
                BUSY.set(false);
            }
            final String feedback = result;
            activity.runOnUiThread(() -> {
                if (usable(activity, epoch)) info(activity, feedback);
            });
        }, "edhome-supla-pump-command").start();
    }

    private static String describe(JSONObject channel) {
        return SuplaPumpControl.label(channel) + " (ID " + channel.optLong("id") + ")";
    }

    private static boolean usable(Activity activity, long epoch) {
        return GENERATION.get() == epoch && !activity.isFinishing() && !activity.isDestroyed();
    }

    private static void info(Activity activity, String message) {
        if (!activity.isFinishing() && !activity.isDestroyed())
            new AlertDialog.Builder(activity).setTitle("SUPLA · obiegi")
                .setMessage(message).setPositiveButton("OK", null).show();
    }
}
