# Backlog

Known issues and small fixes noticed while testing on a real phone. Bigger features live in `SPEC.md` → Phases.

## To fix

- [ ] **Setup: "Key works ✓" is hidden behind the keyboard.** After tapping *Save & test* on the 511 key step, the result line sits under the on-screen keyboard. Hide the keyboard on tap, or scroll the result into view.
- [ ] **Board: unused strip under the camera notch.** Android keeps the app below the notch (a black bar at the top on phones like the A20e). Allow drawing into the cutout and keep the header clear of the notch.
- [ ] **Board: first launch after install shows black for several seconds** (debug build on a slow phone). Check a release build; consider a baseline profile.

## To verify

- [ ] **Last-trip / service-ended rule against late-night data.** Fetch a sample after lines that stop around 10 pm have finished, and confirm the 90-minute gap rule (`LastService.GAP_MINUTES`) marks LAST and "resumes" correctly.
