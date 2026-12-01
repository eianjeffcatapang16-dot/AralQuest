# AralQuest
An Interactive Quiz and Knowledge Assessment Mobile Application

Native Android Studio project, written in Kotlin with XML Views. UI follows the navy-blue, white, rounded-card AralQuest mockup. It uses native view widgets, not Jetpack Compose or Flutter.

## Open and run on macOS or Windows
1. Extract the ZIP. In Android Studio, choose **Open** and select the extracted **AralQuest** folder (the folder containing settings.gradle.kts).
2. Let Gradle sync. The project includes the Gradle 8.9 wrapper. Use the Gradle JDK bundled with Android Studio (JDK 17 or a compatible newer JDK).
3. In SDK Manager, install Android SDK Platform 35 and the build tools suggested by Android Studio if prompted. Minimum supported Android is API 24; target SDK is 34.
4. Choose an Android emulator or connect an Android phone with USB debugging enabled. Press Run.
5. For the APK, choose **Build > Generate App Bundles or APKs > Generate APKs** (the exact menu wording depends on Android Studio). Or run `./gradlew assembleDebug` on macOS / `gradlew.bat assembleDebug` on Windows.
6. The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. Transfer it to an Android device and install it after allowing installation from that source. An APK cannot be installed on iOS.

No Supabase, Firebase, login, API key, or server setup is required. Internet is needed to fetch new quiz questions. History stays on the device using SQLite, so completed attempts can be viewed offline.

## Project contents
- `MainActivity.kt`: screen navigation, quiz selection, timer, score, feedback, results and history.
- `TriviaApi.kt`: HTTP request to Open Trivia DB, JSON parsing, base64 decoding, error handling and randomization of multiple-choice options.
- `HistoryDb.kt`: SQLite database for completed quiz attempts and question reviews.
- `res/layout/`: nine separate XML screen layouts: home, categories, difficulty/settings, quiz, feedback, results, history, review and performance.
- `res/drawable/`: original vector logo and reusable card backgrounds.
- `AndroidManifest.xml`: Internet permission and app entry point.

## Quiz rules
- Choose a category, Easy/Medium/Hard, Multiple Choice/True or False.
- 10 questions per attempt, 30 seconds per question.
- Answer submissions award one point for a correct response; incorrect or timed-out questions receive zero.
- Score percentage = correct answers / total questions × 100.
- Completed attempts are saved when viewing results; abandoned attempts are not saved. In-progress quizzes may reset if Android terminates the app process.
- A category/difficulty/type may not have enough questions in Open Trivia DB. The app reports this and allows the learner to change the settings. API rate limit errors are also handled.
- The API provides question and correct answer text, not explanations. The feedback and review screens show the verified answer returned by the API.

## Manual acceptance test checklist
- First launch shows the home screen with zero history.
- Choose General Knowledge, Easy, Multiple Choice; start a quiz with an internet connection.
- Select an answer, verify Submit activates, and check feedback.
- Allow one question to run out of time; verify it receives zero points.
- Complete all 10 questions, review the score and each answer.
- Close and reopen the app; confirm the attempt appears in history.
- Turn off internet and confirm history and performance are still available.
- Test True or False and a different difficulty.
- Try loading questions with internet disabled; the error dialog should offer a return to quiz setup.
- Build the APK and test it on a physical Android device.

## Verification status
Source files were generated and checked for XML well-formedness and missing resource references. A live Open Trivia DB sample request returned response code 0; the base64 question, answer, and question type decoded successfully. This does not constitute an end-to-end Android runtime test. This environment did not have an Android SDK or emulator installed, so compilation, visual rendering, and physical-device execution have not been verified here. Run the checklist above before submission.

## Credits and official references
Quiz data: Open Trivia Database, licensed CC BY-SA 4.0: https://opentdb.com/api_config.php
License: https://creativecommons.org/licenses/by-sa/4.0/
Android Gradle Plugin 8.7: https://developer.android.com/build/releases/agp-8-7-0-release-notes
Android build and run: https://developer.android.com/studio/run
SQLite: https://developer.android.com/training/data-storage/sqlite
