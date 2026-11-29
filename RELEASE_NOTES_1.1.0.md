# AutoDialer 1.1.0 - release notes

## What changed
**Login and plan**
- Email OTP login: OTP screen opens instantly, survives leaving the app to read the mail, auto-verifies at 6 digits, auto-pastes a freshly copied code, 30 s resend.
- A plan (paid or promo code) now belongs to the EMAIL, not the phone. Reinstall or new phone: sign in with the same email and the same plan / free-trial time is restored BEFORE the app opens.
- Signing in with a different email on the same phone clears the previous account's lists, drafts and call history.
- New Settings > Account > Sign out.
- Disposable e-mail domains are refused (incl. sub-domains).
- New promo code type `DAILY1` (24 hours).

**Calling accuracy ("wrong number" fixes)**
- Only real numbers are loaded: Indian mobiles (6-9 start, any of 9075034748 / 09075034748 / 919075034748 / +91...) and explicit +international numbers. 5xxxxxxxxx, 1234567890, 9999999999 and long reference numbers are rejected instead of being dialed.
- 16-digit card / account / reference numbers are no longer cut into a fake 13-digit "phone number".
- Every number is handed to the phone app as `+91XXXXXXXXXX` (a bare `91...` could ring the wrong person). WhatsApp links use the same canonical number.

**Buttons and screens**
- Every button gives press animation + vibration tick; buttons that cannot be pressed are dimmed.
- Phone permission denied with "Don't ask again" now opens a dialog with an Open settings button (before, Start just did nothing).
- All screen text and server messages are professional English. Developer / technical text (`missing params`, `Server error: ...`, backend setup hints, raw exception text) never reaches the user.
- Payment retry logic no longer depends on message wording (uses a status field).
- Brand name is consistent (AutoDialer) on the payment screen and support message.

## Deploy
1. Apps Script: paste `backend/Code.gs`, Save, Deploy > Manage deployments > pencil > New version > Deploy. (URL does not change.)
2. Push this project to GitHub; the `Build APK` workflow runs: backend tests, unit tests, then builds the APK.
3. Google Sheet, Codes tab: promo type `DAILY1` now works (24 hours).

## Verified automatically (all passing)
- 187 unit + architecture-guard tests, 58 engine/process-death/encryption harness tests, 121 backend tests (`tools/verify-all.sh`).
- Android-only screens could not be compiled or run in the sandbox; Gradle in CI does that. Run the manual checklist below on a real phone before publishing.

## Manual checklist (real phone, ~15 min)
1. Fresh install > email > Send OTP: OTP screen appears instantly; go to Gmail and back: still on OTP screen.
2. Paste a list containing 9075034748, 919075034748, 1234567890, 9999999999: only the first two load; message reports skipped lines.
3. Start a list: the dialer shows +91... numbers. Deny phone permission twice: "Open settings" dialog appears.
4. Redeem a code, uninstall, reinstall, same email: plan is back right after login (no plan screen).
5. Settings > Account > Sign out; sign in with another email: previous lists/history are gone.
6. Pay Rs 9 plan: confirmation screen, then app opens with the plan active.

## Housekeeping
- `Codes_paste_into_sheet.txt` contains real unused promo codes. Keep this repository PRIVATE or delete that file and rotate the codes.
