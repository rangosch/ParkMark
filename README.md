
# ParkMark

ParkMark is a native Android application that helps users remember where they parked, navigate back to their vehicle, and manage parking timers and permits.

Built with Java, the Android SDK, Room, and Google Maps, the application provides persistent local storage, location-based features, and automated parking reminders.

## Screenshots

<!-- Home: Show an active parking session with a saved location and countdown. -->
<!-- Parking: Show saved parking details, garage information, and vehicle photos. -->
<!-- Alerts: Show an active parking timer and parking permits. -->
<!-- Map: Show the saved vehicle location on Google Maps. -->

<p align="center">
  <img src="docs/screenshots/home.png" width="23%" alt="Home screen"/>
  <img src="docs/screenshots/parking.png" width="23%" alt="Parking screen"/>
  <img src="docs/screenshots/alerts.png" width="23%" alt="Alerts screen"/>
  <img src="docs/screenshots/map.png" width="23%" alt="Map screen"/>
</p>

## Features

- **GPS Parking Location:** Save your vehicle's location using your device's GPS.
- **Vehicle Navigation:** Get walking directions back to your parked vehicle through Google Maps.
- **Parking Details:** Record garage names, levels, parking spaces, and personal notes.
- **Photo Management:** Capture or upload up to five photos per parking session.
- **Parking Timers:** Set, extend, or reduce parking duration with configurable expiration reminders.
- **Parking Permits:** Manage multiple parking permits and receive expiration notifications.
- **Parking History:** Access previously saved parking sessions and their associated details.
- **Location Sharing:** Copy and share Google Maps links for saved parking locations.
- **Local Persistence:** Keep parking data available across application restarts.

## Tech Stack

| Technology | Purpose |
| --- | --- |
| Java | Application development |
| Android SDK | Native mobile development |
| Room / SQLite | Local database and persistence |
| Google Maps SDK | Interactive maps |
| Google Play Services | GPS and location services |
| LiveData | Lifecycle-aware data management |
| AlarmManager | Parking reminders |
| Gradle | Build automation |
| JUnit & Robolectric | Automated testing |
| GitHub Actions | Continuous integration |

## Architecture

The application separates user interface components, database operations, and reminder services to improve maintainability.

- **UI Layer:** Activities and controllers manage user interactions and application screens.
- **Data Layer:** Room entities, DAO interfaces, and database migrations manage structured local data.
- **Repository Layer:** `ParkRepository` coordinates database operations on a background executor and exposes state through LiveData.
- **Reminder Services:** Schedule, update, and cancel notifications based on parking deadlines.
- **Location Services:** Handle GPS requests, map rendering, and navigation.
- **Photo Storage:** Manage private image copies and configurable retention periods.

## Getting Started

### Prerequisites

- Android Studio compatible with Android Gradle Plugin 9.4.1
- JDK 21
- Android SDK Platform 37.0
- Android SDK Build-Tools 36.0.0
- Android device or emulator running API 24 or later

### Installation

1. Clone the repository:

   ```bash
   git clone https://github.com/rangosch/ParkMark.git
   ```

2. Open the project in Android Studio.

3. Allow Gradle to synchronize and download dependencies.

4. Configure a Google Maps API key if you want to enable the embedded map.

5. Select an Android device or emulator and run the application.

### Google Maps Configuration

Create an API key using the [Google Maps Platform documentation](https://developers.google.com/maps/documentation/android-sdk/get-api-key).

Enable Maps SDK for Android and complete the required Google Cloud billing configuration.

Add your API key to the project's local `local.properties` file:

```properties
MAPS_API_KEY=your_api_key_here
```

Restrict the API key to the application's package name, `com.example.parkmark`, and your signing certificate's SHA-1 fingerprint.

To retrieve your SHA-1 fingerprint:

```bash
./gradlew signingReport
```

On Windows:

```powershell
.\gradlew.bat signingReport
```

The embedded map requires a valid API key. Other parking features and external Google Maps navigation remain available without one.

Do not commit API keys or `local.properties` to version control.

## Testing

ParkMark includes automated tests using JUnit and Robolectric.

Test coverage includes:

- Database relationships and migrations
- Parking data persistence
- Timer validation and boundary conditions
- Reminder scheduling and cancellation
- Photo storage
- Parking registration and editing
- Map behavior

Run the automated tests and Android Lint:

```bash
./gradlew testDebugUnitTest lintDebug
```

On Windows:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug
```

GitHub Actions is configured to automate build verification, testing, and lint checks.

## Build

To generate a debug APK:

```bash
./gradlew assembleDebug
```

On Windows:

```powershell
.\gradlew.bat assembleDebug
```

The generated APK is located at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Privacy

Parking locations, photos, notes, timers, and permits are stored locally on the device. ParkMark does not require account registration or a remote database.

Location and notification permissions are used to support the application's parking and reminder features.

## Author

**Daniel Rangosch**

- [GitHub](https://github.com/rangosch)
- [LinkedIn](https://www.linkedin.com/in/daniel-rangosch/)
