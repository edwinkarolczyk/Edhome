package com.edhome.desktop;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

/** Checks the Windows Beta release only; never downloads or starts an installer. */
final class DesktopUpdateCheck {
    static final URI RELEASE = URI.create(
        "https://github.com/edwinkarolczyk/Edhome/releases/tag/desktop-beta-latest");
    private static final URI VERSION = URI.create(
        "https://github.com/edwinkarolczyk/Edhome/releases/download/"
        + "desktop-beta-latest/desktop-version.txt");

    private DesktopUpdateCheck() {}

    static Optional<String> findNewer(String installed) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(5)).build();
        HttpRequest request = HttpRequest.newBuilder(VERSION)
            .timeout(Duration.ofSeconds(12)).GET().build();
        HttpResponse<String> response = client.send(request,
            HttpResponse.BodyHandlers.ofString(StandardCharsets.US_ASCII));
        return fromResponse(installed, response.statusCode(), response.body());
    }

    static Optional<String> fromResponse(String installed, int status, String body) throws IOException {
        if (status != 200) throw new IOException("Serwer aktualizacji: HTTP " + status);
        if (body == null || body.length() > 64) throw new IOException("Nieprawidłowa wersja wydania.");
        String available = body.strip();
        int[] remote = versionParts(available);
        int[] local = versionParts(installed);
        for (int i = 0; i < local.length; i++) {
            if (remote[i] > local[i]) return Optional.of(available);
            if (remote[i] < local[i]) return Optional.empty();
        }
        return Optional.empty();
    }

    // Keep four components in the feed so installed 0.7.x clients still detect updates.
    static String displayVersion(String technical) {
        if (technical.matches("(?:0[.]99|[1-9][0-9]{0,5}[.](?:0|[1-9][0-9]?))[.]0[.]0")) {
            int[] parts = java.util.Arrays.stream(technical.split("[.]")).mapToInt(Integer::parseInt).toArray();
            return String.format(java.util.Locale.ROOT, "%d.%02d", parts[0], parts[1]);
        }
        return technical;
    }

    private static int[] versionParts(String value) throws IOException {
        if (!value.matches("(?:0|[1-9][0-9]{0,5})(?:\\.(?:0|[1-9][0-9]{0,5})){3}"))
            throw new IOException("Nieprawidłowa wersja wydania.");
        return java.util.Arrays.stream(value.split("\\.")).mapToInt(Integer::parseInt).toArray();
    }
}
