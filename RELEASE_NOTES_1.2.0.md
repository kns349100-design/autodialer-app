# AutoDialer 1.2.0 - new look (UI preview v2 implemented 1:1)

## What changed
Every screen now follows the approved UI preview: blue-violet gradient headers, white cards, pill buttons,
soft status chips, vector icons, plain professional English.

| Screen | What you get |
|---|---|
| Sign in | Email card + round send button, 6-box OTP with built-in keypad, dedicated "Restoring your plan" screen |
| Home | Header with plan pill, Calls today / Positive / Pending cards, ADD NUMBERS card (Paste / File / Image), tip card, grey "Load numbers to start" button that turns active when numbers are typed |
| Import check | Bottom sheet: Ready / Duplicates / Skipped with the reason for every skipped entry, consent line, "Confirm and load N" |
| List loaded | "TODAY'S LIST" with Remove, one card per lead (name, +91 number, status chip), "Start calling" / "Resume calling" |
| Calling | Dark header with LIVE, current-call card (timer, progress bar, %), Pause and Stop, UP NEXT / DONE lists |
| After each call | Bottom sheet: Call ended, who it was, 4 big outcome buttons, "Send WhatsApp follow-up" |
| List complete | Called / Positive / Info / No, average call (when measured), Export CSV, Load a new list, View in Call Sheets |
| Call Sheets | One card per day with call and positive counts; tap a day for its sheet |
| Sheet | Export CSV, Delete sheet, every call with outcome chip, one-tap Call and WhatsApp (long-press a row to delete it) |
| Plans | Start free, Starter Rs 9, Monthly Rs 299 (Most popular), Yearly Rs 999 (Best value), promo code, support link; success popup shows plan + valid-until |
| Settings | General / Calling cards, Plan row with Active chip, Sign out with the signed-in email |
| Call outcomes | Colour dot per outcome, Default chips, add / remove custom outcomes |

## Small intentional differences from the preview
- Plans header says "No auto-renewal" instead of "Cancel anytime" (plans are prepaid, not subscriptions).
- Settings keeps the existing "Batch limit" row under CALLING.
- "Call Dashboard" opens today's sheet.
- "Skipped" on the import sheet also counts numbers that were already called (they get their own explanatory row).
- "Average call" only appears when call lengths were measured in this session.

## Verified automatically
- 201 unit and architecture tests, 58 engine / crash-recovery tests, 121 backend tests (`tools/verify-all.sh`).
- The whole app (all screens) type-checks against the real layouts' view ids; every layout / drawable / colour / style reference resolves.
- Not possible in the sandbox: a real Android build and on-device look. GitHub Actions builds the APK; use the checklist below on a phone.

## 10-minute phone checklist
1. Sign in: OTP boxes fill from the keypad, auto-verify on the 6th digit; returning account shows "Welcome back" with the plan.
2. Home: paste `Rahul, 9075034748`, `1234567890`, `9999999999`, `9075034748123456` -> Load numbers -> sheet shows 1 ready, 3 skipped with reasons.
3. Confirm -> list appears -> Start calling -> Calling screen (LIVE, timer, progress) -> after the call the outcome sheet opens.
4. Pick Positive / Info / No; Info opens WhatsApp; Pause and Stop work; Start becomes "Resume calling".
5. Finish a list -> "List complete" screen; Export CSV opens the share sheet.
6. Settings -> Call Sheets -> a day -> Export CSV, call icon, WhatsApp icon; long-press a row -> delete.
7. Settings -> Call outcomes -> add and remove a custom outcome.
8. Plans: buy / promo code -> success popup with valid-until date; Sign out works.
