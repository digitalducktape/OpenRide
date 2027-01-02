# Sensor Protocol — Local DirCon via Grupetto

OpenRide delegates all Peloton hardware access, board calibration, and external sensor pairing to
**[Grupetto](https://github.com/doudar/grupetto)** and reads live bike and heart-rate telemetry
over a single local **Wahoo Direct Connect (DirCon / `_wahoo-fitness-tnp._tcp`)** TCP connection
to `127.0.0.1:8081`.

## Why DirCon via Grupetto

Keeping hardware ownership in one app avoids USB/serial contention on Bike+ and Gen 2 tablets,
insulates OpenRide from Peloton Affernet firmware lockouts (3.6.2+), removes all reconstructed
Peloton Binder/AIDL interfaces and direct BLE/location permissions from OpenRide, and guarantees
that OpenRide, Grupetto, and paired watches see the exact same calibrated power, cadence,
resistance, speed, and heart rate every second.

## Wire protocol

`DirConBikeClient` (`core/sensor/DirConBikeClient.kt`) opens one persistent loopback TCP
connection to `127.0.0.1:8081` while OpenRide is in the foreground or recording a ride (releasing
the socket after a 30 s idle grace period so Grupetto's connected-app counter drops cleanly).

| Service / Characteristic | UUID | Purpose |
| --- | --- | --- |
| Fitness Machine (`FTMS`) | `0x1826` | Bike telemetry service |
| Indoor Bike Data | `0x2AD2` | Speed (`0.01 km/h`), cadence (`0.5 rpm`), whole resistance (`0–100`), calibrated power (W), optional HR (bpm) |
| Heart Rate | `0x180D` | Relayed BLE chest strap or Apple Watch HR |
| Heart Rate Measurement | `0x2A37` | Standard Bluetooth SIG HR payload (`uint8`/`uint16` BPM + sensor contact status) |

### Parsing and freshness rules

- **FTMS `0x2AD2` (`FtmsIndoorBikeDataParser`)**: implements Bluetooth SIG FTMS §4.9 field order
  (bits 0..12). Uses Instantaneous Speed when bit 0 (`More Data`) is clear and falls back to
  `pelotonSpeedMphFromPower(watts)` otherwise. Negative signed power clamps to 0; resistance clamps
  to `0..100`. Truncated or malformed frames are dropped safely.
- **Heart rate (`0x2A37` + `0x2AD2` fallback)**: `0x2A37` is parsed with `HeartRateParser`
  (ignoring readings where sensor contact is supported and not detected). Once `0x2A37` delivers HR
  on a connection, `0x2AD2`'s embedded bit-9 HR is ignored for that connection so a stale value can
  never resurrect a dropped strap.
- **Honesty contract**: `ConnectionState.Connected` is reported only after a valid `0x2AD2` bike
  frame decodes. Monotonic (`SystemClock.elapsedRealtime()`) watchdogs mark bike data
  `Disconnected` after 4 s of silence, clear HR after 5 s of silence, and reconnect a wedged TCP
  socket after 10 s of total silence.
- **Ride lifecycle sync**: OpenRide continues to send explicit ride lifecycle broadcasts
  (`com.spop.poverlay.ACTION_RIDE_LIFECYCLE`, gated by `PUBLISH_RIDE_LIFECYCLE`) to Grupetto so
  paired watches (such as Bike Studio Watch over BLE `7A4C0003`) can auto-pause and auto-save on
  both Gen 2 and Bike+ hardware without taking FTMS trainer control (`0x2AD9`).

## Mock vs. real builds

`BuildConfig.USE_REAL_BIKE_SENSOR` (`false` in `debug`, `true` in `debugReal` and `release`)
switches `AppContainer` between `MockBikeDataSource` + `NoOpHeartRateDataSource` (no loopback
sockets opened in mock/test builds) and `DirConBikeClient`.
