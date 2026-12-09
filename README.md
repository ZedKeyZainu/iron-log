# IRON.LOG

Clinical, offline-first workout, biometric, and step-tracking application built with vanilla HTML5, CSS3, JavaScript, and a lightweight native Android Kotlin wrapper. Designed for zero-bloat local tracking with no backend server, no accounts hosted in the cloud, and no telemetry.

---

## Features

* **Three Structured Routines (A / B / C):**
  * **Routine A:** High-Intensity Full-Body Circuit (Reverse Lunges, Incline Push-Ups, Shadow Badminton Footwork & Swings, Standing Cross-Body Crunches).
  * **Routine B:** Low-Impact Cardio & Core Flush (Brisk Marching in Place, Standing Side Bends & Torso Rotations, Wall Sit with Isometric Towel Squeeze).
  * **Routine C:** No-Equipment HIIT Full-Body Conditioning (Bodyweight Squat Thrusts, Mountain Climbers, High-Plank Shoulder Taps, Alternating Lateral Skater Bounds, Prone Superman Back Extensions).
* **Stopwatch & Effort-Adjusted MET Engine:** Tracks minimum required thresholds, displays maximum safe duration warnings, and accepts rep counts on stop to compute cadence (reps/min), effort multiplier (0.75x to 1.40x), and estimated calorie burn.
* **Biometrics & 30-Day Re-Entry Gate:** Requires height (cm) and weight (kg) on first setup and every 30 days to maintain accurate BMI, clinical category, stride length, and MET calculations.
* **Offline Step Counter & GPS Route Tracker:** Counts steps using hardware step counters or motion sensors plus height-calibrated GPS fallback, includes a manual Still/Driving switch and automatic >12 km/h Drive Guard, and caches a dark monochrome street map snapshot for offline route overlay.
* **Android Background Service & Floating Circle (APK):** Runs a native Foreground Service (`health|location`) so tracking persists when minimized or using other apps, featuring a draggable floating circle overlay (tap to expand details or maximize) and a live notification panel.
* **Interactive Calendar (Dec 1, 2026 - Dec 31, 2027):** Marks active dates, maintains a persistent cumulative Active Days counter, and displays full workout logs and walk route traces per day.
* **Local Media & JSON Portability:** Supports compressed local image uploads or URLs for exercise visuals, custom site/home-screen icons, and full JSON export/import backups.

## Installation

### Option 1: Android APK (Recommended for Background Tracking & Floating Circle)
1. Open the **Actions** tab in this repository and select the latest successful **Build IRON.LOG APK** run.
2. Download the **IRON-LOG-APK** artifact zip and extract `app-debug.apk` on your Android device (Android 8.0 / API 26 or higher).
3. Install the APK (enable **Install unknown apps** for your file manager or browser when prompted).

### Option 2: Static Web App (Browser / GitHub Pages)
1. Open `app/src/main/assets/index.html` directly in a modern mobile or desktop browser, or host it via GitHub Pages.
2. Note: Browser security sandboxes prevent floating overlays and suspend background sensors when minimized. Use the Android APK for background step tracking.

## Setup & Usage Guide

### 1. First Launch & Permissions (Android APK)
* **Location (`ACCESS_FINE_LOCATION`):** Used locally to record walking distance, route coordinates, driving speed detection, and map snapshot coordinates.
* **Physical Activity (`ACTIVITY_RECOGNITION`):** Used locally to read Android's hardware step counter (`TYPE_STEP_COUNTER`).
* **Notifications (`POST_NOTIFICATIONS`):** Required by Android to display the persistent live tracking notification with Pause, Bubble, and Stop controls.
* **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`):** Optional. Open the **STEPS** tab and tap **ALLOW FLOATING CIRCLE** to enable the draggable monochrome step counter over other apps.
* **Battery Optimization:** In Android **App Info > Battery**, set IRON.LOG to **Unrestricted** to prevent the OS from terminating background tracking when the screen sleeps.

### 2. Logging Workouts
1. Create a local profile and enter your Height (cm) and Weight (kg).
2. Select **Routine A**, **B**, or **C** in the **WORKOUT** tab.
3. Tap **START** on an exercise. When finished, tap **STOP / COMPLETE**, enter reps (or leave at `0` for time-only MET calculation), and confirm.
4. Tap **END & SAVE SESSION** to write the workout to the **CALENDAR** and increment **ACTIVE DAYS**.

### 3. Offline Step Tracking & Map Snapshots
1. While online, open the **STEPS** tab and tap **SYNC MAP SNAPSHOT (ONLINE)** to cache a monochrome map image of your current area into local storage.
2. Tap **START BUBBLE + BG** (APK) or **START TRACKING** (Web).
3. When sitting still or riding in a vehicle, tap **PAUSE (STILL / DRIVE)** from the floating bubble, notification bar, or app screen. **Drive Guard** also auto-pauses tracking above 12 km/h.
4. Tap **SAVE WALK TO DAY LOG** when finished to record steps, distance, calories, and route geometry into your calendar.

### 4. Backup & Device Transfer
* Open the **DATA** tab to download a `.json` backup or copy the raw JSON text.
* Import that file or text on another phone or browser to restore all local profiles, biometrics, workout history, and cached images.

## Privacy Policy

**Effective Date:** December 2026

IRON.LOG is designed as a local-only application. The developer does not operate backend servers, user databases, analytics, crash reporters, or advertising SDKs.

1. **Data Stored Locally:** Account names, hashed local passcodes, height, weight, BMI history, workout sessions, step counts, GPS route coordinates, uploaded images, and cached map snapshots are stored strictly on your device (in WebView/browser `localStorage`).
2. **No Data Collection or Sale:** No personal, biometric, or location data is transmitted to the developer or sold to third parties.
3. **External Network Requests (User-Initiated Only):** The application only accesses the internet when you explicitly trigger one of the following actions:
   * **Sync Map Snapshot:** Requests standard map tiles from `tile.openstreetmap.org` around your current coordinates. Those requests are subject to the OpenStreetMap Foundation Privacy Policy.
   * **Open in Google Maps:** Opens an external link (`https://www.google.com/maps?q=...`) in your browser or Maps app using your last recorded coordinates.
   * **External Image URLs:** If you paste an external URL for an exercise visual or site icon, your device fetches that image directly from the host you entered.
4. **Data Deletion:** You may delete all stored data at any time by clearing the app's storage in Android settings, clearing browser site data, or uninstalling the application.

## Security Policy & Limitations

If you deploy, fork, or share this application publicly, understand the following architectural boundaries:

* **Local Profile Separation (Not Cryptographic Auth):** Multi-user login uses a lightweight client-side hash (FNV-1a) stored in unencrypted `localStorage` solely to separate profiles on a shared device. **Do not reuse passwords** from banking, email, or other sensitive services.
* **Unencrypted Backups & Local Storage:** Exported JSON backups and device `localStorage` contain plaintext biometric logs and GPS coordinates. Protect exported backup files and rely on your phone's full-disk encryption and lock screen.
* **Debug APK Signing:** The default GitHub Actions workflow builds a debug-signed APK (`app-debug.apk`) intended for personal sideloading and testing. Public distribution should use a dedicated release keystore and signed release build.
* **Reporting Security Issues:** Do not open public GitHub issues for exploitable vulnerabilities. Use GitHub's private vulnerability reporting feature or contact the repository maintainer directly.

## Terms of Use & Health Disclaimer

By installing, building, or using IRON.LOG, you agree to the following terms:

1. **Not Medical Advice:** IRON.LOG is provided for personal fitness tracking and informational purposes only. It is not a medical device and does not provide medical diagnosis, treatment, or clinical advice. Consult a qualified healthcare professional before starting any high-intensity exercise program, especially if you have pre-existing cardiovascular, joint, or metabolic conditions.
2. **Estimation Accuracy:** BMI categories, stride length, step counts, GPS distances, and MET calorie calculations are mathematical estimates and may vary from clinical measurements due to individual physiology, sensor hardware, and GPS signal drift.
3
