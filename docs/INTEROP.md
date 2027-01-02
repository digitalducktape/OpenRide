# Interoperability & legal basis

> Plain-language note, not legal advice. It records *what* OpenRide does and does
> not do at the sensor boundary, so the design intent is on the record.

OpenRide is an independent application for indoor cycling on Peloton Bike tablets
and standard DirCon-compatible trainers. It is not affiliated with, authorized, or
endorsed by Peloton Interactive, Inc.

## What OpenRide does

- Runs as a normal, sideloaded Android app on the bike's tablet (a device the
  user owns). Installation uses ADB via the community
  [OpenPelo](https://github.com/doudar/Openpelo) tool. **No root, no bootloader
  unlock, no firmware modification.**
- Reads live bike and heart-rate metrics over the open **Wahoo Direct Connect
  (DirCon)** TCP protocol (`127.0.0.1:8081`) using standard Bluetooth SIG FTMS
  (`0x1826` / `0x2AD2`) and Heart Rate (`0x180D` / `0x2A37`) payload formats,
  typically served locally by [Grupetto](https://github.com/doudar/grupetto).
  See `docs/SENSOR_PROTOCOL.md`.

## Boundaries

1. **No Peloton code, packages, or Binder interfaces.** OpenRide does not bind
   Peloton system services, ship reconstructed Peloton AIDL/Parcelable layouts,
   or touch USB/serial hardware directly.
2. **No servers, accounts, or credentials.** OpenRide never contacts Peloton's
   servers and never uses Peloton credentials.
3. **No Peloton content or brand assets.** OpenRide ships no Peloton source,
   artwork, logos, fonts, audio, video, or class content. "Peloton" appears only
   descriptively to identify compatible hardware.

## Trademark

"Peloton" and "Peloton Bike" are trademarks of Peloton Interactive, Inc. OpenRide
uses them nominatively — only as needed to identify compatible hardware — and
does not use Peloton's logos, stylized marks, or trade dress. OpenRide does not
imply sponsorship or endorsement.

## Scope

OpenRide exists so an owner can see and keep their own ride data on hardware they
own. It is not a tool for accessing Peloton's subscription content, and it neither
contains nor unlocks any such content.
