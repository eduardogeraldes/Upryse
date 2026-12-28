# Upryse

**Your watch data and your strength workouts, together on your Android phone.** Made for Garmin, and it also works with [other brands](#other-watches-and-bands). It tells you whether you are ready to train, what to train next and with how much weight, and it matches the heart rate from your watch to the sets you logged.

Workouts come from [Lyfta](https://www.lyfta.app), or you can log them in the app itself. It only reads your health data and never changes it. There is no server, no account to create and no ads: your data goes to your phone and stays there.

![Four screens of the app with made-up data: Today, Analysis, Next workout and Recovered muscles](docs/images/screens.png)

*Made-up data. Watch measurements in these pictures come from Garmin; strength workouts come from Lyfta.*

**In English and in European Portuguese.** Choose the language on the first screen, or later in **Settings**.

**Want to look before you install?** Download [`docs/demo.html`](docs/demo.html) and open it in your browser. It is the real app with made-up data.

## What it does

- **Readiness, from 0 to 100**, based on sleep, HRV, recent load, resting heart rate and the previous three nights.
- **Your week in one page**: one sentence that sums it up, how your sleep, heart, load and strength are going, and at most three things to do about it, each with the reason.
- **Your day in detail**: the heart rate curve, with your sleep and workouts marked on it. Slide your finger along it to see the time and the value.
- **A page for each metric**: sleep, HRV, stress, Body Battery, steps, intensity, calories, fitness age, VO2 max and weight, each with its trend and the average for the period.
- **Strength**: sets per muscle on a body map, personal records, progress for each exercise and the heart rate of each set.
- **What to lift next time**: the weight and reps to try in each exercise, based on your last sessions, with the reason in one sentence.
- **What to train today**: which muscles have recovered, which of your usual workouts comes next, and the load that keeps your week balanced.
- **When to ease off**: a notice when most of your lifts have dropped, together with what the watch says about your HRV, sleep and resting heart rate.
- **Workout logging**, optional and off by default, for people who do not use Lyfta.
- **A short tour** as soon as your first data arrives: what to do in the morning, and before, during and after training. You can repeat it in **Settings**.
- **A morning notification and a widget**, both optional.
- **More charts** if you sign in to your Garmin account: stress through the day, sleep stages, steps by the hour and race time predictions.

## Install

You need Android 10 or later and a Garmin watch connected to Garmin Connect™, or Android 14 or later and a watch or band from [another brand](#other-watches-and-bands). Lyfta is optional. Without a watch you still get the strength side, with Lyfta or by logging your workouts in the app.

1. On this project's [**Releases**](../../releases/latest) page, download the `.apk` file and open it on your phone.
2. Android asks you to allow installs from the app you opened the file with. Allow only that one.
3. Open the app and choose what you wear on your wrist. With **Garmin**, follow the steps to paste your keys, which takes about two minutes: [how to get the keys](docs/keys.md). With **Another brand**, see [the two steps below](#other-watches-and-bands).
4. When your data arrives, the app shows you around.

![Four steps of the tour with made-up data: whether you are ready, which weight to use, what to do at the gym and how the workout went](docs/images/tour.png)

Everyone uses their own keys. The Garmin one lasts a year at most; when it runs out, the app tells you and you paste a new one.

New versions install over the old one and your data stays. That includes the versions up to 1.9.1, when the app was called Stryde. To have GitHub tell you when one comes out, choose **Watch › Custom › Releases** at the top of this page.

## Other watches and bands

On Android 14 or later, Upryse can read what your band's own app leaves in **Health Connect**, the health store that comes with Android. One connection covers every brand that writes there, such as Samsung, Xiaomi, Amazfit and Fitbit.

1. In your band's app, look in the settings for **Health Connect** and turn on sharing.
2. In Upryse, choose **Another brand** on the first screen, tap **Connect** and allow what you want it to read.

![Four screens with made-up data: choosing your watch, the two steps to connect another brand, what has arrived and Today](docs/images/brands.png)

- **You get** sleep, heart rate, steps, workouts, weight, readiness and training load, as far as your band's app shares them. Each brand decides what it writes.
- **You do not get** Body Battery, stress, fitness age or race predictions, which only Garmin gives.
- **Huawei Health** does not write to Health Connect by itself.
- The data arrives when your band's app syncs, which may take a while. On phones without the latest Android updates, Upryse can read it only while it is open.
- **No steps, distance or calories?** In Android's Health Connect settings, open **Data sources and priority** and check that your band's app is on the list. Android only adds up the apps that are there.
- Upryse uses one watch at a time. If you add a Garmin key, the other connection is turned off.

This part is new and has been tested only on emulators, with made-up data. Do you have one of these? Tell us [**how it went with your band**](../../issues/new?template=band.yml), even if everything worked.

## Log your workouts in the app (optional)

If you do not use Lyfta, turn on **Log workouts here** in **Settings**. While it is off, nothing about it shows up in the app.

![Four screens of workout logging with made-up data: choosing a workout, a set under way, the rest countdown and the summary](docs/images/logging.png)

- **Few taps.** Pick one of your usual workouts and it comes with the weight and reps to try already filled in. Change them if you need to and tap **Done**.
- **Rest countdown.** It starts by itself after each set. When it ends the phone vibrates, even with the screen off. If Garmin Connect forwards this app's notifications, your watch vibrates too.
- **How many more could you do?** You can answer with one tap, or ignore the question.
- **Heart rate per set**, if you also start a Strength activity on the watch.
- **Keep a copy.** These workouts exist only on your phone. **Save a copy** writes them to a file, and **Restore a copy** reads it back.

## More charts, with your Garmin account (optional)

The Garmin key is the official connection, and everything is built on it. There are four things it does not give: the stress curve, sleep stages, steps by the hour and race predictions. To get them, sign in to your account under **Settings › More charts**. Before you do, you should know:

- **It is not an official connection.** The app signs in the way Garmin's own app does. Garmin can close that door at any time; if it does, you lose only these charts.
- You type your password on Garmin's own page, opened inside the app. The app neither reads nor stores it.
- What it does store, encrypted, is an access token that renews itself. That token opens the whole account, but the app uses it only to read these four things.
- If you usually sign in with Google or Apple, create a Garmin password first, under "Forgot password?".
- **Disconnect from Garmin** deletes the token and everything that came with it.

## Privacy

- Over the internet the app talks only to Garmin and Lyfta, and only to read. What it reads from Health Connect never leaves the phone. There is no other server and no usage tracking. Workouts you log in the app are not sent anywhere.
- Your keys and the account token are encrypted with the Android Keystore. Your data sits in a private folder of the app. Nothing goes into backups.
- **Settings › Delete everything in this app** deletes the keys and the data, including the workouts you logged in the app.
- It asks Android for internet access, notifications, starting after a reboot (to update in the background), and exact alarms and vibration (for the rest countdown). The health permissions are asked for only if you connect another brand. It does not ask for your location, contacts or files.

## How the numbers are worked out

- **Readiness**: a weighted average of sleep 30%, HRV 25%, recent load 20%, resting heart rate 15% and the previous three nights 10%. It needs 8 nights with the watch. Without a sleep score, the hours of sleep are used. It is this app's own score, not Garmin's.
- **Fitness, fatigue and freshness**: estimated from the minutes in each heart rate zone, with 42-day and 7-day averages.
- **Other brands**: the resting heart rate is the one the brand writes or, if it writes none, the calmest half hour of the day. Heart rate zones go from 50% to 90% of a maximum of 190, or of the highest minute seen in your workouts if it is higher.
- **Your week**: the last 7 days against the 4 weeks before. Sleep counts as less than usual from 25 minutes down, HRV as different from 6% and resting heart rate from 2 bpm. Load is called very high above one and a half times your usual, and very low below half. The limits are this app's own rules of thumb, except the 7 hours of sleep, which come from [this consensus statement](https://pmc.ncbi.nlm.nih.gov/articles/PMC4434546/). Without enough days, an area says so and gives no advice.
- **Sets per muscle**: the muscle is worked out from the exercise name. The rules are in `REGRAS`, in `app.html`.
- **1RM**: the Epley formula, only up to 12 reps.
- **Next time**: your sets are compared with that same formula, stretched to 20 reps. The weight goes up when the next one should still give you enough reps, at least 8 if you usually do 8 or more. Until then, it asks for the same reps in every set, and then for one more. After a drop it aims halfway back. After two drops, or a break of more than three weeks, it suggests less weight. With a readiness below 40 it suggests the same as last time.
- **Recovered muscles**: 36 hours plus 4 for each set on large muscles, up to 96 hours, and 24 plus 4 on small ones, up to 72. The hours are this app's own rule of thumb. That more sets and lower-body work may need longer comes from [this review](https://pmc.ncbi.nlm.nih.gov/articles/PMC11057610).
- **Easing off**: compares the last session of each exercise with the average of the three before. The notice shows up when at least half of them have dropped by 4% or more, and at least three more have dropped than gone up. It is a hint, not a plan: in [one trial](https://pmc.ncbi.nlm.nih.gov/articles/PMC10809978/), a full week off halfway through a program brought no extra muscle and smaller gains in leg strength.
- **Heart rate per set**: the workout file saved by the watch, matched with the sets you logged. Turn on **Auto Set** on the watch for a more exact match.

Anything your watch does not measure is left out. The app was made with a Forerunner 165 in mind. These are estimates from simple rules, not medical advice.

## Something not working?

**Settings › Copy report** copies what the app asked for and the answers it got, without your keys, names or values. Open an issue and paste it there. **Never paste your keys.**

## Help wanted

The app was made around one Garmin watch, so other brands are where help counts the most:

- **Have a Samsung, Xiaomi, Amazfit, Fitbit or another band?** Try it and tell us [how it went](../../issues/new?template=band.yml). No code needed.
- **Write code?** [CONTRIBUTING.md](CONTRIBUTING.md) has the known problems, where each one is and how to test with a fake band. Pull requests are welcome, and GitHub runs the tests on each one.

## For developers

This is an Android app in Java with no third-party libraries. The screens are a single page, [`app.html`](app/src/main/assets/app.html), which runs inside the app with no internet access. Names in the code are in Portuguese and comments are in English.

The sentences on screen are written in Portuguese in the code, and [`en.json`](app/src/main/assets/en.json) has the English for each one. If you change a sentence, change it there too: the tests say what is missing.

You need JDK 17 or later and Android SDK 36.

```bash
./gradlew installDebug
```

This installs a test version next to the real one. To run the tests that need no phone:

```bash
./gradlew testReleaseUnitTest lintRelease
```

- [`ProvaFit`](app/src/test/java/app/treinos/ProvaFit.java) tests the reader for the watch's files, [`ProvaExtras`](app/src/test/java/app/treinos/ProvaExtras.java) tests the account sign-in against a made-up server, [`ProvaMeus`](app/src/test/java/app/treinos/ProvaMeus.java) tests the workouts logged in the app, [`ProvaContas`](app/src/test/java/app/treinos/ProvaContas.java) tests every calculation on made-up responses, [`ProvaPulseira`](app/src/test/java/app/treinos/ProvaPulseira.java) tests what comes from other brands, and [`ProvaLingua`](app/src/test/java/app/treinos/ProvaLingua.java) checks that every sentence is in both languages.
- The tests in `app/src/androidTest` run on a phone or emulator, always with made-up data. Add `-PtestarFinal` to test the release version.
- The internal name is `app.treinos`. Do not change it in a new version: it is how Android knows it is the same app.
- To sign a release, put your key in `assinatura/` with an `assinatura.properties` file that has `ficheiro` (file), `nome` (alias) and `senha` (password). That folder never goes into Git.

## Notices

Upryse is an independent project, made for fun. It is not affiliated with Garmin, Lyfta or any other brand named here, and none of them endorses it. Garmin, Garmin Connect and Body Battery are trademarks of Garmin Ltd. or its subsidiaries. Health Connect is a trademark of Google LLC. Other names belong to their owners.

The personal Garmin key is for your own, non-commercial use. Follow [Garmin's rules](https://developer.garmin.com/gc-developer-program/personal/personal-faq/) when you use it.

The code is under the [MIT license](LICENSE).
