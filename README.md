# Stryde

**Your Garmin data and your Lyfta workouts, together on your Android phone.** It tells you whether you are ready to train, shows what is behind each number, and matches the heart rate from your watch to the sets you logged.

It only reads. There is no server, no account to create and no ads: your data goes from Garmin and Lyfta to your phone and stays there.

![Four screens of the app with made-up data: Today, Sleep, Heart rate and Strength](docs/images/screens.png)

*Made-up data. Watch measurements come from Garmin; strength workouts come from Lyfta.*

**The app itself is in European Portuguese for now.** Button names below are written as they appear on screen, with the English next to them.

**Want to look before you install?** Download [`docs/demo.html`](docs/demo.html) and open it in your browser. It is the real app with made-up data.

## What it does

- **Readiness, from 0 to 100**, based on sleep, HRV, recent load, resting heart rate and the previous three nights.
- **Your day in detail**: the heart rate curve, with your sleep and workouts marked on it. Slide your finger along it to see the time and the value.
- **A page for each metric**: sleep, HRV, stress, Body Battery, steps, intensity, calories, fitness age, VO2 max and weight, each with its trend and the average for the period.
- **Strength**: sets per muscle on a body map, personal records, progress for each exercise and the heart rate of each set.
- **Training for today**: the load that keeps your week balanced.
- **A morning notification and a widget**, both optional.
- **More charts** if you sign in to your Garmin account: stress through the day, sleep stages, steps by the hour and race time predictions.

## Install

You need Android 10 or later and a Garmin watch connected to Garmin Connect™. Lyfta is optional.

1. On this project's [**Releases**](../../releases/latest) page, download the `.apk` file and open it on your phone.
2. Android asks you to allow installs from the app you opened the file with. Allow only that one.
3. Open the app, tap **Ligar agora** (Connect now) and paste your keys. It takes about two minutes: [how to get the keys](docs/keys.md).

Everyone uses their own keys. The Garmin one lasts a year at most; when it runs out, the app tells you and you paste a new one.

New versions install over the old one and your data stays. To have GitHub tell you when one comes out, choose **Watch › Custom › Releases** at the top of this page.

## More charts, with your Garmin account (optional)

The Garmin key is the official connection, and everything is built on it. There are four things it does not give: the stress curve, sleep stages, steps by the hour and race predictions. To get them, sign in to your account under **Definições › Mais gráficos** (Settings › More charts). Before you do, you should know:

- **It is not an official connection.** The app signs in the way Garmin's own app does. Garmin can close that door at any time; if it does, you lose only these charts.
- You type your password on Garmin's own page, opened inside the app. The app neither reads nor stores it.
- What it does store, encrypted, is an access token that renews itself. That token opens the whole account, but the app uses it only to read these four things.
- If you usually sign in with Google or Apple, create a Garmin password first, under "Forgot password?".
- **Desligar da conta Garmin** (Disconnect from Garmin) deletes the token and everything that came with it.

## Privacy

- The app talks only to Garmin and Lyfta, and only to read. There is no other server and no usage tracking.
- Your keys and the account token are encrypted with the Android Keystore. Your data sits in a private folder of the app. Nothing goes into backups.
- **Definições › Apagar tudo desta app** (Settings › Delete everything) deletes the keys and the data.

## How the numbers are worked out

- **Readiness**: a weighted average of sleep 30%, HRV 25%, recent load 20%, resting heart rate 15% and the previous three nights 10%. It needs 8 nights with the watch. It is this app's own score, not Garmin's.
- **Fitness, fatigue and freshness**: estimated from the minutes in each heart rate zone, with 42-day and 7-day averages.
- **Sets per muscle**: the muscle is worked out from the exercise name. The rules are in `REGRAS`, in `app.html`.
- **1RM**: the Epley formula, only up to 12 reps.
- **Heart rate per set**: the workout file saved by the watch, matched with your Lyfta sets. Turn on **Auto Set** on the watch for a more exact match.

Anything your watch does not measure is left out. The app was made with a Forerunner 165 in mind. These are estimates from simple rules, not medical advice.

## Something not working?

**Definições › Copiar relatório** (Settings › Copy report) copies what the app asked for and the answers it got, without your keys, names or values. Open an issue and paste it there. **Never paste your keys.**

## For developers

This is an Android app in Java with no third-party libraries. The screens are a single page, [`app.html`](app/src/main/assets/app.html), which runs inside the app with no internet access. Names in the code are in Portuguese.

You need JDK 17 or later and Android SDK 36.

```bash
./gradlew installDebug
```

This installs a test version next to the real one. To run the tests that need no phone:

```bash
./gradlew testReleaseUnitTest lintRelease
```

- [`ProvaFit`](app/src/test/java/app/treinos/ProvaFit.java) tests the reader for the watch's files, [`ProvaExtras`](app/src/test/java/app/treinos/ProvaExtras.java) tests the account sign-in against a made-up server, and [`ProvaContas`](app/src/test/java/app/treinos/ProvaContas.java) tests every calculation on made-up responses.
- The tests in `app/src/androidTest` run on a phone or emulator, always with made-up data. Add `-PtestarFinal` to test the release version.
- The internal name is `app.treinos`. Do not change it in a new version: it is how Android knows it is the same app.
- To sign a release, put your key in `assinatura/` with an `assinatura.properties` file that has `ficheiro` (file), `nome` (alias) and `senha` (password). That folder never goes into Git.

## Notices

Stryde is an independent project, made for fun. It is not affiliated with Garmin or Lyfta, and neither company endorses it. Garmin, Garmin Connect and Body Battery are trademarks of Garmin Ltd. or its subsidiaries.

The personal Garmin key is for your own, non-commercial use. Follow [Garmin's rules](https://developer.garmin.com/gc-developer-program/personal/personal-faq/) when you use it.

The code is under the [MIT license](LICENSE).
