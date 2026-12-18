# Release signing + Play Protect (AutoDialer)

## 1. Signing (ek baar setup)
1. `GITHUB_SECRETS.txt` ke 4 secrets repo me daalo: Settings > Secrets and variables > Actions.
2. `autodialer-release.jks` ki 2-3 jagah backup rakho (Drive + pendrive). Ye file kho gayi to app update nahi ho payegi.
3. Ye file ya password kabhi GitHub me commit mat karo (`.gitignore` me block hai).
4. Push karo. Actions me APK ab release key se sign hoga (secret na ho to build fail hoga, debug-signed APK nahi banega).
Local build ke liye: `keystore.properties` banao (storeFile, storePassword, keyAlias, keyPassword).

IMPORTANT: pehle ke debug-signed APK ke upar ye APK install nahi hoga. Users ko ek baar purana app uninstall karna padega (local data/session jayega).

## 2. Play Protect appeal
Form: https://support.google.com/googleplay/android-developer/contact/protectappeals
Pehle signed APK bana ke phone par install karke dekho. Warning tab bhi aaye to hi appeal karo.
Package name: com.autodialer.app
Description (copy-paste):
> AutoDialer is a productivity app that places phone calls one after another from a list of numbers the user themselves enters or imports. The user starts each session manually, can pause or stop at any time, and tags the outcome of every call. Permissions: CALL_PHONE (place the call the user started), READ_PHONE_STATE (detect call connected/ended to move to the next number), foreground service + WAKE_LOCK (keep the session running with screen off), POST_NOTIFICATIONS (session notification), INTERNET (login by email OTP and payments via Razorpay). The app does not read SMS, call logs or contacts, does not use accessibility services, does not load code dynamically, and stores its data encrypted on the device. We believe the Play Protect warning is a false positive.
Saath me dena: signed APK ya download link, aur signing certificate SHA-256: 3A:4F:0D:E2:A6:35:F0:BA:2A:1C:20:B0:8C:77:A9:C4:DD:B4:63:D8:94:4A:2F:F5:72:91:AA:41:66:3A:62:2A
Appeal sirf English me jawab paate hain.
User ko sirf "App scan recommended" dikhe to "Scan app" dabane se warning hat jaati hai, appeal ki zaroorat nahi.

## 3. Permissions
Manifest me sirf zaroori permissions hain, sab use ho rahi hain (CallStateMonitor, DialerService, login, payment). Dynamic code loading nahi hai. R8 sirf standard shrink/obfuscate karta hai.
