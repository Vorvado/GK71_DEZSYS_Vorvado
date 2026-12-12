# Konsolen-Transkript des Python-Clients

Server: `java -jar build/libs/floodmonitor-0.0.1-SNAPSHOT.jar --simulation.interval=2000` (Intervall für die Demo auf 2 s verkürzt).

```text
$ python flood_client.py stations
ST-001   Wien                   Donau      (48.2280, 16.4120)  normal/warn/krit: 300/450/550 cm  aktiv=ja  ONLINE  NORMAL
ST-002   Linz                   Donau      (48.3069, 14.2858)  normal/warn/krit: 350/500/620 cm  aktiv=ja  ONLINE  WARNING
ST-003   Salzburg               Salzach    (47.8000, 13.0430)  normal/warn/krit: 200/300/380 cm  aktiv=ja  ONLINE  NORMAL
ST-004   Graz                   Mur        (47.0707, 15.4290)  normal/warn/krit: 150/230/300 cm  aktiv=ja  ONLINE  NORMAL
ST-005   Innsbruck              Inn        (47.2692, 11.3933)  normal/warn/krit: 180/260/330 cm  aktiv=nein  ONLINE  UNKNOWN
-- 5 Station(en)

$ python flood_client.py stations --river Donau --active true
ST-001   Wien                   Donau      (48.2280, 16.4120)  normal/warn/krit: 300/450/550 cm  aktiv=ja  ONLINE  NORMAL
ST-002   Linz                   Donau      (48.3069, 14.2858)  normal/warn/krit: 350/500/620 cm  aktiv=ja  ONLINE  WARNING
-- 2 Station(en)

$ python flood_client.py station ST-001
ST-001   Wien                   Donau      (48.2280, 16.4120)  normal/warn/krit: 300/450/550 cm  aktiv=ja  ONLINE  NORMAL

$ python flood_client.py latest ST-001
Station  Zeit                 Pegel cm Abfl. m3/s Regen mm/h  Temp C Akku %  Status      Warnstufe
ST-001   2026-12-12 10:23:34     330.1     2193.3        1.7     9.7     68  ONLINE      NORMAL

$ python flood_client.py measurements ST-001 --limit 3
Station  Zeit                 Pegel cm Abfl. m3/s Regen mm/h  Temp C Akku %  Status      Warnstufe
ST-001   2026-12-12 10:23:34     330.1     2193.3        1.7     9.7     68  ONLINE      NORMAL
ST-001   2026-12-12 10:23:32     328.4     2176.0        2.3     9.9     69  ONLINE      NORMAL
ST-001   2026-12-12 10:23:30     326.4     2156.7        1.3    10.1     69  ONLINE      NORMAL
-- 3 Messung(en)

$ python flood_client.py alerts
Name                   Station  Zeit                 Pegel cm Abfl. m3/s Regen mm/h  Temp C Akku %  Status      Warnstufe
Linz                   ST-002   2026-12-12 10:23:34     531.9     2809.8        3.2    10.8     76  ONLINE      WARNING
-- 1 Warnung(en)

$ python flood_client.py station XYZ
Nicht gefunden [NOT_FOUND]: Station XYZ was not found

$ python flood_client.py measurements ST-001 --limit 0
Ungültige Anfrage [INVALID_ARGUMENT]: limit must be between 1 and 1000

$ python flood_client.py measurements ST-001 --from 2026-12-13T00:00:00Z --to 2026-12-12T00:00:00Z
Ungültige Anfrage [INVALID_ARGUMENT]: 'from' must not be after 'to'

$ python flood_client.py subscribe ST-001 --max 3
Abo für ST-001 gestartet (Deadline: keine, Strg+C zum Beenden)
Station  Zeit                 Pegel cm Abfl. m3/s Regen mm/h  Temp C Akku %  Status      Warnstufe
ST-001   2026-12-12 10:23:38     333.7     2228.5        1.9    10.1     67  ONLINE      NORMAL
ST-001   2026-12-12 10:23:40     335.8     2250.4        1.5    10.6     67  ONLINE      NORMAL
ST-001   2026-12-12 10:23:42     336.7     2259.0        1.8    10.9     66  ONLINE      NORMAL
Abo beendet, 3 Messung(en) empfangen.

$ python flood_client.py subscribe ST-002 --deadline 5
Abo für ST-002 gestartet (Deadline: 5.0 s, Strg+C zum Beenden)
Station  Zeit                 Pegel cm Abfl. m3/s Regen mm/h  Temp C Akku %  Status      Warnstufe
ST-002   2026-12-12 10:23:44     515.2     2678.9        1.3    11.0     75  ONLINE      WARNING
ST-002   2026-12-12 10:23:46     508.7     2628.4        1.0    11.1     74  ONLINE      WARNING
Abo beendet: Deadline von 5.0 s erreicht.
Abo beendet, 2 Messung(en) empfangen.

$ python compat_demo.py
Alter Client (v1.0) hat vom neuen Server erhalten:
  id=ST-001 name=Wien river=Donau aktiv=True
  Felder, die der alte Client kennt: ['id', 'name', 'river', 'location', 'normal_water_level', 'warning_water_level', 'critical_water_level', 'is_active']
  Unbekannte Felder vom neuen Server (ignoriert): [9, 10]
  -> Aufruf trotzdem erfolgreich: Änderung ist rückwärtskompatibel.
```
