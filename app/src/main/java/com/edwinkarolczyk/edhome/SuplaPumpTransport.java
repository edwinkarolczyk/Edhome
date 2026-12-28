package com.edwinkarolczyk.edhome;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

final class SuplaPumpTransport implements SuplaPumpControl.Transport {
    private static final int MAX_BYTES = 256 * 1024;
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build();
    private final String baseUrl;
    private final String token;

    SuplaPumpTransport(String baseUrl, String token) {
        if (!SuplaPumpControl.officialServer(baseUrl))
            throw new IllegalArgumentException("Sterowanie wymaga serwera svrXX.supla.org.");
        if (token == null || token.length() < 16 || token.length() > 4096
                || !token.matches("[A-Za-z0-9+/_=.-]+"))
            throw new IllegalArgumentException("Zapisz prawidłowy osobisty token SUPLA.");
        this.baseUrl = baseUrl;
        this.token = token;
    }

    private Request.Builder channel(long id, String query) {
        if (id <= 0) throw new IllegalArgumentException("Nieprawidłowy identyfikator kanału.");
        return new Request.Builder().url(baseUrl + "/api/v3/channels/" + id + query)
            .header("Accept", "application/json").header("Authorization", "Bearer " + token);
    }

    @Override public JSONObject read(long id) throws Exception {
        Request request = channel(id, "?include=state,connected").get().build();
        try (Response response = HTTP.newCall(request).execute()) {
            require(response, 200);
            ResponseBody body = response.body();
            if (body == null || body.contentLength() > MAX_BYTES)
                throw new IOException("Nieprawidłowa odpowiedź SUPLA.");
            try (InputStream input = body.byteStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = input.read(buffer)) != -1) {
                    if (bytes.size() + n > MAX_BYTES) throw new IOException("Odpowiedź SUPLA jest za duża.");
                    bytes.write(buffer, 0, n);
                }
                return new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            }
        }
    }

    @Override public void send(long id, boolean on) throws Exception {
        String json = on ? "{\"action\":\"TURN_ON\"}" : "{\"action\":\"TURN_OFF\"}";
        RequestBody body = new RequestBody() {
            private final byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            @Override public MediaType contentType() { return MediaType.get("application/json"); }
            @Override public long contentLength() { return bytes.length; }
            @Override public boolean isOneShot() { return true; }
            @Override public void writeTo(okio.BufferedSink sink) throws IOException { sink.write(bytes); }
        };
        Request request = channel(id, "").patch(body).build();
        try (Response response = HTTP.newCall(request).execute()) {
            require(response, 202);
        } catch (Denied rejected) {
            throw rejected;
        } catch (IOException error) {
            throw new IOException("Nie potwierdzono wysłania. Sprawdź stan w SUPLI przed kolejną próbą.");
        }
    }

    private static void require(Response response, int expected) throws IOException {
        int status = response.code();
        if (status == expected) return;
        if (status == 401) throw new Denied("SUPLA nie rozpoznała tokenu (401).");
        if (status == 403)
            throw new Denied("SUPLA nie pozwala na tę operację (403). Sprawdź zakresy tokenu.");
        if (status >= 300 && status < 400) throw new Denied("Nieoczekiwane przekierowanie SUPLA.");
        throw new IOException("SUPLA odpowiedziała kodem " + status + ".");
    }

    private static final class Denied extends IOException {
        Denied(String message) { super(message); }
    }
}
