# Pierwszy test Bluetooth

To prototyp odsłuchu w słuchawkach. Wejście mikrofonowe dla Discorda wymaga osobnego urządzenia wirtualnego.

## Zbudowanie APK na GitHubie

Rozpakuj ZIP. Dodaj do swojego repozytorium foldery app, windows i .github oraz plik settings.gradle. Dodaj też Mikrofon-Windows.exe i zaktualizowany index.html z paczki, aby udostępnić odbiornik na stronie. Jeśli przeglądarka pominie ukryty folder .github, w repozytorium wybierz Add file → Create new file, wpisz .github/workflows/test-build.yml i wklej zawartość pliku o tej samej nazwie z paczki.

W zakładce Actions otwórz Zbuduj mikrofon. Po udanym przebiegu pobierz artefakt Mikrofon-Android, rozpakuj ZIP i zainstaluj app-debug.apk na telefonie. Testowy APK jest podpisywany kluczem debug wygenerowanym na maszynie budującej. Kolejna kompilacja może wymagać odinstalowania poprzedniej wersji. Do publicznych aktualizacji potrzebny jest stały klucz podpisu.

## Odsłuch

1. Sparuj Androida i komputer przez ustawienia Bluetooth. W Windows ustaw słuchawki jako domyślne wyjście dźwięku.
2. Otwórz aplikację na Androidzie. Zezwól na mikrofon i dostęp do urządzeń w pobliżu. Wybierz swój komputer i naciśnij Uruchom mikrofon. Zostaw aplikację na ekranie.
3. Na Windows otwórz dodatkowe ustawienia Bluetooth i kartę Porty COM. Wybierz wychodzący port swojego telefonu. Jeśli go brakuje, podczas oczekiwania aplikacji na połączenie wybierz Dodaj → Wychodzący i wskaż usługę szeregową telefonu. Zapisz numer COM.
4. Uruchom Mikrofon-Windows.exe, wpisz numer portu i naciśnij Enter. Powiedz kilka słów. Aby zakończyć, naciśnij Zatrzymaj na telefonie lub Ctrl+C na komputerze.

Połączenie korzysta z Bluetooth Classic SPP. Dźwięk jest przesyłany jako PCM 16 kHz, 16-bit, mono. Użyj adaptera i sterownika Windows obsługujących wychodzące porty COM Bluetooth. Odbiornik otwiera domyślne urządzenie audio w chwili uruchomienia odsłuchu.


