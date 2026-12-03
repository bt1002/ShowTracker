# Show Tracker

An Android app that tracks the TV shows you watch across streaming services, builds a watch schedule, syncs it to Google Calendar, and notifies you when a new episode comes out.

## Features
- **Search & track** any show (data from TMDB). The app checks where it streams in your country and suggests the service.
- **Streaming services built in:** Netflix, Apple TV+, Prime Video, Disney+, Hulu, Max, Peacock, Paramount+, YouTube, Crunchyroll, Starz, MGM+, AMC+, BritBox, Tubi, Pluto TV. Add any other site in Settings (use `{q}` in the URL for the show title).
- **Watch schedule:** episodes out this week, plus every announced upcoming episode grouped by day, at your default or per-show watch time.
- **Google Calendar sync:** pick a calendar under your Google account; each upcoming episode becomes an event that syncs to Google Calendar. No separate sign-in.
- **New-episode notifications:** checks every 4 hours in the background. Tapping the notification opens the show on its service.

## Install
1. Every push builds an APK with GitHub Actions. Open the **Actions** tab, pick the latest run, and download **ShowTracker-apk**.
2. Unzip it and open `app-debug.apk` on your phone. Allow installs from unknown sources when asked.
3. Open the app → **Settings** → paste a free TMDB key from https://www.themoviedb.org/settings/api (either the API Key or the Read Access Token works).

## Build locally
Open the folder in Android Studio, or run `./gradlew assembleDebug` with the Android SDK installed (JDK 17).

## Tech
Kotlin, Jetpack Compose (Material 3), WorkManager, Retrofit, Coil, and Android's CalendarContract. minSdk 26, targetSdk 35.
