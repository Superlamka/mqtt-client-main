# Úkol 8 - MQTT klient pro monitorování vlhkosti půdy a řízení závlahy

[![UTB FAI Task](https://img.shields.io/badge/UTB_FAI-Task-yellow)](https://www.fai.utb.cz/)
[![Java](https://img.shields.io/badge/Java-007396.svg?logo=java&logoColor=white)](https://www.java.com/)
[![Gradle](https://img.shields.io/badge/Gradle-02303A.svg?logo=gradle&logoColor=white)](https://gradle.org/)

|                                  |                                                   |
| -------------------------------- | ------------------------------------------------- |
| __Maximální počet bodů__         | 9 bodů                                            |
| __Způsob komunikace s aplikací__ | Parametry předané při spuštění + síťové připojení |
| __Způsob testování aplikace__    | Na základě odesílaných MQTT zpráv po síti         |

---

## 📝 Zadání úkolu

Implementujte MQTT klienta pro monitorování vlhkosti půdy a řízení závlahy. Čidlo i závlaha jsou simulované a jejich implementace je již součástí repozitáře. Implementujte pouze klienta na pravé straně schématu, nikoli řídicí systém či webové rozhraní.

Klient se připojí k lokálnímu brokeru na adrese `tcp://localhost:1883`, odebírá příkazy na topicu `topic/device1/in` a odesílá zprávy na `topic/device1/out`. Pro vlastní testování si broker spusťte sami; při automatickém hodnocení jej spouští testovací nástroj.

Pro ruční testování můžete použít `java -jar TestingMQTTClient.jar`. Nápovědu zobrazíte příkazem `/help`; další informace jsou v [návodu](./testing-tool.md).

<img src="./mqtt_sch.png" alt="Schéma systému">

### Požadavky

* Po připojení odešlete první naměřenou vlhkost a poté ji odesílejte každých **10 sekund**. Na `get-humidity` odešlete aktuální hodnotu ihned, nezávisle na periodickém odesílání.
* Na `start-irrigation` ihned spusťte závlahu. Každý další start obnoví časovač; pokud už závlaha běží, není nutné ji znovu aktivovat. Po **30 sekundách od posledního startu** závlahu zastavte. Na `stop-irrigation` ji zastavte ihned.
* Po úspěšném startu i zastavení, včetně automatického, odešlete odpovídající stavovou zprávu. Na opakovaný start nebo stop v již požadovaném stavu odešlete aktuální stav.
* Na `get-status` odešlete aktuální stav závlahy. Neznámé příkazy ignorujte.
* Při poruše odešlete odpovídající zprávu `fault`. Po neúspěšném čtení neodesílejte hodnotu vlhkosti; po neúspěšné změně závlahy neoznamujte změnu jako úspěšnou. Aktuální stav zjišťujte pomocí API.

Zpracování příkazů nesmí čekat na uplynutí časovače. Zvažte souběžné zpracování a synchronizaci sdíleného stavu.

Příklad: start v čase 0 s, další start ve 20 s → automatické zastavení v 50 s.

### Zprávy a jejich struktura

Příchozí zprávy jsou příkazy bez parametru, odchozí zprávy mají tvar `<název>;<hodnota>`.

| Zpráva                                | Popis                                                                     | Struktura                                | Typ zprávy |
| ------------------------------------- | ------------------------------------------------------------------------- | ---------------------------------------- | ---------- |
| Odeslání hodnoty vlhkosti             | Zpráva obsahující hodnotu naměřené vlhkosti z čidla.                      | Struktura: `humidity;<hodnota vlhkosti>` | OUT        |
| Okamžité zaslání vlhkosti             | Zpráva pro vyžádání okamžitého zaslání aktuální hodnoty vlhkosti.         | Struktura: `get-humidity`                | IN         |
| Vyžádání stavu                        | Zpráva pro vyžádání zaslání stavu zavlažování. Zda je, nebo není aktivní. | Struktura: `get-status`                  | IN         |
| Spuštění závlahy                      | Zpráva pro spuštění zavlažování.                                          | Struktura: `start-irrigation`            | IN         |
| Zastavení závlahy                     | Zpráva pro okamžité zastavení zavlažování.                                | Struktura: `stop-irrigation`             | IN         |
| Stavová zpráva - Závlaha aktivována   | Zpráva informující o tom, že je zavlažování aktivováno.                   | Struktura: `status;irrigation_on`        | OUT        |
| Stavová zpráva - Závlaha deaktivována | Zpráva informující o tom, že je zavlažování deaktivováno.                 | Struktura: `status;irrigation_off`       | OUT        |
| Stavová zpráva - Chyba                | Porucha čidla nebo zavlažovacího systému.                                 | `fault;HUMIDITY_SENSOR` nebo `fault;IRRIGATION_SYSTEM` | OUT |

Hodnotu vlhkosti odešlete bez přepočtu jako číslo s desetinnou tečkou, například `humidity;20.0`. Použijte hodnotu z `readRAWValue()` a poruchy ověřujte pomocí `hasFault()`. Rozhraní najdete ve složce [API](./app/src/main/java/utb/fai/API); typy chyb v [FaultType.java](./app/src/main/java/utb/fai/Types/FaultType.java).

### Vstupní parametry

Parametry simulace zpracovává připravená třída `App`; pokud nejsou zadány, použije výchozí hodnoty:

1. `args[0]` – seed generátoru náhodných čísel (`long`).
2. `args[1]` – pravděpodobnost poruchy při čtení čidla (`float`, 0 až 1).
3. `args[2]` – pravděpodobnost poruchy při aktivaci nebo deaktivaci závlahy (`float`, 0 až 1).

Klienta implementujte v připravené třídě [SoilMoistureMQTTClient](./app/src/main/java/utb/fai/SoilMoistureMQTTClient.java). Zachovejte její konstruktor a metodu `start()` a neměňte připravené API ani simulaci. Hodnotící nástroj nastavuje parametry simulace sám.

---

## 🏆 Způsob hodnocení

Automatizované testy ověřují odesílání vlhkosti, řízení závlahy a hlášení poruch. Testovací nástroj spouští aplikaci s různými parametry simulace a ověřuje zprávy po síti.

Výsledné hodnocení bude záviset na celkovém počtu úspěšných testovacích případů. Počet bodů získaných z úlohy bude tedy záviset na celkové úspěšnosti při testování. Váš výsledný počet bodů bude určen následujícím vzorcem.

__VP__ = __MB__ * (__UT__ / __CPT__)

### Popis symbolů:

* __VP:__ Výsledný počet bodů.
* __MB:__ Maximální počet bodů pro danou úlohu.
* __UT:__ Počet úspěšných testovacích případů.
* __CPT:__ Celkový počet testovacích případů.

## ⚙️ Jak spustit automatizované hodnocení lokálně na svém počítači?

Automatizované hodnocení můžete spustit lokálně za účelem ověření funkčnosti vaší aplikace. K tomu slouží předpřipravený skript, který je dostupný v repozitáři tohoto úkolu. Výsledný report testování se bude nacházet v souboru ```test_report.html```.

###  Pro uživatele systému Linux:
Spusťte skript s názvem ```run_local_test.sh```.

### Pro uživatele systému Windows:
Spusťte skript s názvem ```run_local_test.bat```.

