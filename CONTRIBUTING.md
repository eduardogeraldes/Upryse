# Helping with Stryde

Everything helps, even without writing code. This page says what is missing, where it is in the code and how to test it.

## Try it with your watch or band

**This is what is needed the most.** Nobody has reported a real watch or band from another brand yet. So far there have only been tests on emulators, with Android 14 and Android 16 and made-up data.

1. Install the app from [**Releases**](../../releases/latest) and connect your band: [the two steps](README.md#other-watches-and-bands).
2. Tell us [**how it went with your band**](../../issues/new?template=band.yml), also when everything works.

Android 15, and Android 14 with an updated Health Connect, have not been tried at all.

## Known problems

All of these are only with other brands. Pull requests are welcome.

| Problem | Where to look |
| --- | --- |
| **The oldest day comes in half.** Without permission for past data, Android only lets the app read from 30 days before you connected, counted to the minute. That first day then has too few steps and may have no night. Leaving it out would be better. | `atualizar` and `totais`, in [`Leitura.java`](app/src/main/java/app/treinos/Leitura.java) |
| **Calories on a day without the band.** If you only logged your weight that day, the app shows the calories Android makes up for a body at rest. The check that drops them expects nothing else on that day. | `totais`, in [`Leitura.java`](app/src/main/java/app/treinos/Leitura.java) |
| **The last week can be read twice** right after connecting, because the background job and the screen both start. The job checks whether a reading is due before it waits for the one already running, and not after. It only costs a few seconds. | `onStartJob`, in [`Trabalho.java`](app/src/main/java/app/treinos/Trabalho.java), and `atualizar`, in [`Dados.java`](app/src/main/java/app/treinos/Dados.java) |
| **Nobody has measured the first reading** with a year of real data, or with a band that saves the heart rate every second. | `coracao`, in [`Leitura.java`](app/src/main/java/app/treinos/Leitura.java) |
| **Huawei Health** does not write to Health Connect by itself. Any other way has to be read-only and must not ask for the account password. | Open an issue first |

If you want to work on something bigger, open an issue before you start, so that nobody does the same work twice.

## Where things are

Names in the code are in Portuguese and comments are in English. For other brands:

- [`Saude.java`](app/src/main/java/app/treinos/Saude.java): the connection to Health Connect and its permissions.
- [`Leitura.java`](app/src/main/java/app/treinos/Leitura.java): reads the data. It is the only class that needs Android 14.
- [`Pulseira.java`](app/src/main/java/app/treinos/Pulseira.java): turns it into nights, days and workouts. It is plain Java, so it is tested without a phone.
- [`app.html`](app/src/main/assets/app.html): all the screens.

[For developers](README.md#for-developers) has how to build the app and what each test does.

## Before you open a pull request

- Run `./gradlew testReleaseUnitTest lintRelease`. GitHub runs the same on every pull request.
- If you change a calculation, add a case to [`ProvaPulseira`](app/src/test/java/app/treinos/ProvaPulseira.java) or [`ProvaContas`](app/src/test/java/app/treinos/ProvaContas.java).
- Sentences on screen are in Portuguese in the code and in English in [`en.json`](app/src/main/assets/en.json). If you do not speak Portuguese, write it in English and say so in the pull request.
- Use only made-up data. No keys, no real workouts, nobody's health data.
- The app only reads, talks to no server besides Garmin's and Lyfta's, and ships no third-party libraries. Please keep it that way.
- Leave the version number as it is.

## Testing with a fake band

You do not need a band to test the reading. The test app has one, [`PulseiraFalsa`](app/src/androidTest/java/app/treinos/PulseiraFalsa.java): it writes 40 made-up days to Health Connect, and [`NaPulseira`](app/src/androidTest/java/app/treinos/NaPulseira.java) compares every day the app reads with what was written.

**Use an emulator with Android 14 or later**: the tests delete the app's data. The release version needs a signing key of your own, as explained in [For developers](README.md#for-developers).

```bash
./gradlew -PtestarFinal assembleRelease assembleReleaseAndroidTest
```

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
for p in SLEEP HEART_RATE RESTING_HEART_RATE HEART_RATE_VARIABILITY STEPS EXERCISE DISTANCE ELEVATION_GAINED FLOORS_CLIMBED TOTAL_CALORIES_BURNED ACTIVE_CALORIES_BURNED WEIGHT VO2_MAX OXYGEN_SATURATION RESPIRATORY_RATE; do
  adb shell pm grant app.treinos.test android.permission.health.WRITE_$p
  adb shell pm grant app.treinos android.permission.health.READ_$p
done
adb shell am start -n app.treinos.test/app.treinos.PulseiraFalsa --es caso escreve
adb logcat -s Pulseira -m 1 -e "OK|FALHA"
```

```bash
adb shell am instrument -w -r -e ecra pulseira-ler app.treinos.test/app.treinos.NoTelemovel
```

Each line of the result says `OK` or `FALHA` (failed). The other cases are in the method `correr`, in `NaPulseira`; add `pulseira-` before the name.

Newer versions of Health Connect only add up the steps, distance and calories of apps allowed on Android's own screen. There, leave out the `WRITE` line and run the case `pulseira-marca` before writing: it taps through that screen for you.
