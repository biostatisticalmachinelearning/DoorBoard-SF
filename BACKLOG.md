# Backlog

Known issues and small fixes noticed while testing on a real phone. Bigger features live in `SPEC.md` → Phases.

## To fix

- [x] **Setup: "Key works ✓" is hidden behind the keyboard.** (Save, Save & test, Look up and Find now close the keyboard.) After tapping *Save & test* on the 511 key step, the result line sits under the on-screen keyboard. Hide the keyboard on tap, or scroll the result into view.
- [x] **Board: unused strip under the camera notch.** (Status line now lives there.) Android keeps the app below the notch (a black bar at the top on phones like the A20e). Allow drawing into the cutout and keep the header clear of the notch.
- [x] **Board: first launch after install shows black for several seconds.** Release build (1.5 MB, R8) starts in about a second on the A20e.

- [x] ~~**Transit priority right after setup or import.**~~ Won't fix: everything loads within a second or two anyway. The "transit first" signal fires while the wizard has no stops, so on the first load after setup/import weather and NWS may go before the 511 requests. Reset the signal when the transit configuration changes.

## To verify

- [x] **Nothing runs with the screen off** (acceptance check). 30 Nov 2026 on the A20e: screen off 23:01:52–23:12:10, 0 `DoorBoard.Net` lines; requests resumed within a second of waking.

- [x] **Last-trip / service-ended rule against late-night data.** Checked 30 Nov 2026, ~10 pm: after a line's last trip, 511 StopMonitoring returns *nothing* for it (no next-morning trips), so the 90-minute gap rule can't fire. A line with one final arrival shows no LAST tag, and afterwards just "No predictions".

## Decided

- [x] Banner policy (1 Dec 2026): NWS Severe/Extreme and AQI ≥ threshold are banners; pinned note and "set a location" are slim banners; everything else is behind ⓘ icons; no earthquake feed.

## Proposed

- [x] **Scale to fit big screens.** (Done; landscape layout still open.) On 7–11" tablets the board stays phone-sized with large empty gaps. Zoom the whole board by min(width/360dp, height/780dp) so a tablet looks like the phone board, bigger. Later: a landscape layout (transit left, weather right).

- [x] **Learn each line's last and first trip.** (Done; first trips are only learned on mornings when the screen is on before the first bus.) Per stop + line + day type (weekday/Sat/Sun), remember the last arrival seen each night and the first seen each morning. Tag an arrival LAST when it is near the learned last time with nothing after it; after it passes show "No more buses tonight · first ~5:12a". No extra requests; keeps working when schedules change. Falls back to the gap rule until learned.
