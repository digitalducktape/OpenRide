# Ride webhook

When a rider finishes a ride, OpenRide can send a summary of it to an address the rider chooses: Home Assistant, n8n, Node-RED, or your own small server. It is **off until a rider saves an address**, and it is set **per rider**, so one rider's rides never go to another rider's address.

Set it up in **Settings → Advanced → Ride webhook**: enter the address and, optionally, a signing secret, then tap **Save** and **Send test**. The result of the last request (the HTTP status, or the error) shows under the setting.

## What is sent

One `POST` per saved ride, with a JSON body like this:

```json
{
  "version": 1,
  "id": "6f1c2d3e-4b5a-4c7d-8e9f-0a1b2c3d4e5f",
  "type": "ride.saved",
  "time": "2026-12-07T14:36:12Z",
  "source": {
    "app": "openride",
    "appVersion": "1.4.0",
    "installId": "0b7e8a52-3c41-4f6d-9a2e-5d8c1b4f7e60"
  },
  "ride": {
    "id": "a3d5f7b9-1c2e-4f60-8a9b-c1d2e3f4a5b6",
    "riderId": "e9c8b7a6-5d4e-4f3a-9b2c-1d0e9f8a7b6c",
    "rider": "Alex",
    "startedAt": "2026-12-07T14:05:00Z",
    "durationSec": 1800,
    "avgCadence": 82,
    "maxCadence": 108,
    "avgPower": 145,
    "maxPower": 310,
    "avgResistance": 36,
    "outputKj": 261.0,
    "calories": 251,
    "avgHeartRate": 138,
    "distanceMeters": 13679.42
  }
}
```

| Field | Meaning |
| --- | --- |
| `version` | Payload format version, `1`. |
| `id` | The event's UUID. **The same on every retry**, so you can drop repeats. |
| `type` | `ride.saved`, or `ride.test` from the **Send test** button. **Ignore types you don't recognize**; new ones may be added. |
| `time` | When this request was sent, ISO 8601 UTC. |
| `source.app`, `source.appVersion` | `openride` and the app version. |
| `source.installId` | A random UUID made once per install of OpenRide. |
| `ride.id` | The ride's UUID. It stays the same through a backup and restore, including onto a new install. |
| `ride.riderId` | The rider's UUID. It stays the same when the rider's name is edited. |
| `ride.rider` | The rider's display name. |
| `ride.startedAt` | When the ride started, ISO 8601 UTC. |
| `ride.durationSec` | Ride length in seconds, pauses excluded. |
| `ride.avgCadence`, `ride.maxCadence` | Revolutions per minute. |
| `ride.avgPower`, `ride.maxPower` | Watts. |
| `ride.avgResistance` | Peloton resistance, 0–100. |
| `ride.outputKj` | Total output in kilojoules. |
| `ride.calories` | Estimated kilocalories. Left out when there's no estimate. |
| `ride.avgHeartRate` | Beats per minute, averaged over the ride's heart-rate readings. Left out when no strap was paired. |
| `ride.distanceMeters` | Distance ridden in meters. Left out when unknown. |

Units are always metric, whatever the rider's display setting. Nothing else is sent: no per-second samples, no class or video, no weight or FTP, and nothing about the bike.

A `ride.test` request has the same envelope with no `ride`.

Only rides finished on the bike are sent. Restoring a backup or importing Peloton history sends nothing.

## Headers

| Header | Value |
| --- | --- |
| `Content-Type` | `application/json; charset=utf-8` |
| `X-OpenRide-Timestamp` | When the request was sent, in Unix seconds. |
| `X-OpenRide-Delivery` | The event `id`. |
| `X-OpenRide-Signature` | `sha256=` and the lowercase hex HMAC-SHA256 of `timestamp + "." + body`, keyed with the secret. Only sent when the rider set a secret. |

To check a request, compute the HMAC over the timestamp header, a dot, and the raw body bytes, compare it to the signature in constant time, and refuse timestamps more than a few minutes old. In Python:

```python
import hashlib, hmac, time

def verify(secret: bytes, timestamp: str, body: bytes, signature: str) -> bool:
    expected = "sha256=" + hmac.new(secret, timestamp.encode() + b"." + body, hashlib.sha256).hexdigest()
    return hmac.compare_digest(expected, signature) and abs(time.time() - int(timestamp)) < 300
```

## Delivery and retries

Saving a ride never waits on the network. The request is queued and sent in the background, and the queue survives the app being closed.

- **2xx**: delivered.
- **Network errors, timeouts, 5xx, 408 and 429**: retried with growing waits (1, 2, 4 … minutes, up to 5 hours apart), only while the bike is online. OpenRide gives up after 12 tries or 3 days, whichever comes first.
- **Any other status** (other 4xx, and 3xx, since redirects are not followed): not retried. Fix the address and the next ride will go through.
- A ride deleted before it was sent is dropped quietly.

Because of retries, the same event can arrive more than once. Use `id` (or `ride.id`) to ignore repeats.

## Addresses

HTTPS works with any address. Plain `http://` is only allowed on your home network:

- a private IP address, such as `192.168.1.20`, `10.0.0.5`, or `172.16.0.2`, or a Tailscale address in `100.64.0.0/10`,
- a one-word name, such as `http://umbrel:8080/`,
- a `.local` name, such as `http://umbrel.local:8080/`.

The bike's Android may not resolve `.local` or one-word names. If **Send test** says it couldn't find the host, use the IP address instead.

Names are looked up when each request is sent, and plain HTTP is only sent if every address the name resolves to is private. If your network's DNS answers with a public address, OpenRide doesn't send the ride and says the host isn't on your home network: use `https://` or the IP address.

Each request must finish within 30 seconds, or it counts as a timeout and is retried.

## Privacy

The address and secret are kept only on the bike. They are not in OpenRide's backup file, not in Android's backup, and never written to logs or usage metrics. Webhook addresses often carry a token in their path, so treat the address like a password. Deleting a rider forgets their address and secret.

If you share usage metrics, OpenRide reports when the webhook is turned on or off, Send test results, and how each ride's delivery ended, as fixed categories only. See [TELEMETRY.md](TELEMETRY.md).

## Restoring a backup

Because the address and secret aren't in the backup, a restore onto a new install leaves every rider's webhook off. Restoring a backup made before the webhook existed also gives each rider a new `riderId`, which turns off any webhook already set up on this bike. Either way, set the address again under Settings → Advanced → Ride webhook.

