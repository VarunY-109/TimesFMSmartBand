# Mi Band 4 BLE Protocol

Reverse-engineered constants follow Gadgetbridge's tested implementation. The machine-readable
description is registered in Backstage as `api:default/miband4-ble-protocol`
([`catalog/asyncapi.yaml`](https://github.com/VarunY-109/TimesFMSmartBand/blob/main/catalog/asyncapi.yaml)).

## Authentication

Characteristic `00000009-0000-3512-2118-0009af100700`, authFlags `0x00`, cryptFlags `0x80`:

```text
app → band: 01 00 + key[16]                       (send auth key)
band → app: 10 01 01
app → band: 82 00 02 01 00                        (request challenge)
band → app: 10 02 01 + challenge[16]
app → band: 83 00 + AES-128-ECB(key, challenge)   (encrypted challenge)
band → app: 10 03 01                              (authenticated)
```

## Activity sync

1. Enable notifications on `00000004` (control) and `00000005` (data).
2. Write `01 01 + ylo yhi month day hour minute 00 tz` to control.
3. Band replies `10 01 01 + <expectedLen LE32> + <start y,m,d,h,m,s,tz>`.
4. Send `02` to control to trigger transfer.
5. Data packets arrive on `00000005` with a sequence counter and 4-byte samples per minute
   `(kind, intensity, steps, heartRate)`.
6. After `10 02 01`, parse and reply `03` (ack).

## Activity kind codes

Mask with `0x0F`; `0` repeats the previous kind.

| Code | Meaning |
|---|---|
| 1 | Activity / walking |
| 2 | Running |
| 3 | Not worn |
| 4 | Cycling |
| 6 | Charging |
| 9 | Light sleep |
| 11 | Deep sleep |
| 12 | Wake up |

## Band messages

Sleep forecast text is sent to the band screen using chunked New Alert frames, manually from
the UI or automatically after background sync.
