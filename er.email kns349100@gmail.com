[33mcommit 667ac92c68c0a5e6ba4536dc8c9c21872d4721e1[m[33m ([m[1;36mHEAD[m[33m -> [m[1;32mmain[m[33m)[m
Author: Kamlesh <kns349100@gmail.com.com>
Date:   Mon Dec 7 23:03:09 2026 +0530

    OTP feedback, faster login, new icon

 .../main/java/com/autodialer/app/AuthManager.kt    |  10 [32m++[m[31m--[m
 .../main/java/com/autodialer/app/LoginActivity.kt  |  61 [32m++++++++++++++[m[31m-------[m
 .../java/com/autodialer/app/SubscriptionManager.kt |  18 [32m++++++[m
 app/src/main/java/com/autodialer/app/UiFeedback.kt |  19 [32m++++++[m[31m-[m
 .../main/res/drawable/ic_launcher_background.xml   |   4 [32m++[m
 .../main/res/drawable/ic_launcher_foreground.xml   |  11 [32m++++[m
 app/src/main/res/layout/activity_main.xml          |   2 [32m+[m[31m-[m
 app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml |   5 [32m++[m
 .../res/mipmap-anydpi-v26/ic_launcher_round.xml    |   5 [32m++[m
 app/src/main/res/mipmap-hdpi/ic_launcher.png       | Bin [31m9887[m -> [32m2461[m bytes
 app/src/main/res/mipmap-hdpi/ic_launcher_round.png | Bin [31m9444[m -> [32m3105[m bytes
 app/src/main/res/mipmap-mdpi/ic_launcher.png       | Bin [31m4989[m -> [32m1576[m bytes
 app/src/main/res/mipmap-mdpi/ic_launcher_round.png | Bin [31m4770[m -> [32m1971[m bytes
 app/src/main/res/mipmap-xhdpi/ic_launcher.png      | Bin [31m16160[m -> [32m3394[m bytes
 .../main/res/mipmap-xhdpi/ic_launcher_round.png    | Bin [31m15430[m -> [32m4109[m bytes
 app/src/main/res/mipmap-xxhdpi/ic_launcher.png     | Bin [31m32536[m -> [32m5311[m bytes
 .../main/res/mipmap-xxhdpi/ic_launcher_round.png   | Bin [31m30780[m -> [32m6472[m bytes
 app/src/main/res/mipmap-xxxhdpi/ic_launcher.png    | Bin [31m54272[m -> [32m7347[m bytes
 .../main/res/mipmap-xxxhdpi/ic_launcher_round.png  | Bin [31m50795[m -> [32m8816[m bytes
 backend/Code.gs                                    |  23 [32m+++++++[m[31m-[m
 backend/tests/integration.test.js                  |  19 [32m+++++++[m
 21 files changed, 148 insertions(+), 29 deletions(-)
