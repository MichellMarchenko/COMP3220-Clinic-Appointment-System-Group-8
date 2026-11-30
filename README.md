# Clinic Appointment System
---

**University of Windsor, COMP 3220 Team Project.**
`Fall 2026`
`Group 8`

## Group Members
| Name | GitHub username |
| --- | --- |
| `Michell Marchenko` | `@MichellMarchenko`|
| `Darin Ty` | `@tydarin`|
| `Gregory Eloi` | `@HalfasleepDev`|
| `Paul Tenzer` | `@newjammy`|
| `Anil sai teja puvvati` | `@Anilsaiteja`|
## Overview
 
The Clinic Appointment System is a Java desktop application, built with JavaFX, that a clinic's front-desk staff use to manage patients and book appointments with the clinic's doctors.
 
Staff can:
 
- **Register patients** and keep their profiles up to date (name, phone number and address).
- **Find a patient** before booking.
- **Book an appointment** by choosing a doctor, a date and an available time slot.
- **Edit or reschedule** an existing appointment.
- **Avoid double-booking.** A doctor can't be booked twice at the same date and time, and past dates can't be chosen.
The clinic has three doctors: Dr. Smith (Family Medicine), Dr. Brown (Cardiology) and Dr. Lee (Pediatrics).
 
The project was built in three deliverables. Each one is kept on its own branch.
 
## Branches and deliverables
 
| Branch | Deliverable | What it contains |
| --- | --- | --- |
| [`main`](https://github.com/MichellMarchenko/COMP3220-Clinic-Appointment-System-Group-8/tree/main) | **PD1: Initial prototype** | The first working JavaFX prototype and the `Patient`, `Doctor` and `Appointment` classes. Data is kept in memory only, so it's lost when the app closes. Also holds the UML diagrams and the booking scenario. |
| [`project-2`](https://github.com/MichellMarchenko/COMP3220-Clinic-Appointment-System-Group-8/tree/project-2) | **PD2: Refactored prototype** | The PD1 app refactored: shared booking-conflict checks (`Appointment.matchesSlot()`), corrected clinic hours, comments and AI-use disclosures, and a Maven build file (`pom.xml`). |
| [`project-3`](https://github.com/MichellMarchenko/COMP3220-Clinic-Appointment-System-Group-8/tree/project-3) | **PD3: Final application** | A redesigned app. Records are saved in a SQLite database (`clinic.db`), appointments can be cancelled and browsed as upcoming, past or cancelled, patients can be searched, and long lists are split into pages. Includes a stylesheet, automated JUnit tests, an updated class diagram and its own detailed README. |
 
To switch to a deliverable after cloning:
 
```sh
git switch main          # PD1
git switch project-2     # PD2
git switch project-3     # PD3
```
 
### Feature comparison
 
| Feature | PD1 (`main`) | PD2 (`project-2`) | PD3 (`project-3`) |
| --- | :---: | :---: | :---: |
| Add / edit / select patients | ✓ | ✓ | ✓ |
| Book and reschedule appointments | ✓ | ✓ | ✓ |
| Double-booking and past-date checks | ✓ | ✓ (shared `matchesSlot()` check) | ✓ (also enforced by the database) |
| Clinic hours | Mon–Fri 9:00–4:00, Sat 9:00–12:00 | Mon–Fri, 30-min slots 8:00–3:30 | Mon–Fri, 30-min slots 8:00–3:30 |
| Cancel appointments (history kept) | | | ✓ |
| Data saved between runs | | | ✓ (SQLite) |
| Patient search and paged lists | | | ✓ |
| Maven build | | ✓ | ✓ |
| Automated tests | | | ✓ (11 JUnit tests) |
 
## Demo
 
### PD1: Initial prototype (`main`)
 
| Adding a patient | Booking an appointment |
| :---: | :---: |
| ![PD1: adding a patient](docs/demo/pd1-add-patient.gif) | ![PD1: booking an appointment](docs/demo/pd1-book-appointment.gif) |
 
### PD2: Refactored prototype (`project-2`)
 
| Booking an appointment | Double-booking blocked |
| :---: | :---: |
| ![PD2: booking an appointment](docs/demo/pd2-book-appointment.gif) | ![PD2: double-booking blocked](docs/demo/pd2-double-booking.gif) |
 
### PD3: Final application (`project-3`)
 
| Searching and selecting a patient | Booking an appointment |
| :---: | :---: |
| ![PD3: patient search](docs/demo/pd3-patient-search.gif) | ![PD3: booking an appointment](docs/demo/pd3-book-appointment.gif) |
 
| Rescheduling | Cancelling and viewing history |
| :---: | :---: |
| ![PD3: rescheduling](docs/demo/pd3-reschedule.gif) | ![PD3: cancelling](docs/demo/pd3-cancel.gif) |
 
## Requirements
 
- **JDK 17 or newer** (tested with JDK 21).
- **JavaFX.** It isn't included with the JDK.
  - On `project-2` and `project-3`, Maven downloads it automatically.
  - On `main`, download the **JavaFX SDK** (version 21, Linux/Windows/macOS) from [gluonhq.com/products/javafx](https://gluonhq.com/products/javafx/) and unzip it.
- **Maven 3.9+**, for `project-2` and `project-3`.
## How to run
 
Clone the repository first:
 
```sh
git clone https://github.com/MichellMarchenko/COMP3220-Clinic-Appointment-System-Group-8.git
cd COMP3220-Clinic-Appointment-System-Group-8
```
 
### PD1 (`main`)
 
There's no build file on this branch, so compile and run it with the JavaFX SDK. Set `PATH_TO_FX` to the SDK's `lib` folder:
 
```sh
git switch main
export PATH_TO_FX=/path/to/javafx-sdk-21/lib
 
javac --module-path "$PATH_TO_FX" --add-modules javafx.controls -d out src/main/java/*.java
java  --module-path "$PATH_TO_FX" --add-modules javafx.controls -cp out Main
```
 
On Windows (PowerShell), set the path with `$env:PATH_TO_FX = "C:\path\to\javafx-sdk-21\lib"` and use `$env:PATH_TO_FX` in place of `"$PATH_TO_FX"`.
 
### PD2 (`project-2`)
 
On this branch, the PD2 source files are in the **repository root**. The copy in `src/main/java/` is the older PD1 version, and that's the one `mvn javafx:run` builds. To run PD2, compile the root files with the JavaFX SDK:
 
```sh
git switch project-2
javac --module-path "$PATH_TO_FX" --add-modules javafx.controls -d out *.java
java  --module-path "$PATH_TO_FX" --add-modules javafx.controls -cp out Main
```
 
### PD3 (`project-3`)
 
```sh
git switch project-3
mvn javafx:run          # run the app
mvn test                # run the automated tests
```
 
The app creates `clinic.db` in the project folder the first time it runs. Delete that file to start over with an empty clinic. See the README on the `project-3` branch for the full booking workflow and implementation notes.
 
## Project structure (`main`)
 
```
.
├── README.md
├── docs/demo/             # Demo GIFs shown in this README
├── src/main/java/
│   ├── Main.java          # JavaFX window, dialogs and booking logic
│   ├── Patient.java       # Patient profile (ID, name, phone, address)
│   ├── Doctor.java        # Doctor (ID, name, specialty)
│   └── Appointment.java   # Links a patient and doctor to a date and time
└── UML Diagrams/
    ├── Initial Class/     # PD1 class diagram
    └── Scenario/          # Booking scenario: description + class, object and sequence diagrams
```
 
The `.vpp` diagram files open in **Visual Paradigm**. `project-3` adds an updated PD3 class diagram under `UML Diagrams/class diagram project 3/`.
 
### Booking scenario
 
A patient books an appointment by selecting their profile, choosing a doctor and entering a preferred date and time. The system checks whether that time is free. If it is, the appointment is created and confirmed. If it's already booked, the system shows an error and lets the patient choose another time. The full description is in `UML Diagrams/Scenario/Scenario Description`.
 
## AI usage
 
AI tools were used during the project, and their use is disclosed in the source files.
