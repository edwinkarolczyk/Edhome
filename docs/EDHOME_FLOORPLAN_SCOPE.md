# EDHOME: stan planu domu i posesji (2026-12-31)

Zakres z usuniętej strony pośredniej w Android Beta. Stan sprawdzony w kodzie,
nie jest to deklaracja testów na urządzeniach.

- Android Beta: poglądowy, lokalny model Dom i Sterownia 3D (obrót i widok instalacji),
  a rzeczywiste odczyty SUPLA są na oddzielnym ekranie. Android nie umożliwia
  edytowania ani zapisywania własnego planu. Żadna z 10 pozycji pełnego edytora
  nie jest tam zrealizowana; podgląd 3D nie zastępuje planu.
- Windows: sekcja Mapa zapisuje geometrię lokalnie i korzysta z istniejących
  danych Miejsc i Magazynu. Geometria nie jest wspólna z Androidem.

| Punkt docelowy | Co już jest w Windows | Czego brakuje |
| --- | --- | --- |
| Prostokąty i nieregularne ściany | Rozmieszczanie i przesuwanie gotowych prostokątów | Rysowanie od zera, ściany i kształty nieregularne |
| Kondygnacje | Stałe zakładki Podwórko, Parter, Piętro, Piwnica | Dodawanie i edycja poziomów |
| Niższa kondygnacja jako podkład | — | Wyszarzone nałożenie niższej kondygnacji |
| Wspólne 0,0 i siatka | Siatka i przyciąganie | Jawny, wspólny punkt odniesienia i skala planu |
| Drzwi, schody, opisy i blokada | Nazwy pomieszczeń, ręczne linki przejść, przesuwanie tylko w trybie edycji | Osobne elementy drzwi/schodów, swobodne opisy i blokada konkretnych obiektów |
| JPG, DXF, opcjonalny DWG | Lokalny podkład JPG; DXF jest odnotowany jako wybrane źródło | Wczytanie geometrii DXF; DWG tylko po weryfikacji |
| Rozmiar posesji i kilka budynków | Rozmiar 2–500 m na wymiar; kilka istniejących Miejsc może reprezentować budynki | Edytor kształtu budynków to odrębna funkcja |
| Powiązanie lub utworzenie Miejsca | Można wybrać istniejące Miejsce i przypiąć jego prostokąt | Utworzenie Miejsca z geometrii lub bezpośrednio na mapie |
| Regały, pudełka i rzeczy na mapie | Drzewo istniejącego wyposażenia i wyszukiwanie | Rozmieszczanie wyposażenia na planie; przyciski dodawania dają wskazówkę |
| SUPLA na tym samym planie | Odczyty istnieją w osobnej Sterowni | Przypisanie kanałów do obiektów/pozycji w tej samej geometrii i warstwa stanów |

Najkrótszy użyteczny etap: jedna kondygnacja, lokalny podkład rysunku,
rysowanie i zapis obrysu pomieszczenia oraz powiązanie z istniejącym Miejscem.
Nie interpretować przypięcia pliku DXF jako importu geometrii i nie zgadywać
połączeń instalacji elektrycznej z obrazu.
