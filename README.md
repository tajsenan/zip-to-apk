# ZIP to APK

Android app and GitHub Actions workflow for building Android Gradle projects from ZIP archives.

## Requirements
- The uploaded ZIP must contain a complete Android Gradle project with `settings.gradle` or `settings.gradle.kts`.
- This does not convert arbitrary ZIP files, websites, or every Flutter/React Native project.
- GitHub Actions must be enabled for this repository.

## Build this app
Open **Actions** and run **Build ZIP to APK app**, or push a change to the app source. Download the `zip-to-apk-debug` artifact and install the APK.

## Use the app
1. Create a fine-grained GitHub token restricted to this repository.
2. Grant **Contents: Read and write**. Do not share the token with anyone.
3. Choose a ZIP and enter the token in the app.
4. The app uploads it to `input/project.zip`, which triggers the build workflow.
5. Download the `converted-debug-apk` artifact from the completed Actions run.

The app keeps the token only in memory while running. For better security, use a dedicated GitHub account/repository and revoke the token after use.
