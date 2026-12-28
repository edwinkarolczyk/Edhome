# EDHOME Android Beta: ręczne sterowanie obiegami SUPLA

Ścieżka: **Ustawienia → Połączenia → SUPLA Cloud → Sterownia → Sterowanie obiegami**.
Kod źródłowy do weryfikacji, nie wydanie APK. Symulacja i przypisywanie termometrów
pozostają niezależne od fizycznych poleceń.

- Trzy role: pompa rozdzielacza 1, pompa rozdzielacza 2, pompa klimakonwektorów.
  Domyślnie żadna nie ma przypisania. Wybiera się przekaźnik typu
  **Włącznik zasilania** w SUPLA i potwierdza jego rzeczywistą funkcję.
  Typ RELAY 2900, funkcja POWERSWITCH 130, jawne TURN_ON/TURN_OFF
  oraz zgodność ID kanału, urządzenia, numeru wyjścia i podpisu.
  Liczniki energii, termostaty, bramy i przekaźniki typu Włącznik światła
  nie są udostępniane do sterowania w tym widoku.
- Używać wyłącznie dla zweryfikowanych pomp wtórnych, których ręczne wyłączenie
  nie pozbawi pompy ciepła wymaganego przepływu. Nie przypisywać zasilania ani
  zabezpieczeń jednostki KAISAI. Nie ma harmonogramu ani sterowania temperaturą.
- Po potwierdzeniu: GET kanału i sprawdzenie świeżego stanu, co najwyżej
  jeden PATCH, potem osobny GET. Brak automatycznych ponowień, poleceń
  oczekujących offline lub udawania pomiaru przepływu.
- Wymagany własny token z **Kanały: Odczyt i Wykonywanie akcji**, bez
  „Modyfikacja” i bez innych uprawnień. Token z samym odczytem nadal działa
  dla pomiarów. Uprawnienie akcji SUPLA dotyczy kanałów tego konta, a ograniczenie
  do trzech jawnie przypisanych ról obowiązuje w EDHOME. Nie udostępniać tokenu.
  Zmiana zapisanej konfiguracji/tokena usuwa przypisania pomp, nie urządzenia.
- API: [SUPLA Cloud v3](https://svr2.supla.org/api-docs/docs.html),
  [akcje kanałów](https://github.com/SUPLA/supla-cloud/wiki/Channel-Actions).

Test logiki na atrapach: zgodność przekaźnika; brak zapisu przy offline,
zmianie kanału lub konfiguracji; odczyt zwrotny; brak ponowienia po błędzie.
Odbiór urządzenia i instalacji wymaga osobnego sprawdzenia przed użyciem.
