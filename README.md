# City Explorer Challenge

**City Explorer Challenge** is a native Android application (Kotlin) that turns walking through a city into a series of location-based challenges. The app reads the user's GPS location, downloads real nearby places from **OpenStreetMap (Overpass API)**, and uses a custom **scoring algorithm** to generate a personalised exploration challenge. The user then has to physically reach the destination; completion is verified through GPS.

Final project for the **Mobile App Development** course.

**Version 2.x** adds: user accounts with **Firebase Authentication**, a **Cloud Firestore** database with two full CRUD features and real-time sync, a reworked live-GPS system, two motion/environment sensors (compass + pedometer) and an AI guide agent built on **Gemini through Firebase AI Logic** with function calling.

---

## Table of Contents

1. [What's new in 2.0](#whats-new-in-20)
2. [Main Features](#main-features)
3. [Challenge Generation Algorithm](#challenge-generation-algorithm)
4. [Challenge Lifecycle](#challenge-lifecycle)
5. [Architecture](#architecture)
6. [Technologies and Android APIs](#technologies-and-android-apis)
7. [External Services](#external-services)
8. [Data Persistence](#data-persistence)
9. [Error Handling and Fallbacks](#error-handling-and-fallbacks)
10. [Testing](#testing)
11. [Build and Run](#build-and-run)

---

## What's new in 2.0

### 1. Accounts and login (Firebase Authentication)
- **Register / Login / Logout / Forgot password / Delete account** screens (`auth/`), using Firebase email + password accounts. Firebase keeps the session between app restarts.
- Passwords never touch the app's database: Firebase stores and hashes them on its servers.
- **Unique usernames**: registration reserves `usernames/{name}` in a Firestore **transaction**; if the name is taken, the new Firebase account is rolled back.
- **Forgot password?** sends a Firebase reset email.
- **Delete account** asks for the password again (Firebase re-authentication), deletes all the user's Firestore documents, then the Firebase account.
- Validation for username, email, password strength and confirmation, shown per field; Firebase errors are translated into clear messages.
- Every document lives under `users/{uid}` and the **security rules** (`firestore.rules`) allow access only to the owner.

### 2. CRUD (Cloud Firestore)
| Feature | Create | Read | Update | Delete |
|---|---|---|---|---|
| **My places** (`SavedPlacesActivity`, `EditPlaceActivity`) | "+ Add place" form, can fill coordinates from GPS | real-time list (Firestore snapshot listener → `Flow` → `RecyclerView`) with distance | "Edit" | "Delete" with confirmation |
| **Challenge journal** (`HistoryActivity`) | "Add journal": 1–5 star rating + impressions | shown on each history card, average in Statistics | "Edit journal" | "Remove note"; "Delete" removes the whole history entry |

Saved places also take part in challenge generation (+20 score) and can be started directly as a challenge.

### 3. GPS, fixed
Problems in 1.0 and how they are solved:

| Problem in 1.0 | Fix in 2.0 |
|---|---|
| Location read only once (`getCurrentLocation`), distance never updated while walking | `LocationTracker.locationUpdates()`: continuous fused updates every 3 s as a `Flow`, collected with `repeatOnLifecycle(STARTED)` so GPS stops in background |
| GPS switched off → silent jump to Kraków | `PermissionGate` checks location settings with `SettingsClient` and shows the system "Turn on location" dialog (`ResolvableApiException`) |
| Only `ACCESS_FINE_LOCATION` requested; "approximate only" (Android 12+) was treated as denied | Requests FINE + COARSE, works with approximate location and warns the user |
| Accuracy ignored: a ±300 m fix could validate a 150 m challenge | `CompletionRules`: completion requires distance ≤ 150 m **and** accuracy ≤ 50 m |
| User had to press "Check completion" | Auto-completion as soon as a valid fix is inside the zone (button still available, with explicit reasons) |
| Map reloaded the whole WebView on every update | Page loaded once; the user marker, accuracy circle and line move via `evaluateJavascript` |
| Demo coordinates could complete challenges | Demo/fallback positions are labelled and can never complete a challenge |
| Tie-break bug: on equal score the **farther** place was chosen | Comparator fixed and covered by a unit test |

### 4. Sensors
- **Compass** (`sensors/CompassSensor.kt`): `TYPE_ROTATION_VECTOR` (fallback: accelerometer + magnetometer with `getRotationMatrix`), low-pass filtering with correct 359°→0° wrap-around, correction for magnetic declination (`GeomagneticField`), calibration hint when the magnetometer is unreliable. On the map an arrow points toward the target.
- **Pedometer** (`sensors/StepCounter.kt`): `TYPE_STEP_COUNTER` with the `ACTIVITY_RECOGNITION` permission. The counter value is stored when a challenge starts; steps are shown live on the map and saved on completion (History + Statistics). Reboots are detected.

### 5. AI City Guide (agent)
- `agent/ExplorerAgent.kt` implements an **agentic loop**: the model can call app tools (function calling), the app executes them and returns the results, until the model gives a final answer (max 6 steps). The loop is provider-independent (`ChatBackend`) and unit tested with a fake model.
- `agent/GeminiChatBackend.kt` connects it to **Gemini** (`gemini-3.8-flash`) through **Firebase AI Logic** (Gemini Developer API). There is **no API key in the app**: requests go through the Firebase project and are protected by **Firebase App Check**.
- Tools (`agent/ExplorerTools.kt`), all scoped to the logged-in user:

| Tool | What it does |
|---|---|
| `get_user_location` | current GPS fix + accuracy (or demo flag) |
| `search_nearby_places` | real OpenStreetMap places + saved places, optional category/radius, marks places already completed |
| `get_explorer_profile` | statistics, favourite category, recent places, active challenge |
| `list_saved_places` | the user's "My places" |
| `save_place` | creates a saved place (CRUD through the agent) |
| `start_challenge` | starts a challenge to a place the agent found (only after the user agrees) |

- The chat screen shows which tools the guide used, and an "Open map" button when it started a challenge.
- Errors (App Check, AI Logic not enabled, quota, no internet) are turned into clear instructions in the chat (`AiErrors`).
- The model can be changed with `GEMINI_MODEL=...` in `local.properties`.

---

## Main Features

### Location
- Runtime permissions (fine + coarse location, physical activity) with the Activity Result API, plus the system dialog to turn location services on.
- Live position from the **Google Fused Location Provider** (`PRIORITY_HIGH_ACCURACY`, updates every 3 s), each reading with its accuracy.
- Labelled demo location (Kraków) only when location is unavailable; it can never complete a challenge.

### Automatic challenge generation
- The user never types a challenge: the app builds one from **real places around the user**.
- Places are fetched live from OpenStreetMap and mapped into **7 categories**: Food, Nature / Sport, Culture, History, Shopping, Learning, Local discovery.
- The user's **saved places** are mixed into the candidates.
- A **scoring engine** with 9 rules picks the most suitable place (see [algorithm](#challenge-generation-algorithm)).
- **Three difficulty levels** that scale with user progress: *Easy* → *Balanced* → *Explorer*.
- Each challenge stores the **reasons why it was chosen**, displayed on the Challenge Details screen (explainable recommendation).

### Adaptive user preference
- The app counts **consecutive skipped challenges** (user taps *New Challenge* while one is active).
- After **3 skips**, a custom dialog asks the user which category they would prefer (Nature, Culture, Food, History, or *Surprise me*), and the next challenge is tailored to that choice.

### Map and GPS completion check
- Interactive map built with **Leaflet.js + OpenStreetMap tiles** inside a `WebView`.
- Shows the moving user dot with its accuracy circle, the target, the 150 m completion zone and a line between them.
- Live distance, GPS quality chip (±m), coordinates, location source, compass arrow and step count.
- **Completion is verified by GPS**: automatically when the user is within **150 m** of the target with accuracy ≤ 50 m. Distance is computed with the **Haversine formula**.

### Challenge expiration
- Every challenge expires **24 hours** after it was generated.
- Expired challenges are moved to history with the status *Expired*, and a dedicated dialog invites the user to generate a new one.

### History and statistics
- **History** screen (RecyclerView) listing completed and expired challenges with date, category, steps and status (colour-coded cards), each with an editable journal.
- **Statistics** screen: total completed challenges, completed today, total explored distance, steps walked, average journal rating, breakdown per category, and most explored category.
- Home screen progress card: completed today and total.

### User interface
- **11 activities** (Welcome, Login, Register, Home, Map, Challenge Details, History, Statistics, My places, Edit place, AI Guide) and custom dialogs (Category Preference, Challenge Completed, Challenge Expired, Journal).
- Custom drawables (rounded cards, coloured buttons) and day/night themes.

---

## Challenge Generation Algorithm

Implemented in `ChallengeEngine.kt`. Every nearby place receives a numeric score, and the place with the **highest score** becomes the challenge (ties are broken by choosing the closer place).

| Rule | Score |
|---|---|
| Place is within the current difficulty range | **+35** (otherwise −20) |
| Place was not among the last 5 completed places | **+25** (otherwise −50) |
| Place was not suggested in the last 6 generations | **+22** (otherwise −80) |
| Category has never been completed before | **+30** (otherwise +8) |
| Category differs from the last completed category | **+18** (otherwise −15) |
| Category matches the current time of day | **+16** |
| Category matches the user's selected preference | **+120** |
| Place is one of the user's saved places | **+20** |
| Distance ≤ 500 m / ≤ 1 km | **+18** / **+10** |

**Time-of-day preferences**

| Hours | Preferred categories |
|---|---|
| 06:00 – 10:59 | Food, Nature / Sport |
| 11:00 – 14:59 | Food, Culture |
| 15:00 – 18:59 | Nature / Sport, History, Culture |
| Evening / night | Culture, History, Local discovery |

**Difficulty progression**

| Completed challenges | Difficulty | Max preferred distance |
|---|---|---|
| 0 – 4 | Easy | 900 m |
| 5 – 9 | Balanced | 1.2 km |
| 10+ | Explorer | 1.6 km |

To avoid repetition, recently suggested places are first filtered out entirely, as long as at least 3 fresh places remain.

---

## Challenge Lifecycle

```
            New Challenge
                 │
                 ▼
   ┌──────────── ACTIVE ────────────┐
   │             │                  │
   │ user is ≤150 m from target     │ 24 h passed
   ▼             │                  ▼
COMPLETED        │               EXPIRED
(saved in        │               (saved in
 history)        │                history)
                 │
   user taps New Challenge again → skip counter +1
   3 skips → category preference dialog
```

---

## Architecture

```
app/src/main/java/com/example/cityexplorerchallenge/
├── WelcomeActivity.kt          Entry screen (launcher) → Login or Home
├── MainActivity.kt             Home: challenge generation, dialogs, account menu
├── MapActivity.kt              Live GPS map, compass arrow, step counter, auto-completion
├── ChallengeDetailsActivity.kt Explains why the challenge was generated
├── HistoryActivity.kt          History list + journal CRUD
├── StatisticsActivity.kt       Aggregated statistics (distance, steps, ratings…)
├── ChallengeStarter.kt         Creates/starts challenges (algorithm, saved place, AI)
├── ChallengeEngine.kt          Business logic: scoring (pure Kotlin, unit tested)
├── ChallengeModels.kt          Place, Challenge, categories, Haversine, bearing
├── OverpassPlacesClient.kt     Network layer: Overpass query + parsing
├── SystemBars.kt               Edge-to-edge insets (status bar / keyboard)
├── UiErrors.kt                 launchUi {}: coroutines that show Firebase errors instead of crashing
├── auth/                       Firebase Auth: Login, Register, Session, AuthRepository, validation
├── data/                       Firestore: models + mappers, ChallengeRepository, SavedPlaceRepository
├── location/                   LocationTracker (live GPS), PermissionGate, CompletionRules
├── sensors/                    CompassSensor, StepCounter
├── places/                     My places CRUD: list + add/edit form + validation
└── agent/                      AI guide: agent loop, Gemini backend (Firebase AI Logic), tools, chat UI
```

The code separates three responsibilities:
- **Network layer** – `OverpassPlacesClient` (no Android UI dependencies).
- **Logic layer** – `ChallengeEngine` (pure Kotlin, independent of Android, easy to test).
- **Data layer** – Cloud Firestore behind `ChallengeRepository` and `SavedPlaceRepository` (`data/`), plus the models in `ChallengeModels`.

Activities handle only UI and the user flow.

**Data flow when generating a challenge:**
`MainActivity` → `PermissionGate` (permission + location settings) → `ChallengeStarter`: `LocationTracker.getBestLocation()` → `OverpassPlacesClient` (`Dispatchers.IO`) + saved places from Firestore → `ChallengeEngine.generate()` → step-counter baseline → `ChallengeRepository.saveActiveChallenge()` → UI update.

---

## Technologies and Android APIs

| Area | Used |
|---|---|
| Language | Kotlin (AGP 9 built-in Kotlin) |
| Min / Target SDK | 34 / 36 |
| UI | XML layouts, RecyclerView + ListAdapter/DiffUtil, Material Components (TextInputLayout, FAB), custom drawables and dialogs |
| Backend | Firebase (BoM 34.19): Authentication + Cloud Firestore |
| Database | Firestore collections per user, transactions, batched writes, real-time snapshot listeners, offline cache |
| Security | Firebase Auth, Firestore security rules with data validation (`firestore.rules`) |
| Location | Fused Location Provider: continuous updates, `CurrentLocationRequest`, `SettingsClient` |
| Sensors | Rotation vector / accelerometer + magnetometer (compass), step counter (pedometer) |
| Networking | OkHttp 4.12 (Overpass API) |
| AI | Gemini via Firebase AI Logic, function calling (agentic loop), Firebase App Check |
| Concurrency | Coroutines, `Flow`, `callbackFlow`, `lifecycleScope`, `repeatOnLifecycle` |
| Maps | Leaflet.js 1.9.4 + OpenStreetMap tiles in `WebView`, updated through `evaluateJavascript` |
| Testing | JUnit 4, kotlinx-coroutines-test (31 local unit tests) |

**Permissions:** `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACTIVITY_RECOGNITION`, `INTERNET`.

---

## External Services

### Overpass API

Endpoints (public, no API key): `overpass-api.de`, `overpass.kumi.systems`, `maps.mail.ru`, `overpass.private.coffee`. They are all asked in parallel and the first valid answer wins, because public Overpass servers are often overloaded (HTTP 502/504, timeouts). Results are cached for 10 minutes per area.

### Wikipedia GeoSearch (second place source)

`https://{en,ro}.wikipedia.org/w/api.php?action=query&list=geosearch` returns Wikipedia articles with coordinates near the user (museums, churches, squares, parks, monuments). It runs in parallel with Overpass; the category is guessed from the title (English, Romanian, Polish keywords) and both sources are merged without duplicates. If Overpass does not answer within 15 s, the challenge is generated from Wikipedia + saved places.

The app sends one Overpass QL query requesting **named nodes and ways** within **1600 m** (configurable up to 3 km for the AI guide) of the user, for the OSM keys `amenity`, `tourism`, `leisure`, `historic` and `shop` (max. 60 results, `out center` for ways).

The JSON response is parsed manually:
- coordinates are taken from the node or from the way's centre;
- the most relevant tag (`historic` > `tourism` > `leisure` > `amenity` > `shop`) decides the place type;
- the type is mapped to one of the 7 app categories;
- duplicates are removed and places are sorted by distance.

### Firebase AI Logic (AI guide)

The Firebase AI SDK sends the conversation, the system instructions and the function declarations to Gemini (Gemini Developer API backend). Function calls requested by the model are executed in the app and their results are sent back. Errors are shown in the chat; a failed turn is rolled back so the conversation stays valid.

---

## Data Persistence

**Cloud Firestore** (with Firestore's built-in offline cache):

```
users/{uid}                     username, email, createdAt
users/{uid}/challenges/{id}     active / completed / expired challenge, reasoning, steps, source,
                                + optional "journal" map { rating 1-5, note, createdAt, updatedAt }
users/{uid}/savedPlaces/{id}    name, category, latitude, longitude, note, createdAt, updatedAt
usernames/{lowercaseName}       uid   (keeps usernames unique)
```

- Every user only reads/writes `users/{his uid}`, enforced by **`firestore.rules`**, which also validate the data (coordinates in range, rating 1–5, text lengths, valid status).
- History and *My places* use **snapshot listeners**, so the lists update in real time, also across devices.
- Writes appear instantly from the local cache; offline they are queued and synced when the connection returns.
- Small UI counters (recent suggestions for anti-repetition, skip counter) stay in per-user `SharedPreferences`.

---

## Error Handling and Fallbacks

The app is designed to always remain usable:

| Situation | Behaviour |
|---|---|
| Location permission denied | Demo location (Kraków), clearly labelled; cannot complete challenges |
| Only approximate location allowed | Works, warns the user; completion blocked by the accuracy rule |
| Location services off | System dialog to turn them on; otherwise demo mode |
| Weak GPS fix | Status chip shows ±accuracy; completion waits for ≤ 50 m |
| Network or Overpass error | Challenge generated from the user's saved places |
| No places found | Empty state with a clear message |
| No compass / step sensor | Hidden arrow / explanatory text, rest of the app unaffected |
| AI Logic not enabled, App Check, quota | Explanation in the chat screen |
| Firebase error (no internet, rules) | `launchUi {}` shows a clear message instead of crashing |
| Wrong password / email taken / weak password | Message under the right field |
| Challenge older than 24 h | Moved to history as *Expired*, dialog offers a new one |

Each case is communicated to the user through a Toast message.

---

## Testing

Local unit tests (`app/src/test`, run with `./gradlew testDebugUnitTest` or right-click → Run in Android Studio):

- `ChallengeEngineTest` – scoring, preferred category, anti-repetition, saved-place bonus, tie-break, difficulty, time of day
- `GeoMathTest` – Haversine, bearing, cardinal directions, compass arrow and smoothing, step difference
- `CompletionRulesTest` – radius, accuracy, demo location, steps on completion, 24 h expiration
- `AuthAndValidationTest` – username/email/password rules, coordinate validation
- `FirestoreMappingTest` – Firestore ⇄ Kotlin mapping (Long/Double types), embedded journal, history order, statistics
- `ExplorerAgentTest` – agent loop with a fake API: tool execution, tool errors, rollback on API failure, step limit

---

## Build and Run

1. Clone the repository and open it in **Android Studio**.
2. **Firebase setup** (once):
   1. [console.firebase.google.com](https://console.firebase.google.com) → *Add project*.
   2. *Add app → Android*, package name `com.example.cityexplorerchallenge`, download **`google-services.json`** and put it in the **`app/`** folder.
   3. *Build → Authentication → Get started → Sign-in method* → enable **Email/Password**.
   4. *Build → Firestore Database → Create database* (any location, production mode).
   5. *Firestore → Rules*: paste the content of **`firestore.rules`** and press *Publish*.

   Without `google-services.json` the project still syncs and runs, but the login screen explains that Firebase is not set up.
3. *(For the AI guide)* in the Firebase console:
   1. *AI Services → AI Logic → Get started* → choose **Gemini Developer API**.
   2. Run the app once and open **AI Guide**; in Logcat search for `DebugAppCheckProvider` and copy the debug secret.
   3. *Security → App Check → Apps* → your Android app → ⋮ → **Manage debug tokens** → add the secret.
4. Sync Gradle and run the `app` configuration on Android 14 (API 34) or newer.
5. Create an account, allow location (precise) and physical activity.
6. Tap **New Challenge**, then **Open Map** and walk; the challenge completes automatically inside the green zone.

**Testing on an emulator:** set a location in *Extended Controls → Location* (or play a GPX route to see live updates). Move it inside the 150 m zone to see auto-completion. Use *Extended Controls → Virtual sensors* to rotate the device and test the compass. The emulator has no real step counter, so steps show as unavailable there; test the pedometer on a physical phone.

> Note: the App Check *debug* provider is used for testing. A published app would use the Play Integrity provider.
